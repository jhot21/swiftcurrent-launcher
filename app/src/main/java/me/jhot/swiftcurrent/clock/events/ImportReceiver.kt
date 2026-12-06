package me.jhot.swiftcurrent.clock.events

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import me.jhot.swiftcurrent.SwiftcurrentApp

/**
 * Runs the old alarms' import after an update or a boot, in the launcher process (whose start runs it too). Both
 * actions come after the first unlock here, since this receiver is not direct-boot aware.
 */
class ImportReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        (context.applicationContext as SwiftcurrentApp).importOldAlarms { pending.finish() }
    }
}
