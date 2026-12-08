package me.jhot.swiftcurrent.clock.ring

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StillInClockNoticeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = "com.google.android.deskclock"

    // Clock guards its alarm list with SET_ALARM, which Swiftcurrent no longer holds: the button opens Clock itself.
    @Test
    fun openClock_opensTheClockAppsLauncherEntry_notItsGuardedAlarmList() {
        val pm = shadowOf(context.packageManager)
        val list = ComponentName(clock, "com.android.deskclock.HandleApiCalls")
        pm.addActivityIfNotPresent(list)
        pm.addIntentFilterForActivity(list, IntentFilter(AlarmClock.ACTION_SHOW_ALARMS).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        val main = ComponentName(clock, "com.android.deskclock.DeskClock")
        pm.addActivityIfNotPresent(main)
        pm.addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })

        assertTrue(RingNotifications(context).stillInClock(4, "Standup"))

        val posted = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.single()
        val opened = shadowOf(posted.contentIntent).savedIntent
        assertEquals(main, opened.component)
        assertEquals(main, shadowOf(posted.actions.single().actionIntent).savedIntent.component)
    }
}
