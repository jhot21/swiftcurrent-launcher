package me.jhot.swiftcurrent.clock.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** A ring, notice or check set by [AndroidScheduler] is due. The intent says which occurrence it was set for. */
class FireReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = AndroidScheduler.alarmId(intent.data) ?: return
        val event = AndroidScheduler.event(intent.data) ?: return
        ClockGraph.of(context).run(goAsync()) { it.handle(id, event) }
    }
}
