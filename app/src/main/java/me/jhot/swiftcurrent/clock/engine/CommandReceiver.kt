package me.jhot.swiftcurrent.clock.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Commands from the launcher process. Not exported, so only this app can send them. */
class CommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ClockCommands.ACTION_RECONCILE) return
        ClockGraph.of(context).run(goAsync()) { it.recomputeAll() }
    }
}
