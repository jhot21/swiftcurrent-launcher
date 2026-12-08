package me.jhot.swiftcurrent.clock.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.net.Uri
import android.os.UserManager
import android.util.Log
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.agenda.CalendarRepository
import me.jhot.swiftcurrent.agenda.ContentResolverCalendarRepository
import me.jhot.swiftcurrent.clock.ring.AndroidKlaxon
import me.jhot.swiftcurrent.clock.ring.Klaxon
import me.jhot.swiftcurrent.clock.ring.RingNotifications
import me.jhot.swiftcurrent.clock.ring.Ringer
import me.jhot.swiftcurrent.clock.ring.SoundSource
import me.jhot.swiftcurrent.clock.store.AlarmStore
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

private const val TAG = "ClockGraph"

/**
 * A receiver's goAsync work must end before the system's broadcast timeout (10 s for a foreground broadcast) or the
 * process is reported as not responding. Work cut off is redone at the next recompute.
 */
val BROADCAST_WORK_LIMIT: Duration = Duration.ofSeconds(8)

/** Runs [block], giving up at [BROADCAST_WORK_LIMIT]. */
suspend fun withinBroadcastLimit(block: suspend () -> Unit) {
    if (withTimeoutOrNull(BROADCAST_WORK_LIMIT.toMillis()) { block() } == null) {
        Log.e(TAG, "alarm work cut off after $BROADCAST_WORK_LIMIT")
    }
}

fun isAlarmProcess(processName: String): Boolean = processName.endsWith(":alarm")

/**
 * Everything the alarm process needs, and nothing of the launcher's. Built from device-protected storage only, so it
 * works before the first unlock.
 */
class ClockGraph(
    context: Context,
    val store: AlarmStore,
    val scheduler: Scheduler,
    val now: () -> Instant = Instant::now,
    val zone: () -> ZoneId = ZoneId::systemDefault,
    val klaxon: Klaxon = AndroidKlaxon(context, SoundSource.bundled(context)),
    val sounds: SoundSource = SoundSource.of(context),
    val unlocked: () -> Boolean = { context.getSystemService(UserManager::class.java).isUserUnlocked },
    val defaultSound: () -> Uri? = { SoundSource.systemDefault(context, unlocked()) },
    /** The provider read needs no credential-protected storage; the engine reads it only once unlocked. */
    val calendar: CalendarRepository = ContentResolverCalendarRepository(context, zone),
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Work that outlives the receiver or service call that started it. */
    val scope = CoroutineScope(SupervisorJob() + dispatcher)
    val notifications = RingNotifications(context, zone)
    val ringer = Ringer(context.applicationContext, store, notifications)
    val engine = AlarmEngine(store, scheduler, ringer::deliver, now, zone, calendar, unlocked, context.getString(R.string.alarm_untitled))

    /** Runs [block] for a receiver that called goAsync, finishing it however the block ends. */
    fun run(pending: BroadcastReceiver.PendingResult, block: suspend (AlarmEngine) -> Unit) {
        scope.launch {
            try {
                withinBroadcastLimit { block(engine) }
            } catch (e: Exception) {
                Log.e(TAG, "alarm work failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        @Volatile
        private var instance: ClockGraph? = null

        fun of(context: Context): ClockGraph = instance ?: synchronized(this) {
            instance ?: context.applicationContext.let { app ->
                ClockGraph(app, RoomAlarmStore(ClockDatabase.open(app)), AndroidScheduler(app))
            }.also { instance = it }
        }

        /** Replaces the process's graph; null builds the real one again at next use. */
        @VisibleForTesting
        fun install(graph: ClockGraph?) {
            synchronized(this) { instance = graph }
        }
    }
}
