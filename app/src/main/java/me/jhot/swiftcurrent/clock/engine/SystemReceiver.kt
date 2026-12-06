package me.jhot.swiftcurrent.clock.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Wake-ups are lost at a reboot and wall times move with the clock or zone: each of these re-arms everything. */
class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        ClockGraph.of(context).run(goAsync()) { it.recomputeAll() }
    }

    companion object {
        val ACTIONS = setOf(
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}
