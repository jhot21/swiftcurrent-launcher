package me.jhot.swiftcurrent.clock.engine

import android.content.Context
import android.content.Intent

/** How the launcher process asks the alarm process to act; only the alarm process changes alarm state. */
object ClockCommands {
    const val ACTION_RECONCILE = "me.jhot.swiftcurrent.clock.RECONCILE"

    /** Brings every alarm up to date with the store and the clock. */
    fun reconcile(context: Context) {
        context.sendBroadcast(Intent(ACTION_RECONCILE).setClass(context, CommandReceiver::class.java))
    }
}
