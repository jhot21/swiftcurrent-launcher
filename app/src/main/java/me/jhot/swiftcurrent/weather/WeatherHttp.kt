package me.jhot.swiftcurrent.weather

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference

/** Identifies only the app, never the phone. */
const val WEATHER_USER_AGENT = "Swiftcurrent (https://github.com/jhot21/swiftcurrent-launcher)"

sealed interface HttpOutcome {
    data class Body(val text: String) : HttpOutcome
    data object NotFound : HttpOutcome
    data object Failed : HttpOutcome
}

fun interface WeatherHttp {
    suspend fun get(url: String): HttpOutcome
}

/** Keeps the weather opt-in: nothing is asked for while the owner has not turned it on. */
class GatedWeatherHttp(
    private val inner: WeatherHttp,
    private val enabled: suspend () -> Boolean,
) : WeatherHttp {
    override suspend fun get(url: String): HttpOutcome = if (enabled()) inner.get(url) else HttpOutcome.Failed
}

private const val WEATHER_PREFIX = "https://api.weather.gov/"

/** One locked-down GET to the NWS: no redirects, caches or other hosts, and a bounded answer. */
class HttpWeatherHttp(
    private val open: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection },
    // A name lookup that never answers holds its thread, so a few are all this may take from the ones the app shares.
    private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(3),
    // api.weather.gov can take several seconds to answer, more on a phone's mobile data.
    private val timeoutMs: Int = 10_000,
    private val maxBytes: Int = 512 * 1024,
    /** Told how long a request took and how it ended; never what was asked. */
    private val log: (ms: Long, outcome: String) -> Unit = { _, _ -> },
    private val overallMs: Long = 20_000,
) : WeatherHttp {
    override suspend fun get(url: String): HttpOutcome {
        if (!url.startsWith(WEATHER_PREFIX, ignoreCase = true)) return HttpOutcome.Failed
        val started = System.nanoTime()
        val connection = AtomicReference<HttpURLConnection?>()
        val cause = AtomicReference<String?>()
        // Not a child of the caller: a blocked connect or name lookup cannot be interrupted, and nothing may wait for it.
        val work = CoroutineScope(SupervisorJob() + io).async { read(url, connection, cause) }
        var outcome = "cancelled"
        try {
            val answer = withTimeoutOrNull(overallMs) { work.await() }
            outcome = when (answer) {
                null -> "timeout"
                is HttpOutcome.Body -> "ok"
                HttpOutcome.NotFound -> "not_found"
                HttpOutcome.Failed -> cause.get()?.let { "failed $it" } ?: "failed"
            }
            return answer ?: HttpOutcome.Failed
        } finally {
            work.cancel()
            close(connection.get())
            log((System.nanoTime() - started) / 1_000_000, outcome)
        }
    }

    /** [cause] gets why a failure failed, for the log only: a status code or an exception's class, never the address. */
    private fun CoroutineScope.read(
        url: String,
        held: AtomicReference<HttpURLConnection?>,
        cause: AtomicReference<String?>,
    ): HttpOutcome {
        var connection: HttpURLConnection? = null
        return try {
            connection = open(url)
            held.set(connection)
            // The caller may have given up while this was opening, before there was anything for it to close.
            if (!isActive) return HttpOutcome.Failed
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.setRequestProperty("User-Agent", WEATHER_USER_AGENT)
            connection.setRequestProperty("Accept", "application/geo+json")
            // Deliberately unset: the platform then negotiates gzip and unwraps it, so the cap counts decompressed bytes.
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> Unit
                HttpURLConnection.HTTP_NOT_FOUND -> return HttpOutcome.NotFound
                else -> {
                    cause.set("http ${connection.responseCode}")
                    return HttpOutcome.Failed
                }
            }
            val bytes = connection.inputStream.use { it.readNBytes(maxBytes + 1) }
            if (bytes.size > maxBytes) {
                cause.set("too_large")
                return HttpOutcome.Failed
            }
            HttpOutcome.Body(String(bytes, Charsets.UTF_8))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline, refused, or a malformed address: all the same to the owner, but not to the log.
            cause.set(e.javaClass.simpleName)
            HttpOutcome.Failed
        } finally {
            close(connection)
        }
    }

    private fun close(connection: HttpURLConnection?) {
        runCatching { connection?.disconnect() }
    }
}
