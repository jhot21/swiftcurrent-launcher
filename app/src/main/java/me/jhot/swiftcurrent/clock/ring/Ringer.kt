package me.jhot.swiftcurrent.clock.ring

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Effect
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.store.AlarmStore
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "Ringer"

/** How a ring the service ended itself is to be ended in the store too. */
enum class Ending { STOP, TIMED_OUT }

/** What rings now, for the ringing screen. */
data class Ringing(val token: Token, val label: String?)

/** What the engine knew of a ring when it asked for it; any part may be missing if the store could not be read. */
data class RingInfo(val alarm: Alarm?, val occurrence: Occurrence?, val settings: Settings)

/**
 * Where the engine's effects go in the alarm process. A ring goes to the running [RingingService], or starts it with
 * the token; notices become notifications.
 */
class Ringer(
    private val context: Context,
    private val store: AlarmStore,
    private val notifications: RingNotifications,
    private val startService: (Context, Token) -> Boolean = RingingService::start,
) {
    /** What a running ringing service does with a ring. */
    interface Host {
        fun startRinging(token: Token, info: RingInfo)
        fun stopRinging(alarmId: Long)
    }

    @Volatile
    internal var host: Host? = null

    /**
     * Rings the service ended (stopped, taken over or timed out) that the store may not yet show as ended, keyed by
     * (alarm, scheduledFor). Asked for again, by a recompute or a later fire, such a ring is not rung but ended again
     * in the store. Held for the process, so a new service instance knows them too; an entry goes once the store
     * has moved past that ring.
     */
    val ended = ConcurrentHashMap<Pair<Long, Instant>, Ending>()

    /** True while the ringing screen is started (visible), set by it; read by the service to choose how a ring shows. */
    @Volatile
    var screenShown = false

    private val ringing = MutableStateFlow<Ringing?>(null)
    val current: StateFlow<Ringing?> = ringing.asStateFlow()

    internal fun show(now: Ringing?) {
        ringing.value = now
    }

    suspend fun deliver(effect: Effect) {
        when (effect) {
            is Effect.StartRinging -> {
                val running = host
                if (running == null) startService(context, effect.token) else running.startRinging(effect.token, info(effect.token.alarmId))
            }
            is Effect.StopRinging -> host?.stopRinging(effect.alarmId)
            is Effect.Missed -> notifications.missed(effect.alarmId, effect.label, effect.at)
            is Effect.Upcoming -> notifications.upcoming(effect.token, info(effect.token.alarmId).alarm?.label)
            is Effect.Snoozed -> notifications.snoozed(effect.token, effect.until, info(effect.token.alarmId).alarm?.label)
            is Effect.ClearNotices -> notifications.clear(effect.alarmId)
            is Effect.Cancelled -> notifications.cancelled(effect.alarmId, effect.label, effect.at)
        }
    }

    /** Never throws: a ring goes ahead with defaults when the store cannot say more. */
    suspend fun info(alarmId: Long): RingInfo {
        val pair = try {
            store.readAll().firstOrNull { it.first.id == alarmId }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "cannot read alarm $alarmId", e)
            null
        }
        val settings = try {
            store.settings.first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "cannot read settings", e)
            Settings()
        }
        return RingInfo(pair?.first, pair?.second, settings)
    }
}
