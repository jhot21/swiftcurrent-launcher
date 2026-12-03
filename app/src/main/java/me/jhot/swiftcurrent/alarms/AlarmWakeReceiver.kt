package me.jhot.swiftcurrent.alarms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import me.jhot.swiftcurrent.SwiftcurrentApp

/** The scheduled wake-up: nothing is carried in the intent, the stored alarms say what is due. */
class AlarmWakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        (context.applicationContext as SwiftcurrentApp).reconcileAlarms { pending.finish() }
    }
}
