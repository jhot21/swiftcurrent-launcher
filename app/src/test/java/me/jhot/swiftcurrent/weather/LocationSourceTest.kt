package me.jhot.swiftcurrent.weather

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLocationManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private class CountingContext(base: Context) : ContextWrapper(base) {
    var locationManagerLookups = 0

    override fun getSystemService(name: String): Any? {
        if (name == Context.LOCATION_SERVICE) locationManagerLookups++
        return super.getSystemService(name)
    }
}

@RunWith(RobolectricTestRunner::class)
class LocationSourceTest {
    private val now = Instant.parse("2026-12-15T12:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    private lateinit var app: Application
    private lateinit var manager: LocationManager
    private lateinit var shadow: ShadowLocationManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        manager = app.getSystemService(LocationManager::class.java)
        shadow = shadowOf(manager)
        shadow.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        shadow.setProviderEnabled(LocationManager.PASSIVE_PROVIDER, true)
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    private fun grant() = shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun location(lat: Double, lon: Double, time: Instant) =
        Location(LocationManager.NETWORK_PROVIDER).apply {
            latitude = lat
            longitude = lon
            this.time = time.toEpochMilli()
        }

    private fun source(context: Context = app, timeoutMs: Long = 5_000) =
        AndroidLocationSource(context, clock, timeoutMs)

    private suspend fun waitForRequest() {
        withTimeout(2_000) {
            while (shadow.locationUpdateListeners.isEmpty()) yield()
        }
    }

    @Test
    fun without_the_permission_it_returns_null_and_never_asks_for_location() = runBlocking {
        val context = CountingContext(app)
        shadow.setLastKnownLocation(
            LocationManager.NETWORK_PROVIDER,
            location(39.7456, -97.0892, now.minusSeconds(60)),
        )

        assertNull(source(context).current())
        assertEquals(0, context.locationManagerLookups)
    }

    @Test
    fun a_fresh_last_known_location_is_returned_without_a_request() = runBlocking {
        grant()
        val fresh = location(39.7456, -97.0892, now.minusSeconds(10 * 60))
        shadow.setLastKnownLocation(LocationManager.NETWORK_PROVIDER, fresh)

        assertEquals(Fix(39.7456, -97.0892, Instant.ofEpochMilli(fresh.time)), source().current())
        assertTrue(shadow.locationUpdateListeners.isEmpty())
    }

    @Test
    fun with_fine_location_held_the_fix_is_still_only_coarse() = runBlocking {
        grant()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val fresh = location(39.7456, -97.0892, now.minusSeconds(60))
        shadow.setLastKnownLocation(LocationManager.NETWORK_PROVIDER, fresh)

        assertEquals(Fix(39.75, -97.09, Instant.ofEpochMilli(fresh.time)), source().current())
    }

    @Test
    fun the_newest_fresh_last_known_location_wins() = runBlocking {
        grant()
        val older = location(39.7456, -97.0892, now.minusSeconds(20 * 60))
        val newer = location(40.0, -98.0, now.minusSeconds(5 * 60))
        shadow.setLastKnownLocation(LocationManager.NETWORK_PROVIDER, older)
        shadow.setLastKnownLocation(LocationManager.PASSIVE_PROVIDER, newer)

        assertEquals(Fix(40.0, -98.0, Instant.ofEpochMilli(newer.time)), source().current())
        assertTrue(shadow.locationUpdateListeners.isEmpty())
    }

    @Test
    fun a_stale_network_location_falls_back_to_a_fresh_passive_one() = runBlocking {
        grant()
        shadow.setLastKnownLocation(
            LocationManager.NETWORK_PROVIDER,
            location(39.7456, -97.0892, now.minusSeconds(31 * 60)),
        )
        val passive = location(40.0, -98.0, now.minusSeconds(5 * 60))
        shadow.setLastKnownLocation(LocationManager.PASSIVE_PROVIDER, passive)

        assertEquals(Fix(40.0, -98.0, Instant.ofEpochMilli(passive.time)), source().current())
        assertTrue(shadow.locationUpdateListeners.isEmpty())
    }

    @Test
    fun an_old_last_known_location_triggers_one_current_location_request() = runBlocking {
        grant()
        shadow.setLastKnownLocation(
            LocationManager.NETWORK_PROVIDER,
            location(39.7456, -97.0892, now.minusSeconds(31 * 60)).apply {
                // Robolectric's getCurrentLocation treats any fix whose elapsed time is under 10 s as current.
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - 60_000_000_000L
            },
        )

        val result = async { source().current() }
        waitForRequest()
        assertEquals(1, shadow.locationUpdateListeners.size)
        val fresh = location(40.0, -98.0, now)
        shadow.simulateLocation(LocationManager.NETWORK_PROVIDER, fresh)

        assertEquals(Fix(40.0, -98.0, Instant.ofEpochMilli(fresh.time)), withTimeout(2_000) { result.await() })
        assertTrue(shadow.locationUpdateListeners.isEmpty())
    }

    @Test
    fun a_missing_last_known_location_triggers_one_current_location_request() = runBlocking {
        grant()

        val result = async { source().current() }
        waitForRequest()
        assertEquals(1, shadow.locationUpdateListeners.size)
        val fresh = location(40.0, -98.0, now)
        shadow.simulateLocation(LocationManager.NETWORK_PROVIDER, fresh)

        assertEquals(Fix(40.0, -98.0, Instant.ofEpochMilli(fresh.time)), withTimeout(2_000) { result.await() })
        assertTrue(shadow.locationUpdateListeners.isEmpty())
    }

    @Test
    fun a_timeout_returns_null_and_leaves_no_request_registered() = runBlocking {
        grant()

        assertNull(withTimeout(2_000) { source(timeoutMs = 100).current() })
        assertTrue(shadow.locationUpdateListeners.isEmpty())
    }

    @Test
    fun caller_cancellation_is_rethrown_and_leaves_no_request_registered() = runBlocking {
        grant()

        val result = async { source().current() }
        waitForRequest()
        result.cancel()
        val failure = runCatching { withTimeout(2_000) { result.await() } }.exceptionOrNull()

        assertTrue(failure is CancellationException)
        assertTrue(shadow.locationUpdateListeners.isEmpty())
    }

    @Test
    fun the_manifest_declares_coarse_and_fine_but_not_background_location() {
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        val requested = info.requestedPermissions?.toSet().orEmpty()

        assertTrue(Manifest.permission.ACCESS_COARSE_LOCATION in requested)
        // Fine is for reading the Wi-Fi name; weather still rounds (see the test below).
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in requested)
        assertFalse(Manifest.permission.ACCESS_BACKGROUND_LOCATION in requested)
    }
}
