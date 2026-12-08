package me.jhot.swiftcurrent.clock.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import me.jhot.swiftcurrent.clock.Event
import me.jhot.swiftcurrent.clock.ring.RingingService

/** A ring, notice or check set by [AndroidScheduler] is due. The intent says which occurrence it was set for. */
class FireReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = AndroidScheduler.alarmId(intent.data) ?: return
        val event = AndroidScheduler.event(intent.data) ?: return
        if (event is Event.Fired) {
            // A ring is the service's alone: it goes foreground and holds the device awake before anything is read,
            // and is not cut off by the broadcast limit. Until it has its own wake lock, this one holds.
            RingingService.holdAwake(context)
            if (RingingService.start(context, event.token)) return
            // Refused, and the backup notification is up. Still write the ring, so its backstop and the recovery
            // paths hold.
        }
        ClockGraph.of(context).run(goAsync()) { it.handle(id, event) }
    }
}
