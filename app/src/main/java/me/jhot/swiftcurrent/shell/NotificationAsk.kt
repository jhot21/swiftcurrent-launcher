package me.jhot.swiftcurrent.shell

import android.Manifest
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import me.jhot.swiftcurrent.clock.AlarmSystem
import me.jhot.swiftcurrent.clock.FixPage

/**
 * When the notification permission is asked for. A ring sounds without it, but with no notification it may have no
 * Stop on the lock screen, and snoozed, upcoming and missed notices are not shown; an update from a build that never
 * declared it leaves it denied. So it is asked for:
 * - after an alarm is saved or made without it (spec);
 * - once per process start, if any alarm is on ([atStart]): an update or reboot, not each return to Home;
 * - from the alarm list's warning, on a tap ([fix]).
 *
 * "Don't ask again" is known only from a denial across which the system stopped offering a rationale (it offered one
 * before the request and not after): that is the owner's second refusal. It is kept, and from then on the first two
 * stay quiet and the warning's tap opens the app's notification settings, the one place left to allow it. A denial
 * with no rationale before or after is either a dialog closed without a choice or an earlier "don't ask again" that
 * this app never saw; the automatic asks go on (an instant denial shows nothing), and after a tap on the warning the
 * settings open, since the owner asked to allow it and the dialog did not let them.
 */
class NotificationAsk(
    private val granted: () -> Boolean,
    private val requester: PermissionRequester,
    private val system: AlarmSystem,
    /** The request in flight; kept by the caller across activity recreation. */
    private val inFlight: InFlight = InFlight(),
    private val openSettings: (Intent) -> Unit,
) {
    /** Whether the system offered a rationale before the request in flight, and whether a tap asked. */
    class InFlight(var rationaleBefore: Boolean = false, var fromTap: Boolean = false)

    private val _answers = MutableStateFlow(0)

    /** Counts the answers, so what shows the permission's state can read it again. */
    val answers: StateFlow<Int> = _answers

    /** True once the owner chose "don't ask again" and the permission is still missing. */
    fun deniedForGood(): Boolean = !granted() && system.notificationsBlocked

    /** Whether a request would bring up the system dialog: not granted, and not refused for good. */
    fun canAsk(): Boolean = !granted() && !system.notificationsBlocked

    /** After a save: asks if the dialog can show; true if it asked. */
    fun afterSave(): Boolean = askQuietly()

    /** At start: asks once per process, and only if an alarm is on. */
    suspend fun atStart(anyEnabled: suspend () -> Boolean): Boolean {
        if (!system.claimStartAsk()) return false
        if (granted() || !anyEnabled()) return false
        return askQuietly()
    }

    /** The warning's button: the dialog while it can show, otherwise the app's notification settings. */
    fun fix() {
        if (granted() || deniedForGood()) openNotificationSettings() else request(tap = true)
    }

    /** The system's answer to a request. */
    fun answered(allowed: Boolean) {
        if (allowed) {
            system.notificationsBlocked = false
        } else {
            val rationaleAfter = requester.shouldShowRationale(PERMISSION)
            if (inFlight.rationaleBefore && !rationaleAfter) system.notificationsBlocked = true
            // An explicit refusal (a rationale on either side) is respected; only a denial the dialog never offered
            // a choice for sends a tap on to settings.
            if (inFlight.fromTap && !inFlight.rationaleBefore && !rationaleAfter) openNotificationSettings()
        }
        inFlight.fromTap = false
        _answers.value++
    }

    private fun askQuietly(): Boolean {
        if (granted() || deniedForGood()) return false
        request(tap = false)
        return true
    }

    private fun request(tap: Boolean) {
        inFlight.rationaleBefore = requester.shouldShowRationale(PERMISSION)
        inFlight.fromTap = tap
        requester.request(PERMISSION)
    }

    private fun openNotificationSettings() = openSettings(system.fixIntent(FixPage.APP_NOTIFICATIONS))

    companion object {
        const val PERMISSION = Manifest.permission.POST_NOTIFICATIONS
    }
}

/** The shell's [NotificationAsk], on the activity's own permission launcher; null where there are no alarms. */
@Composable
internal fun rememberNotificationAsk(
    deps: LauncherDependencies,
    permissions: PermissionRequesterFactory,
    openSettings: (Intent) -> Unit,
): NotificationAsk? {
    val system = deps.alarmSystem
    val open by rememberUpdatedState(openSettings)
    // The answer reaches the ask made from this requester, which exists only once the requester does.
    val made = remember { arrayOfNulls<NotificationAsk>(1) }
    val inFlight = rememberSaveable(
        saver = listSaver<NotificationAsk.InFlight, Boolean>({ listOf(it.rationaleBefore, it.fromTap) }) { NotificationAsk.InFlight(it[0], it[1]) },
    ) { NotificationAsk.InFlight() }
    val requester = permissions { permission, granted -> if (permission == NotificationAsk.PERMISSION) made[0]?.answered(granted) }
    return remember(system, requester) {
        system?.let { NotificationAsk({ deps.permissions.permissionGranted(NotificationAsk.PERMISSION) }, requester, it, inFlight) { intent -> open(intent) } }
            .also { made[0] = it }
    }
}
