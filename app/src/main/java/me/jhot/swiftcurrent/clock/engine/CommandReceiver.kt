package me.jhot.swiftcurrent.clock.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import me.jhot.swiftcurrent.clock.Event

/** Commands from the launcher process and from alarm notifications. Not exported, so only this app can send them. */
class CommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ClockCommands.ACTION_RECONCILE) {
            ClockGraph.of(context).run(goAsync()) { it.recomputeAll() }
            return
        }
        val token = AndroidScheduler.token(intent.data) ?: return
        val event = when (intent.action) {
            ClockCommands.ACTION_SKIP_UPCOMING -> Event.SkipUpcoming(token)
            ClockCommands.ACTION_STOP -> Event.Stop(token)
            else -> return
        }
        ClockGraph.of(context).run(goAsync()) { it.handle(token.alarmId, event) }
    }
}
