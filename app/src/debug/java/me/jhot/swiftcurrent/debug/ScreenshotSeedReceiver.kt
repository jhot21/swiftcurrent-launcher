package me.jhot.swiftcurrent.debug

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.jhot.swiftcurrent.SwiftcurrentApp
import java.time.Instant

/**
 * Debug builds only, driven by `task screenshots`. The debug APK is published and installed on real phones, so
 * this is closed twice over: the manifest lets only the adb shell send to it, and it does nothing off an emulator.
 * The broadcast's result is -1 when the seeding worked.
 */
class ScreenshotSeedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!allowed(Build.HARDWARE)) return
        val dependencies = (context.applicationContext as SwiftcurrentApp).dependencies
        val alarms = dependencies.eventAlarms ?: return
        val seeder = ScreenshotSeeder(dependencies.store, dependencies.calendar, alarms) {
            Instant.ofEpochMilli(dependencies.clock.nowMs())
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            var worked = false
            try {
                worked = when (intent.action) {
                    SEED_LAYOUT -> seeder.layout(String(Base64.decode(intent.getStringExtra("layout"), Base64.DEFAULT)))
                    SEED_ALARM -> seeder.alarm(intent.getStringExtra("title").orEmpty())
                    else -> false
                }
            } catch (e: Exception) {
                Log.e("ScreenshotSeed", "seeding failed", e)
            } finally {
                if (worked) pending.resultCode = Activity.RESULT_OK
                pending.finish()
            }
        }
    }

    companion object {
        const val SEED_LAYOUT = "me.jhot.swiftcurrent.debug.SEED_LAYOUT"
        const val SEED_ALARM = "me.jhot.swiftcurrent.debug.SEED_ALARM"

        fun allowed(hardware: String): Boolean = hardware == "ranchu"
    }
}
