package me.jhot.swiftcurrent.clock.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import me.jhot.swiftcurrent.clock.Event
import me.jhot.swiftcurrent.clock.Token
import java.time.Instant

private const val TAG = "AlarmScheduler"

/**
 * [AlarmManager] wake-ups that land in [FireReceiver]. Each intent's identity is its data URI, which also carries
 * everything the receiver needs, so a stale one can be told from the current one. The URIs set per alarm are kept
 * in device-protected preferences, so a later process can cancel what an earlier one set.
 */
class AndroidScheduler(context: Context) : Scheduler {
    private val app = context.applicationContext
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val prefs = app.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun ring(token: Token, at: Instant): Boolean {
        // A snooze rings the same occurrence later, so it needs an identity of its own.
        val action = if (at == token.scheduledFor) ACTION_RING else ACTION_SNOOZE
        return set(uri(token, action)) { alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at.toEpochMilli(), null), it) }
    }

    override fun notice(token: Token, at: Instant) = exact(uri(token, ACTION_NOTICE), at)

    override fun check(token: Token, kind: CheckKind, at: Instant) = exact(uri(token, checkAction(kind)), at)

    override fun cancel(alarmId: Long) {
        val key = alarmId.toString()
        for (uri in prefs.getStringSet(key, emptySet()).orEmpty()) {
            pendingIntent(app, Uri.parse(uri), create = false)?.let {
                alarms.cancel(it)
                it.cancel()
            }
        }
        prefs.edit().remove(key).commit()
    }

    override fun scheduledAlarms(): Set<Long> = prefs.all.keys.mapNotNull { it.toLongOrNull() }.toSet()

    private fun exact(uri: Uri, at: Instant) =
        set(uri) { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), it) }

    private fun set(uri: Uri, request: (PendingIntent) -> Unit): Boolean {
        if (!alarms.canScheduleExactAlarms()) return false
        // Recorded first, so a process that dies right after setting it still leaves it cancellable.
        val key = uri.authority!!
        prefs.edit().putStringSet(key, prefs.getStringSet(key, emptySet()).orEmpty() + uri.toString()).commit()
        return try {
            request(pendingIntent(app, uri, create = true)!!)
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "exact alarm refused for $uri", e)
            false
        }
    }

    companion object {
        private const val PREFS = "clock_scheduled"
        private const val SCHEME = "swiftcurrent-alarm"
        const val ACTION_RING = "ring"
        const val ACTION_SNOOZE = "snooze"
        const val ACTION_NOTICE = "notice"

        fun checkAction(kind: CheckKind) = "check-${kind.name.lowercase()}"

        /** `swiftcurrent-alarm://<id>/<revision>/<scheduledFor>/<action>` */
        fun uri(token: Token, action: String): Uri = Uri.Builder()
            .scheme(SCHEME)
            .authority(token.alarmId.toString())
            .appendPath(token.revision.toString())
            .appendPath(token.scheduledFor.toString())
            .appendPath(action)
            .build()

        fun alarmId(uri: Uri?): Long? = uri?.takeIf { it.scheme == SCHEME }?.authority?.toLongOrNull()

        /** What a fired intent means, or null if it is not one of ours. */
        fun event(uri: Uri?): Event? {
            if (uri?.scheme != SCHEME) return null
            val segments = uri.pathSegments
            if (segments.size != 3) return null
            val token = try {
                Token(uri.authority!!.toLong(), segments[0].toInt(), Instant.parse(segments[1]))
            } catch (e: RuntimeException) {
                return null
            }
            return when (segments[2]) {
                ACTION_RING, ACTION_SNOOZE -> Event.Fired(token)
                ACTION_NOTICE -> Event.Notice(token)
                // The calendar check comes with event alarms moving over; until then a check brings the alarm up to date.
                in CheckKind.entries.map(::checkAction) -> Event.Recompute
                else -> null
            }
        }

        /** The one intent for [uri]; with [create] false, null unless it exists. */
        fun pendingIntent(context: Context, uri: Uri, create: Boolean): PendingIntent? = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, FireReceiver::class.java).setData(uri),
            PendingIntent.FLAG_IMMUTABLE or if (create) 0 else PendingIntent.FLAG_NO_CREATE,
        )
    }
}
