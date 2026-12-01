package me.jhot.swiftcurrent.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference

/** Asks a search engine to complete what was typed. */
fun interface SuggestionClient {
    /** The completions at [url], none being an answer too; null when there is no usable answer. */
    suspend fun fetch(url: String): List<String>?
}

/** The strings of an OpenSearch answer, `["typed",["one","two"]]`; null for anything else. */
fun parseSuggestions(body: String): List<String>? {
    val root = try {
        Json.parseToJsonElement(body)
    } catch (_: IllegalArgumentException) {
        return null
    }
    val list = (root as? JsonArray)?.getOrNull(1) as? JsonArray ?: return null
    return list.mapNotNull { item -> (item as? JsonPrimitive)?.takeIf { it.isString }?.content }
}

private const val MAX_ANSWER_BYTES = 64 * 1024

/** One plain https GET: nothing that identifies the phone is sent, and nowhere else is followed to. */
class HttpSuggestionClient(
    private val open: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection },
    // A name lookup that never answers holds its thread, so a few are all this may take from the ones the app shares.
    private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(3),
    private val timeoutMs: Long = 1_000,
    /** Told how long a request took and how it ended; never what was asked. */
    private val log: (ms: Long, outcome: String) -> Unit = { _, _ -> },
) : SuggestionClient {
    private class Answer(val suggestions: List<String>?)

    override suspend fun fetch(url: String): List<String>? {
        if (!url.startsWith("https://", ignoreCase = true)) return null
        val started = System.nanoTime()
        val connection = AtomicReference<HttpURLConnection?>()
        // Not a child of the caller: a blocked connect or name lookup cannot be interrupted, and nothing may wait for it.
        val work = CoroutineScope(SupervisorJob() + io).async { Answer(read(url, connection)) }
        var outcome = "cancelled"
        try {
            val answer = withTimeoutOrNull(timeoutMs) { work.await() }
            outcome = when {
                answer == null -> "timeout"
                answer.suggestions == null -> "failed"
                else -> "ok"
            }
            return answer?.suggestions
        } finally {
            work.cancel()
            close(connection.get())
            log((System.nanoTime() - started) / 1_000_000, outcome)
        }
    }

    private fun CoroutineScope.read(url: String, held: AtomicReference<HttpURLConnection?>): List<String>? {
        var connection: HttpURLConnection? = null
        return try {
            connection = open(url)
            held.set(connection)
            // The caller may have given up while this was opening, before there was anything for it to close.
            if (!isActive) return null
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = timeoutMs.toInt()
            connection.readTimeout = timeoutMs.toInt()
            connection.setRequestProperty("User-Agent", "Swiftcurrent")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val bytes = connection.inputStream.use { it.readNBytes(MAX_ANSWER_BYTES + 1) }
            if (bytes.size > MAX_ANSWER_BYTES) return null
            parseSuggestions(String(bytes, charsetOf(connection.contentType)))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline, refused, a malformed address or an unknown charset: all the same to the owner.
            null
        } finally {
            close(connection)
        }
    }

    private fun charsetOf(contentType: String?) =
        contentType?.substringAfter("charset=", "")?.substringBefore(';')?.trim(' ', '"')?.takeIf { it.isNotEmpty() }
            ?.let { charset(it) } ?: Charsets.UTF_8

    private fun close(connection: HttpURLConnection?) {
        runCatching { connection?.disconnect() }
    }
}
