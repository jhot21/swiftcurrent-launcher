package me.jhot.swiftcurrent.shell

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ClockAppTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val pm = context.packageManager
    private val own = context.packageName
    private val clock = "com.google.android.deskclock"

    /** An app with a launcher entry and, if [showsAlarms], an activity for SHOW_ALARMS. */
    private fun install(pkg: String, showsAlarms: Boolean = true, launcher: Boolean = true, system: Boolean = false) {
        val shadow = shadowOf(pm)
        if (showsAlarms) {
            val handler = ComponentName(pkg, "$pkg.HandleApiCalls")
            shadow.addActivityIfNotPresent(handler)
            shadow.addIntentFilterForActivity(
                handler,
                IntentFilter(AlarmClock.ACTION_SHOW_ALARMS).apply { addCategory(Intent.CATEGORY_DEFAULT) },
            )
        }
        if (launcher) {
            val main = ComponentName(pkg, "$pkg.Main")
            shadow.addActivityIfNotPresent(main)
            shadow.addIntentFilterForActivity(
                main,
                IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
            )
        }
        if (system) {
            shadow.getInternalMutablePackageInfo(pkg).applicationInfo!!.flags =
                shadow.getInternalMutablePackageInfo(pkg).applicationInfo!!.flags or ApplicationInfo.FLAG_SYSTEM
        }
    }

    @Test
    fun clockApp_opensTheSystemClocksLauncherEntry() {
        install(clock)
        val intent = ClockApp.intent(pm, own)!!
        assertEquals(ComponentName(clock, "$clock.Main"), intent.component)
        assertEquals(Intent.ACTION_MAIN, intent.action)
    }

    // Swiftcurrent answers SHOW_ALARMS itself now; it must never pick itself as "the clock app".
    @Test
    fun clockApp_neverReturnsOwnPackage() {
        install(own)
        assertNull(ClockApp.intent(pm, own))
    }

    @Test
    fun clockApp_noClockApp_isNull() {
        assertNull(ClockApp.intent(pm, own))
    }

    // An app that handles the intent but has no launcher entry cannot be opened on its own.
    @Test
    fun clockApp_skipsAnAppWithoutALauncherEntry() {
        install("org.headless", launcher = false)
        install(clock)
        assertEquals(clock, ClockApp.intent(pm, own)?.component?.packageName)
    }

    @Test
    fun clockApp_prefersTheSystemClockOverAnotherApp() {
        install("org.other")
        install(clock, system = true)
        assertEquals(clock, ClockApp.intent(pm, own)?.component?.packageName)
    }
}
