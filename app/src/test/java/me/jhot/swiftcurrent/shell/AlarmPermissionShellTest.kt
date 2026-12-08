package me.jhot.swiftcurrent.shell

import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.HealthState
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.core.LauncherData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalTime
import org.junit.Rule as JUnitRule

/** The notification permission at start and from the alarm list, through the shell and the activity's own launcher. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class AlarmPermissionShellTest {
    @get:JUnitRule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val perms = FakePermissions()
    private lateinit var state: ShellState
    private lateinit var model: ShellData
    private val p = NotificationAsk.PERMISSION

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun deps(alarmOn: Boolean): FakeDependencies {
        val deps = FakeDependencies(LauncherData(), emptyList())
        if (alarmOn) runBlocking { deps.alarmStore.save(Alarm(0, Rule.Once(LocalTime.of(7, 0), java.time.LocalDate.of(2099, 1, 1)), "", enabled = true)) }
        state = ShellState()
        model = ShellData(deps, Dispatchers.IO)
        return deps
    }

    /** The start-time check's decisions, in order: whether each asked. */
    private val startChecks = java.util.concurrent.CopyOnWriteArrayList<Boolean>()

    private fun showWithFake(deps: FakeDependencies) {
        compose.setContent {
            LauncherShell(
                deps,
                state = state,
                model = model,
                permissions = { onResult -> perms.also { it.onResult = onResult } },
                onStartChecked = { startChecks += it },
            )
        }
        compose.waitUntil(5_000) { exists("clock") }
    }

    @Test
    fun start_withAnAlarmOn_asksOnce_evenAcrossRecreation() {
        val deps = deps(alarmOn = true)
        showWithFake(deps)
        compose.waitUntil(5_000) { perms.requests.isNotEmpty() }
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { a ->
            a.setContent { LauncherShell(deps, state = state, model = model, permissions = { onResult -> perms.also { it.onResult = onResult } }) }
        }
        compose.waitUntil(5_000) { exists("clock") }
        compose.waitForIdle()
        assertEquals(listOf(p), perms.requests)
    }

    // After an update the old alarms are imported as the launcher starts: the check must see them, not an empty store.
    @Test
    fun start_withAlarmsOnlyTheImportAdds_asks() {
        val deps = deps(alarmOn = false)
        deps.importAdds = Alarm(0, Rule.Once(LocalTime.of(7, 0), java.time.LocalDate.of(2099, 1, 1)), "", enabled = true)
        showWithFake(deps)
        compose.waitUntil(5_000) { perms.requests.isNotEmpty() }
        assertEquals(listOf(p), perms.requests)
    }

    @Test
    fun start_noAlarmOn_asksNothing() {
        showWithFake(deps(alarmOn = false))
        compose.waitUntil(5_000) { startChecks.isNotEmpty() }
        assertEquals(listOf(false), startChecks)
        assertTrue(perms.requests.isEmpty())
    }

    @Test
    fun start_granted_asksNothing() {
        val deps = deps(alarmOn = true)
        deps.grantedPermissions += p
        showWithFake(deps)
        compose.waitUntil(5_000) { startChecks.isNotEmpty() }
        assertEquals(listOf(false), startChecks)
        assertTrue(perms.requests.isEmpty())
    }

    /**
     * The real requester: the start check goes through the activity result API to the system's request, and the
     * system's answer comes back to the list, whose warning goes once notifications are allowed.
     */
    @Test
    fun realLauncher_requestsThroughTheActivity_andTheAnswerReachesTheList() {
        val deps = deps(alarmOn = true)
        deps.fakeAlarmSystem.state = HealthState(notificationsAllowed = false)
        compose.setContent { LauncherShell(deps, state = state, model = model) }
        compose.waitUntil(5_000) { exists("clock") }
        val shadow = shadowOf(compose.activity)
        compose.waitUntil(5_000) { shadow.lastRequestedPermission != null }
        val asked = shadow.lastRequestedPermission
        assertEquals(listOf(p), asked.requestedPermissions.toList())

        compose.runOnUiThread { state.openAlarms() }
        compose.waitUntil(5_000) { exists("health-fix-NOTIFICATIONS") }

        // Allowed in the system dialog.
        deps.grantedPermissions += p
        deps.fakeAlarmSystem.state = HealthState()
        compose.runOnUiThread {
            @Suppress("DEPRECATION")
            compose.activity.onRequestPermissionsResult(asked.requestCode, arrayOf(p), intArrayOf(PackageManager.PERMISSION_GRANTED))
        }
        compose.waitUntil(5_000) { !exists("health-banner") }
    }

    @Test
    fun listAllow_withTheRealLauncher_requestsThroughTheActivity() {
        val deps = deps(alarmOn = false)
        deps.fakeAlarmSystem.state = HealthState(notificationsAllowed = false)
        compose.setContent { LauncherShell(deps, state = state, model = model) }
        compose.waitUntil(5_000) { exists("clock") }
        assertNull(shadowOf(compose.activity).lastRequestedPermission)
        compose.runOnUiThread { state.openAlarms() }
        compose.waitUntil(5_000) { exists("health-fix-NOTIFICATIONS") }
        compose.onNodeWithTag("health-fix-NOTIFICATIONS", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(listOf(p), shadowOf(compose.activity).lastRequestedPermission.requestedPermissions.toList())
    }

    /**
     * A "don't ask again" answered after a rotation: the recreated activity still knows which permission was in flight
     * and that the system offered a rationale before it, so the refusal is recorded for good.
     */
    @Test
    fun refusalForGood_answeredAfterRecreation_isRecorded() {
        val deps = deps(alarmOn = false)
        deps.fakeAlarmSystem.state = HealthState(notificationsAllowed = false)
        // Both through the activity's own setContent, so the saved state finds the same places in the recreated one.
        val show = { a: ComponentActivity -> a.setContent { LauncherShell(deps, state = state, model = model) } }
        compose.activityRule.scenario.onActivity { show(it) }
        compose.waitUntil(5_000) { exists("clock") }
        compose.runOnUiThread { state.openAlarms() }
        compose.waitUntil(5_000) { exists("health-fix-NOTIFICATIONS") }
        shadowOf(compose.activity.packageManager).setShouldShowRequestPermissionRationale(p, true)
        compose.onNodeWithTag("health-fix-NOTIFICATIONS", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        val asked = shadowOf(compose.activity).lastRequestedPermission

        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { show(it) }
        compose.waitUntil(5_000) { exists("health-fix-NOTIFICATIONS") }
        compose.activityRule.scenario.onActivity { a ->
            shadowOf(a.packageManager).setShouldShowRequestPermissionRationale(p, false)
            @Suppress("DEPRECATION")
            a.onRequestPermissionsResult(asked.requestCode, arrayOf(p), intArrayOf(PackageManager.PERMISSION_DENIED))
        }
        compose.waitForIdle()
        assertTrue(deps.fakeAlarmSystem.notificationsBlocked)
    }
}
