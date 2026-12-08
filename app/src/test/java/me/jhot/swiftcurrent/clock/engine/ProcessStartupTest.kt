package me.jhot.swiftcurrent.clock.engine

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import me.jhot.swiftcurrent.FakeDependenciesApp
import me.jhot.swiftcurrent.SwiftcurrentApp
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.shell.FakeDependencies
import me.jhot.swiftcurrent.shell.LauncherDependencies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The app as Android starts it in the alarm process, which may be before the first unlock. */
internal class AlarmProcessApp : SwiftcurrentApp() {
    var dependenciesBuilt = 0

    override fun currentProcessName() = "me.jhot.swiftcurrent:alarm"

    override fun createDependencies(): LauncherDependencies {
        dependenciesBuilt++
        return FakeDependencies(LauncherData(), emptyList())
    }
}

@RunWith(RobolectricTestRunner::class)
class ProcessStartupTest {
    @Test
    fun alarmProcessName_isRecognised() {
        assertTrue(isAlarmProcess("me.jhot.swiftcurrent:alarm"))
        assertFalse(isAlarmProcess("me.jhot.swiftcurrent"))
        assertFalse(isAlarmProcess("me.jhot.swiftcurrent:alarmish"))
    }

    @Test
    @Config(application = AlarmProcessApp::class)
    fun alarmProcess_buildsNoLauncherDependencies_andRegistersNoReceiver() {
        val app = ApplicationProvider.getApplicationContext<AlarmProcessApp>()

        assertEquals(0, app.dependenciesBuilt)
        assertEquals(emptyList<String>(), launcherReceivers(app))
        // Nor does it signal itself: the receiver that started it already has work to do.
        assertTrue(shadowOf(app as Application).broadcastIntents.isEmpty())
    }

    @Test
    @Config(application = FakeDependenciesApp::class)
    fun launcherProcess_asksTheAlarmProcessToReconcile() {
        val app = ApplicationProvider.getApplicationContext<FakeDependenciesApp>()

        val sent = shadowOf(app as Application).broadcastIntents
        val reconcile = sent.filter { it.component?.className == CommandReceiver::class.java.name }
        assertEquals(1, reconcile.size)
        assertEquals(ClockCommands.ACTION_RECONCILE, reconcile.single().action)
        assertEquals(app.packageName, reconcile.single().component!!.packageName)
        // So the check above can fail.
        assertTrue(launcherReceivers(app).isNotEmpty())
    }

    /** Receivers the app registered itself; Robolectric also registers the manifest's, a library's among them. */
    private fun launcherReceivers(app: Application) = shadowOf(app).registeredReceivers
        .map { it.broadcastReceiver.javaClass.name }
        .filter { it.startsWith("me.jhot.swiftcurrent.") && !it.startsWith("me.jhot.swiftcurrent.clock.engine.") }
}
