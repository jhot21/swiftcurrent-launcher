package me.jhot.swiftcurrent.clock.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import me.jhot.swiftcurrent.clock.store.AlarmStore
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import java.time.Instant
import java.time.ZoneId

private const val TAG = "ClockGraph"

fun isAlarmProcess(processName: String): Boolean = processName.endsWith(":alarm")

/**
 * Everything the alarm process needs, and nothing of the launcher's. Built from device-protected storage only, so it
 * works before the first unlock.
 */
class ClockGraph private constructor(context: Context) {
    val store: AlarmStore = RoomAlarmStore(ClockDatabase.open(context))
    val scheduler: Scheduler = AndroidScheduler(context)
    val engine = AlarmEngine(
        store,
        scheduler,
        // The ringing service takes these over.
        ringer = { Log.i(TAG, "effect $it") },
        now = Instant::now,
        zone = ZoneId::systemDefault,
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Runs [block] for a receiver that called goAsync, finishing it however the block ends. */
    fun run(pending: BroadcastReceiver.PendingResult, block: suspend (AlarmEngine) -> Unit) {
        scope.launch {
            try {
                block(engine)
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

        fun of(context: Context): ClockGraph =
            instance ?: synchronized(this) { instance ?: ClockGraph(context.applicationContext).also { instance = it } }
    }
}
