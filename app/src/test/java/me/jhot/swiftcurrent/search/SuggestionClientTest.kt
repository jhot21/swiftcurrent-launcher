package me.jhot.swiftcurrent.search

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private class FakeConnection(
    private val status: Int = 200,
    private val body: String = """["q",["one"]]""",
    /** A read that waits here, as a stuck network does: a disconnect does not release it. */
    private val stuck: CountDownLatch? = null,
) : HttpURLConnection(URL("https://example.com/")) {
    @Volatile var disconnected = false
    val reading = CountDownLatch(1)
    val headers = HashMap<String, String>()

    override fun setRequestProperty(key: String, value: String) {
        headers[key] = value
    }

    override fun getResponseCode() = status

    override fun getInputStream(): InputStream {
        reading.countDown()
        stuck?.await(30, TimeUnit.SECONDS)
        return ByteArrayInputStream(body.toByteArray())
    }

    override fun connect() {}

    override fun usingProxy() = false

    override fun disconnect() {
        disconnected = true
    }
}

class SuggestionClientTest {
    private val url = "https://example.com/s?q=secret"
    private val release = CountDownLatch(1)
    private val logged = CopyOnWriteArrayList<String>()

    @After fun freeStuckThreads() = release.countDown()

    private fun client(connection: HttpURLConnection, timeoutMs: Long = 1_000) =
        HttpSuggestionClient(open = { connection }, timeoutMs = timeoutMs, log = { _, outcome -> logged += outcome })

    private fun fetch(connection: FakeConnection) = runBlocking { client(connection).fetch(url) }

    @Test
    fun reads_an_opensearch_answer() {
        assertEquals(listOf("python", "pytest"), fetch(FakeConnection(body = """["py",["python","pytest"],["d"]]""")))
    }

    @Test
    fun an_empty_list_is_an_answer_and_a_bad_body_is_not() {
        assertEquals(emptyList<String>(), parseSuggestions("""["q",[]]"""))
        for (bad in listOf("", "{}", "<html>", """["q"]""", """["q","x"]""")) assertNull(bad, parseSuggestions(bad))
        assertEquals(listOf("a"), parseSuggestions("""["q",[1,null,{},["x"],"a"]]"""))
    }

    @Test
    fun the_request_is_plain() {
        val connection = FakeConnection()
        // The client as the app makes it, so its own limit is what is checked.
        runBlocking { HttpSuggestionClient(open = { connection }).fetch(url) }
        assertFalse(connection.instanceFollowRedirects)
        assertFalse(connection.useCaches)
        assertEquals("Swiftcurrent", connection.headers["User-Agent"])
        assertEquals(1_000, connection.connectTimeout)
        assertEquals(1_000, connection.readTimeout)
        assertTrue(connection.disconnected)
    }

    @Test
    fun only_https_is_opened() = runBlocking {
        var opened = 0
        val client = HttpSuggestionClient(open = { opened++; FakeConnection() })
        assertNull(client.fetch("http://example.com/"))
        assertEquals(0, opened)
    }

    @Test
    fun a_redirect_or_error_status_is_a_failure() {
        for (status in listOf(302, 404, 500)) assertNull("$status", fetch(FakeConnection(status = status)))
    }

    @Test
    fun an_oversized_answer_is_a_failure() {
        val head = """["q",["a"]]"""
        assertEquals(listOf("a"), fetch(FakeConnection(body = head + " ".repeat(64 * 1024 - head.length))))
        assertNull(fetch(FakeConnection(body = head + " ".repeat(64 * 1024 - head.length + 1))))
    }

    @Test
    fun a_failure_to_connect_is_a_failure() = runBlocking {
        val failures = listOf(IOException(), UnknownHostException(), SecurityException(), IllegalArgumentException(), ClassCastException())
        for (failure in failures) assertNull("$failure", HttpSuggestionClient(open = { throw failure }).fetch(url))
    }

    @Test
    fun a_stuck_request_times_out_without_waiting_for_its_thread() = runBlocking {
        val connection = FakeConnection(stuck = release)
        withTimeout(1_000) { assertNull(client(connection, timeoutMs = 50).fetch(url)) }
        assertTrue(connection.disconnected)
        assertEquals(listOf("timeout"), logged.toList())
    }

    @Test
    fun cancelling_disconnects_and_does_not_wait() = runBlocking {
        val connection = FakeConnection(stuck = release)
        val job = launch(Dispatchers.Default) { client(connection, timeoutMs = 30_000).fetch(url) }
        assertTrue(connection.reading.await(5, TimeUnit.SECONDS))
        withTimeout(1_000) { job.cancelAndJoin() }
        assertTrue(connection.disconnected)
        assertEquals(listOf("cancelled"), logged.toList())
    }

    @Test
    fun stuck_requests_cannot_take_every_thread_the_app_shares() = runBlocking {
        val opened = AtomicInteger()
        val client = HttpSuggestionClient(open = { opened.incrementAndGet(); release.await(30, TimeUnit.SECONDS); FakeConnection() }, timeoutMs = 30_000)
        val asks = List(10) { launch(Dispatchers.Default) { client.fetch(url) } }
        Thread.sleep(500)
        // A name lookup that never answers holds its thread; only a few may be held at once.
        assertEquals(3, opened.get())
        asks.forEach { it.cancelAndJoin() }
    }

    @Test
    fun the_log_never_carries_the_address() {
        fetch(FakeConnection())
        fetch(FakeConnection(status = 500))
        assertEquals(listOf("ok", "failed"), logged.toList())
    }
}
