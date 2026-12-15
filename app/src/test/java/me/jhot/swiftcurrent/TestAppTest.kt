package me.jhot.swiftcurrent

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.clock.engine.CommandReceiver
import me.jhot.swiftcurrent.clock.engine.FireReceiver
import me.jhot.swiftcurrent.clock.engine.SystemReceiver
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * The alarm process's receivers must not run inside the launcher's test process. They would build a second alarm
 * graph on a background thread for every reconcile the launcher sends, and its database would bind Room's
 * invalidation service after the test ended, which fails whichever test idles next.
 */
@RunWith(AndroidJUnit4::class)
class TestAppTest {
    @Test
    fun the_alarm_process_receivers_are_not_registered() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val alarmProcess = setOf(CommandReceiver::class.java, FireReceiver::class.java, SystemReceiver::class.java)

        val registered = shadowOf(app).registeredReceivers.map { it.broadcastReceiver.javaClass }.filter { it in alarmProcess }

        assertEquals(emptyList<Class<*>>(), registered)
    }
}
