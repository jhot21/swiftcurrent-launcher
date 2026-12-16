package me.jhot.swiftcurrent.weather

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private class FakeConnection(
    private val status: Int = 200,
    private val body: String = """{"ok":true}""",
    /** A read that waits here, as a stuck network does: a disconnect does not release it. */
    private val stuck: CountDownLatch? = null,
    private val readBlowsUp: Boolean = false,
    private val connectFails: IOException? = null,
) : HttpURLConnection(URL("https://api.weather.gov/")) {
    @Volatile var disconnected = false
    val reading = CountDownLatch(1)
    val headers = HashMap<String, String>()

    override fun setRequestProperty(key: String, value: String) {
        headers[key] = value
    }

    override fun getResponseCode(): Int {
        connectFails?.let { throw it }
        return status
    }

    override fun getInputStream(): InputStream {
        reading.countDown()
        stuck?.await(30, TimeUnit.SECONDS)
        if (readBlowsUp) throw IOException("read failed")
        return ByteArrayInputStream(body.toByteArray())
    }

    override fun connect() {}

    override fun usingProxy() = false

    override fun disconnect() {
        disconnected = true
    }
}

class WeatherHttpTest {
    private val url = "https://api.weather.gov/points/39.7456,-97.0892"
    private val release = CountDownLatch(1)

    @After fun freeStuckThreads() = release.countDown()

    private fun client(connection: HttpURLConnection, timeoutMs: Int = 5_000) =
        HttpWeatherHttp(open = { connection }, timeoutMs = timeoutMs)

    private fun get(connection: HttpURLConnection) = runBlocking { client(connection).get(url) }

    @Test
    fun only_the_nws_origin_is_opened() = runBlocking {
        var opened = 0
        val client = HttpWeatherHttp(open = { opened++; FakeConnection() })
        for (bad in listOf(
            "http://api.weather.gov/points/39.7456,-97.0892",
            "https://evil.example/points/39.7456,-97.0892",
            "https://api.weather.gov.evil.example/points/39.7456,-97.0892",
        )) {
            assertEquals(bad, HttpOutcome.Failed, client.get(bad))
        }
        assertEquals(0, opened)
    }

    @Test
    fun a_200_reads_the_body_with_plain_headers() {
        val connection = FakeConnection(body = """{"id":"x"}""")
        // The client as the app makes it, so its own defaults are what is checked.
        assertEquals(HttpOutcome.Body("""{"id":"x"}"""), runBlocking { HttpWeatherHttp(open = { connection }).get(url) })
        assertEquals(WEATHER_USER_AGENT, connection.headers["User-Agent"])
        assertEquals("application/geo+json", connection.headers["Accept"])
        assertEquals(null, connection.headers["Accept-Encoding"])
        assertFalse(connection.instanceFollowRedirects)
        assertFalse(connection.useCaches)
        assertEquals(10_000, connection.connectTimeout)
        assertEquals(10_000, connection.readTimeout)
        assertTrue(connection.disconnected)
    }

    @Test
    fun a_200_is_a_body() {
        assertEquals(HttpOutcome.Body("""{"a":1}"""), get(FakeConnection(body = """{"a":1}""")))
    }

    @Test
    fun a_404_is_not_found() {
        assertEquals(HttpOutcome.NotFound, get(FakeConnection(status = 404)))
    }

    @Test
    fun a_redirect_or_error_status_is_a_failure() {
        for (status in listOf(301, 302, 500)) assertEquals("$status", HttpOutcome.Failed, get(FakeConnection(status = status)))
    }

    @Test
    fun a_body_over_the_cap_is_a_failure_and_one_at_the_cap_is_not() {
        val max = 512 * 1024
        assertEquals(HttpOutcome.Body("a".repeat(max)), get(FakeConnection(body = "a".repeat(max))))
        assertEquals(HttpOutcome.Failed, get(FakeConnection(body = "a".repeat(max + 1))))
    }

    @Test
    fun an_io_failure_while_reading_is_a_failure() {
        assertEquals(HttpOutcome.Failed, get(FakeConnection(readBlowsUp = true)))
    }

    @Test
    fun gating_switched_off_mid_refresh_stops_the_next_call() = runBlocking {
        var enabled = true
        var calls = 0
        val inner = WeatherHttp { calls++; HttpOutcome.Body("{}") }
        val gated = GatedWeatherHttp(inner) { enabled }
        assertEquals(HttpOutcome.Body("{}"), gated.get(url))
        enabled = false
        assertEquals(HttpOutcome.Failed, gated.get(url))
        assertEquals(1, calls)
    }

    @Test
    fun cancelling_disconnects_and_does_not_wait() = runBlocking {
        val connection = FakeConnection(stuck = release)
        val job = launch(Dispatchers.Default) { client(connection, timeoutMs = 30_000).get(url) }
        assertTrue(connection.reading.await(5, TimeUnit.SECONDS))
        withTimeout(1_000) { job.cancelAndJoin() }
        assertTrue(connection.disconnected)
    }

    @Test
    fun an_overall_timeout_fails_disconnects_and_logs_timeout() = runBlocking {
        val connection = FakeConnection(stuck = release)
        val logged = mutableListOf<String>()
        val client = HttpWeatherHttp(
            open = { connection },
            log = { _, outcome -> logged += outcome },
            overallMs = 100,
        )
        val answer = async(Dispatchers.Default) { client.get(url) }
        assertTrue(connection.reading.await(5, TimeUnit.SECONDS))
        assertEquals(HttpOutcome.Failed, withTimeout(5_000) { answer.await() })
        assertTrue(connection.disconnected)
        assertEquals(listOf("timeout"), logged)
    }

    private fun logOf(connection: HttpURLConnection): List<String> {
        val logged = mutableListOf<String>()
        val client = HttpWeatherHttp(open = { connection }, log = { _, outcome -> logged += outcome })
        assertEquals(HttpOutcome.Failed, runBlocking { client.get(url) })
        return logged
    }

    @Test
    fun a_failed_request_logs_its_cause_not_just_failed() {
        assertEquals(listOf("failed http 503"), logOf(FakeConnection(status = 503)))
        assertEquals(listOf("failed http 301"), logOf(FakeConnection(status = 301)))
        assertEquals(listOf("failed SocketTimeoutException"), logOf(FakeConnection(connectFails = java.net.SocketTimeoutException())))
        assertEquals(listOf("failed UnknownHostException"), logOf(FakeConnection(connectFails = java.net.UnknownHostException())))
        assertEquals(listOf("failed too_large"), logOf(FakeConnection(body = "a".repeat(512 * 1024 + 1))))
    }

    @Test
    fun the_user_agent_identifies_only_the_app() {
        assertEquals("Swiftcurrent (https://github.com/jhot21/swiftcurrent-launcher)", WEATHER_USER_AGENT)
        assertFalse(WEATHER_USER_AGENT.contains("@"))
        assertFalse(WEATHER_USER_AGENT.contains("android"))
        assertFalse(WEATHER_USER_AGENT.contains("Build"))
    }
}
