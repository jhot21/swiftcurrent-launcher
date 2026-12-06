package me.jhot.swiftcurrent.clock.ring

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.os.PowerManager
import android.util.Log

private const val TAG = "RingScreen"

/** What decides how a ring can show itself: through its notification, or only by opening the screen directly. */
data class ScreenState(
    /** Notifications allowed for the app and the ringing channel not blocked. */
    val notificationsShown: Boolean,
    /** The full-screen intent permission is held. */
    val fullScreenAllowed: Boolean,
    /** The screen is on. */
    val interactive: Boolean,
    val keyguardLocked: Boolean,
    /** The ringing screen is already up. */
    val screenShown: Boolean,
)

object RingScreen {
    /**
     * True when a new ring must open the ringing screen itself, because the system will not do it from the ring's
     * notification: notifications are off (the update case: POST_NOTIFICATIONS starts denied), so there is no
     * heads-up and no full-screen intent; or the full-screen intent is denied where the system would have used it
     * (screen off or locked). Otherwise the system shows the screen or the heads-up, as Clock's, and a second display
     * would cover the app in use.
     */
    fun startsItself(state: ScreenState): Boolean = when {
        state.screenShown -> false
        !state.notificationsShown -> true
        !state.fullScreenAllowed -> !state.interactive || state.keyguardLocked
        else -> false
    }

    /** Never throws: anything unreadable counts against the system's path, so the screen opens itself: never unstoppable. */
    fun read(context: Context, screenShown: Boolean): ScreenState {
        val notifications = { context.getSystemService(NotificationManager::class.java) }
        return read(
            screenShown,
            notificationsShown = {
                notifications().areNotificationsEnabled() &&
                    notifications().getNotificationChannel(RingNotifications.CHANNEL_RINGING)
                        ?.importance != NotificationManager.IMPORTANCE_NONE
            },
            fullScreenAllowed = { notifications().canUseFullScreenIntent() },
            interactive = { context.getSystemService(PowerManager::class.java).isInteractive },
            keyguardLocked = { context.getSystemService(KeyguardManager::class.java).isKeyguardLocked },
        )
    }

    /** [read] with its system reads given, for tests: each one that throws takes the value that opens the screen. */
    internal fun read(
        screenShown: Boolean,
        notificationsShown: () -> Boolean,
        fullScreenAllowed: () -> Boolean,
        interactive: () -> Boolean,
        keyguardLocked: () -> Boolean,
        warn: (RuntimeException) -> Unit = { Log.w(TAG, "cannot read the screen state", it) },
    ) = ScreenState(
        notificationsShown = guard(false, warn, notificationsShown),
        fullScreenAllowed = guard(false, warn, fullScreenAllowed),
        interactive = guard(false, warn, interactive),
        keyguardLocked = guard(true, warn, keyguardLocked),
        screenShown = screenShown,
    )

    private fun guard(fallback: Boolean, warn: (RuntimeException) -> Unit, read: () -> Boolean): Boolean = try {
        read()
    } catch (e: RuntimeException) {
        warn(e)
        fallback
    }
}
