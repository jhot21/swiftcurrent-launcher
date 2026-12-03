package me.jhot.swiftcurrent.alarms

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

private const val TAG = "EventAlarms"

/** The clock app needs this long to act on a request before it is covered or asked again. */
private const val SETTLE_MS = 1_500L

class AndroidAlarmPlatform(
    context: Context,
    private val visible: () -> Boolean,
    private val zone: () -> ZoneId,
) : AlarmPlatform {
    private val app = context.applicationContext

    override fun canLaunch() = visible() || isHome()

    override fun screenOn() = app.getSystemService(PowerManager::class.java).isInteractive

    override fun isHome() = app.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)

    override fun set(at: Instant, label: String) = start(ClockIntents.set(at, label, zone()))

    override fun dismiss(label: String) = start(ClockIntents.dismiss(label))

    override suspend fun settle() = delay(SETTLE_MS)

    override fun returnHome() {
        start(ClockIntents.returnHome(app))
    }

    override fun schedule(at: Instant?) {
        val alarms = app.getSystemService(AlarmManager::class.java)
        // One request code and one intent, so each call replaces the last.
        val wake = PendingIntent.getBroadcast(
            app,
            0,
            Intent(app, AlarmWakeReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (at == null) {
            alarms.cancel(wake)
            return
        }
        try {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), wake)
        } catch (e: SecurityException) {
            Log.e(TAG, "exact alarm refused", e)
        }
    }

    private fun start(intent: Intent): Boolean = try {
        app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "no clock app for ${intent.action}", e)
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "not allowed to start ${intent.action}", e)
        false
    }
}
