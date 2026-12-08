package me.jhot.swiftcurrent

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.clock.engine.ClockCommands
import me.jhot.swiftcurrent.context.DefaultMeldModes
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.shell.FakeDependencies
import me.jhot.swiftcurrent.shell.LauncherDependencies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Runs the real activity against fakes, so the app's own start-up read is the baseline to count from. */
internal class FakeDependenciesApp : SwiftcurrentApp() {
    // Lazy: FakeDependencies asks ApplicationProvider for this very app, which does not exist yet in a constructor.
    val fake by lazy { FakeDependencies(LauncherData(), emptyList()) }
    override fun createDependencies(): LauncherDependencies = fake
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = FakeDependenciesApp::class)
class HomeActivityResumeTest {
    @get:org.junit.Rule
    val watchdog = WatchdogTimeout()

    // Meld sends nothing for an inactive mode that is created, renamed or deleted, and a grant made in
    // Settings arrives silently too, so every return to Home has to read the context again.
    @Test
    fun every_resume_refreshes_the_context() {
        val controller = Robolectric.buildActivity(HomeActivity::class.java).setup()
        val fake = (controller.get().application as FakeDependenciesApp).fake
        val afterFirstResume = fake.contextRefreshes.get()
        assertTrue("first resume should read", afterFirstResume >= 1)

        controller.pause().stop().restart().start().resume()

        assertEquals(afterFirstResume + 1, fake.contextRefreshes.get())
    }

    // Home resuming is one of the calendar check's triggers; the alarm process does the work.
    @Test
    fun every_resume_asks_the_alarm_process_to_reconcile() {
        val controller = Robolectric.buildActivity(HomeActivity::class.java).setup()
        val app = controller.get().application
        fun reconciles() = shadowOf(app).broadcastIntents.count { it.action == ClockCommands.ACTION_RECONCILE }
        val afterFirstResume = reconciles()
        assertTrue("first resume should ask", afterFirstResume >= 1)

        controller.pause().stop().restart().start().resume()

        assertEquals(afterFirstResume + 1, reconciles())
    }

    // The import of the Clock-handoff alarms runs when the launcher process starts, as after an update.
    @Test
    fun the_process_start_imports_old_alarms() {
        val controller = Robolectric.buildActivity(HomeActivity::class.java).setup()
        val fake = (controller.get().application as FakeDependenciesApp).fake
        fake.imported.await(5, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(0, fake.imported.count)
    }

    // Meld blocking or unblocking an app changes which Home entries are usable, and only its broadcast says so.
    @Test
    fun blocked_apps_changed_refreshes_the_context() {
        val controller = Robolectric.buildActivity(HomeActivity::class.java).setup()
        val fake = (controller.get().application as FakeDependenciesApp).fake
        val before = fake.contextRefreshes.get()
        controller.get().sendBroadcast(Intent(DefaultMeldModes.ACTION_BLOCKED_APPS_CHANGED))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(before + 1, fake.contextRefreshes.get())
    }
}
