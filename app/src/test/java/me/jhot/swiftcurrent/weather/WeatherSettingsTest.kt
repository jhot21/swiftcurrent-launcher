package me.jhot.swiftcurrent.weather

import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.shortcuts.MemoryLauncherStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

class WeatherSettingsTest {
    @Test
    fun the_gate_follows_the_latest_persisted_opt_in() = runBlocking {
        val store = MemoryLauncherStore()
        val enabled = weatherEnabledFrom(store)
        assertFalse(enabled())
        store.update { it.copy(settings = it.settings.copy(weatherEnabled = true)) }
        assertTrue(enabled())
        store.update { it.copy(settings = it.settings.copy(weatherEnabled = false)) }
        assertFalse(enabled())
    }

    @Test
    fun the_cache_age_follows_the_latest_persisted_refresh_minutes() = runBlocking {
        val store = MemoryLauncherStore()
        val maxAge = weatherMaxAgeFrom(store)
        assertEquals(Duration.ofMinutes(30), maxAge())
        store.update { it.copy(settings = it.settings.copy(weatherRefreshMinutes = 45)) }
        assertEquals(Duration.ofMinutes(45), maxAge())
    }
}
