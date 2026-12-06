package me.jhot.swiftcurrent.clock.api

import android.content.ComponentName
import android.content.Intent
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.FakeDependenciesApp
import me.jhot.swiftcurrent.HomeActivity
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.ui.AlarmDraft
import me.jhot.swiftcurrent.lock.Screen
import me.jhot.swiftcurrent.shell.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = FakeDependenciesApp::class)
class ApiActivityTest {
    private fun start(intent: Intent, kind: Class<out ApiActivity> = AlarmChangeActivity::class.java): ApiActivity {
        val activity = Robolectric.buildActivity(kind, intent).setup().get()
        settle()
        return activity
    }

    /** The work runs off the main thread, then posts its toast and finish back to it: wait for both. */
    private fun settle() {
        runBlocking { app.awaitAlarmWork() }
        ShadowLooper.idleMainLooper()
    }

    // Skip UI: the caller wants no confirmation, so it is saved at once and only toasted.
    @Test
    fun setAlarm_skipUi_savesTheAlarm_toastsAndFinishes() {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, 7)
            .putExtra(AlarmClock.EXTRA_MINUTES, 30)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Gym")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val activity = start(intent)
        val fake = (activity.application as FakeDependenciesApp).fake

        assertTrue(activity.isFinishing)
        val saved = runBlocking { fake.alarmStore.readAll() }.single().first
        assertEquals("Gym", saved.label)
        assertEquals(LocalTime.of(7, 30), (saved.rule as Rule.Once).time)
        assertTrue(ShadowToast.getTextOfLatestToast().startsWith("Alarm set for "))
        assertEquals(1, fake.alarmReconciles.get())
    }

    @Test
    fun invalidRequest_savesNothingAndFinishes() {
        val activity = start(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, 99))
        val fake = (activity.application as FakeDependenciesApp).fake

        assertTrue(activity.isFinishing)
        assertEquals(0, runBlocking { fake.alarmStore.readAll() }.size)
    }

    private val app get() = ApplicationProvider.getApplicationContext<FakeDependenciesApp>()

    /** The overlay the shell shows once Home is up. */
    private fun overlayOnHome(): Overlay {
        app.shellState.screenChanged(Screen.Home)
        return app.shellState.overlay.value
    }

    @Test
    fun showAlarms_opensTheOverlay() {
        // Through the open alias's own class, the one SHOW_ALARMS reaches.
        val activity = start(Intent(AlarmClock.ACTION_SHOW_ALARMS), AlarmListActivity::class.java)

        assertTrue(activity.isFinishing)
        assertEquals(HomeActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
        assertEquals(Overlay.Alarms(), overlayOnHome())
    }

    @Test
    fun createWithoutSkipUi_savesNothingUntilSave() {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, 7)
            .putExtra(AlarmClock.EXTRA_MINUTES, 30)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Gym")
        val activity = start(intent)
        val fake = app.fake

        assertTrue(activity.isFinishing)
        assertEquals(0, runBlocking { fake.alarmStore.readAll() }.size)
        assertEquals(0, fake.alarmReconciles.get())
        assertNull(ShadowToast.getTextOfLatestToast())
        assertEquals(HomeActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
        val draft = (overlayOnHome() as Overlay.Alarms).draft!!
        assertEquals(AlarmDraft(time = LocalTime.of(7, 30), label = "Gym"), draft)

        // The owner's Save is what writes it.
        runBlocking { fake.alarms.save(draft) }
        assertEquals("Gym", runBlocking { fake.alarmStore.readAll() }.single().first.label)
    }

    // SHOW_ALARMS is open to any app; that way in must not lead to the alarm-changing intents, which need SET_ALARM.
    @Test
    fun openAlias_refusesAlarmChanges() {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .setComponent(ComponentName(app.packageName, "me.jhot.swiftcurrent.AlarmListApi"))
            .putExtra(AlarmClock.EXTRA_HOUR, 7)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val activity = start(intent, AlarmListActivity::class.java)

        assertTrue(activity.isFinishing)
        assertEquals(0, runBlocking { app.fake.alarmStore.readAll() }.size)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    /** Each alarm-changing action, sent straight to the open class, changes nothing and opens nothing. */
    @Test
    fun openClass_refusesEveryGuardedAction() {
        val all = { a: String -> Intent(a).putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_ALL) }
        runBlocking { app.fake.alarmStore.save(me.jhot.swiftcurrent.clock.Alarm(0, Rule.Once(LocalTime.of(9, 0), java.time.LocalDate.of(2099, 1, 1)), "Kept", true)) }
        for (intent in listOf(set(7, "Gym"), all(AlarmClock.ACTION_DISMISS_ALARM), Intent(AlarmClock.ACTION_SNOOZE_ALARM))) {
            val activity = start(intent, AlarmListActivity::class.java)
            assertTrue(intent.action, activity.isFinishing)
            assertNull(intent.action, shadowOf(activity).nextStartedActivity)
        }
        assertEquals(listOf("Kept"), labels())
        assertTrue(app.fake.alarmActions.isEmpty())
        assertEquals(0, app.fake.alarmReconciles.get())
    }

    /** A SET_ALARM with no hour reads as "show the list", but only SHOW_ALARMS itself may use the open class. */
    @Test
    fun openClass_refusesSetAlarmWithoutAnHour() {
        val activity = start(Intent(AlarmClock.ACTION_SET_ALARM), AlarmListActivity::class.java)
        assertTrue(activity.isFinishing)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    /** Ruling R11b-6: a headless request never brings up the notification permission dialog. */
    @Test
    fun setAlarm_skipUi_asksForNoPermission() {
        val activity = start(set(7, "Gym"))
        assertEquals(listOf("Gym"), labels())
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    private fun set(hour: Int, label: String) = Intent(AlarmClock.ACTION_SET_ALARM)
        .putExtra(AlarmClock.EXTRA_HOUR, hour)
        .putExtra(AlarmClock.EXTRA_MINUTES, 0)
        .putExtra(AlarmClock.EXTRA_MESSAGE, label)
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)

    private fun labels() = runBlocking { app.fake.alarmStore.readAll() }.map { it.first.label }.sorted()

    // Emulator, Task 11a: three SET_ALARMs sent back to back (Tasker can) made one alarm. The later ones reached the
    // still-open activity as new intents ("delivered to currently running top-most instance") and were dropped.
    @Test
    fun setAlarmsBackToBack_eachOneIsSaved() {
        val controller = Robolectric.buildActivity(AlarmChangeActivity::class.java, set(6, "One")).setup()
        controller.newIntent(set(7, "Two"))
        controller.newIntent(set(8, "Three"))
        settle()

        assertEquals(listOf("One", "Three", "Two"), labels())
        assertTrue(controller.get().isFinishing)
    }

    // Review 11a: an instance opened through the open alias, still handling SHOW_ALARMS, gets no right to change
    // alarms from a later intent, whichever alias that one names.
    @Test
    fun openActivity_neverGainsTheRightToChangeAlarms() {
        val controller = Robolectric.buildActivity(AlarmListActivity::class.java, Intent(AlarmClock.ACTION_SHOW_ALARMS)).setup()
        controller.newIntent(set(7, "Sneaky").setComponent(ComponentName(app.packageName, "me.jhot.swiftcurrent.AlarmClockApi")))
        controller.newIntent(Intent(AlarmClock.ACTION_DISMISS_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_ALL))
        settle()

        assertEquals(emptyList<String?>(), labels())
        assertTrue(controller.get().isFinishing)
    }

    // Review 11a: a SET_ALARM through the guarded alias while the list request is still open is saved; it reaches its
    // own activity, not the open one.
    @Test
    fun setAlarm_whileTheOpenActivityIsStillOpen_isSaved() {
        val open = Robolectric.buildActivity(AlarmListActivity::class.java, Intent(AlarmClock.ACTION_SHOW_ALARMS)).setup()
        val guarded = Robolectric.buildActivity(AlarmChangeActivity::class.java, set(7, "Gym")).setup()
        settle()

        assertEquals(listOf("Gym"), labels())
        assertTrue(open.get().isFinishing)
        assertTrue(guarded.get().isFinishing)
    }
}
