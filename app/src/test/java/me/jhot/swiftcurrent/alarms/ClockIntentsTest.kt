package me.jhot.swiftcurrent.alarms

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class ClockIntentsTest {
    private val zone = ZoneId.of("America/Denver")

    @Test
    fun set_carries_hour_minute_label_and_skips_ui() {
        val intent = ClockIntents.set(ZonedDateTime.of(2026, 11, 10, 14, 5, 0, 0, zone).toInstant(), "Standup", zone)
        assertEquals(AlarmClock.ACTION_SET_ALARM, intent.action)
        assertEquals(14, intent.getIntExtra(AlarmClock.EXTRA_HOUR, -1))
        assertEquals(5, intent.getIntExtra(AlarmClock.EXTRA_MINUTES, -1))
        assertEquals("Standup", intent.getStringExtra(AlarmClock.EXTRA_MESSAGE))
        assertTrue(intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false))
        // A repeating alarm would not be deleted after it rings.
        assertFalse(intent.hasExtra(AlarmClock.EXTRA_DAYS))
    }

    @Test
    fun dismiss_searches_by_label() {
        val intent = ClockIntents.dismiss("Standup")
        assertEquals(AlarmClock.ACTION_DISMISS_ALARM, intent.action)
        assertEquals(AlarmClock.ALARM_SEARCH_MODE_LABEL, intent.getStringExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE))
        assertEquals("Standup", intent.getStringExtra(AlarmClock.EXTRA_MESSAGE))
    }

    @Test
    fun return_home_is_a_marked_home_intent_for_this_app() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = ClockIntents.returnHome(context)
        assertTrue(intent.hasCategory(Intent.CATEGORY_HOME))
        assertEquals(context.packageName, intent.`package`)
        assertTrue(intent.getBooleanExtra(ClockIntents.EXTRA_FROM_CLOCK, false))
    }
}
