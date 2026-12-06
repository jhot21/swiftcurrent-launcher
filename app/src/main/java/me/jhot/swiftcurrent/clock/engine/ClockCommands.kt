package me.jhot.swiftcurrent.clock.engine

import android.content.Context
import android.content.Intent
import android.util.Log
import me.jhot.swiftcurrent.clock.Token

/** How the launcher process asks the alarm process to act; only the alarm process changes alarm state. */
object ClockCommands {
    const val ACTION_RECONCILE = "me.jhot.swiftcurrent.clock.RECONCILE"

    /** From the upcoming notice's Dismiss; the data URI names the occurrence. */
    const val ACTION_SKIP_UPCOMING = "me.jhot.swiftcurrent.clock.SKIP_UPCOMING"

    /** From the snoozed notice's Stop; the data URI names the occurrence. */
    const val ACTION_STOP = "me.jhot.swiftcurrent.clock.STOP"

    /** Brings every alarm up to date with the store and the clock. */
    fun reconcile(context: Context) {
        context.sendBroadcast(Intent(ACTION_RECONCILE).setClass(context, CommandReceiver::class.java))
    }

    /** [action] ([ACTION_SKIP_UPCOMING] or [ACTION_STOP]) for the occurrence of [token]. */
    fun intent(context: Context, action: String, token: Token): Intent = Intent(context, CommandReceiver::class.java)
        .setAction(action)
        .setData(AndroidScheduler.uri(token, action.substringAfterLast('.')))

    fun send(context: Context, action: String, token: Token) {
        try {
            context.sendBroadcast(intent(context, action, token))
        } catch (e: RuntimeException) {
            Log.e("ClockCommands", "cannot send $action", e)
        }
    }
}
