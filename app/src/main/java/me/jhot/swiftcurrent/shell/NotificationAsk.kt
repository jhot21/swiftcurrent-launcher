package me.jhot.swiftcurrent.shell

import android.Manifest
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
 * The first two ask only while the system will still show its dialog. Once the owner chose "don't ask again" (it was
 * asked before and the system no longer offers a rationale), only the warning's tap acts, and it opens the app's
 * notification settings, the one place left to allow it.
 */
class NotificationAsk(
    private val granted: () -> Boolean,
    private val requester: PermissionRequester,
    private val system: AlarmSystem,
    private val openSettings: (Intent) -> Unit,
) {
    private val _answers = MutableStateFlow(0)

    /** Counts the answers, so what shows the permission's state can read it again. */
    val answers: StateFlow<Int> = _answers

    /** True when the system would answer a request with a denial and no dialog. */
    fun deniedForGood(): Boolean = !granted() && system.notificationsAsked && !requester.shouldShowRationale(PERMISSION)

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
        if (granted() || deniedForGood()) openSettings(system.fixIntent(FixPage.APP_NOTIFICATIONS)) else request()
    }

    /** The system's answer. */
    fun answered() {
        _answers.value++
    }

    private fun askQuietly(): Boolean {
        if (granted() || deniedForGood()) return false
        request()
        return true
    }

    private fun request() {
        system.notificationsAsked = true
        requester.request(PERMISSION)
    }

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
    val requester = permissions { permission, _ -> if (permission == NotificationAsk.PERMISSION) made[0]?.answered() }
    return remember(system, requester) {
        system?.let { NotificationAsk({ deps.permissionGranted(NotificationAsk.PERMISSION) }, requester, it) { intent -> open(intent) } }
            .also { made[0] = it }
    }
}
