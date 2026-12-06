package me.jhot.swiftcurrent.clock.ring

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.jhot.swiftcurrent.clock.Event
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.engine.AndroidScheduler
import me.jhot.swiftcurrent.clock.engine.ClockGraph
import java.time.Duration
import java.time.Instant

private const val TAG = "RingingService"

/**
 * Rings one alarm at a time, in the foreground, holding the device awake.
 *
 * The firing receiver starts it with the occurrence's token. It goes foreground and takes its wake lock before any
 * read, then asks the engine to fire, which writes RINGING and the silence deadline and answers with StartRinging;
 * only then does the sound start, with the alarm's own sound. If that write fails, or is slow, a fallback sound starts
 * anyway: never silence.
 *
 * - The same ring asked for again (a repeated intent, the backstop, a recompute, an edit that keeps its time) carries
 *   on; a different alarm takes over, and the one it replaces is ended as missed.
 * - The silence timer is this service's; at the deadline the sound stops and the engine is told the ring timed out.
 * - Sticky: restarted with no intent after its process died, it recomputes, which resumes a ring before its deadline
 *   and reports one past it.
 */
class RingingService : Service(), Ringer.Host {
    private lateinit var graph: ClockGraph
    private lateinit var wakeLock: PowerManager.WakeLock

    private data class Playing(val token: Token, val label: String?, val deadline: Instant, val byEngine: Boolean)

    // Everything below is guarded by lock. The lock is never held while waiting for the engine, which may be
    // delivering an effect to this service from inside its own lock.
    private val lock = Any()
    private var playing: Playing? = null

    /** Rings taken over, whose end is being written: asked for again meanwhile, they must not take back over. */
    private val superseded = mutableSetOf<Pair<Long, Instant>>()
    private var timeout: Job? = null
    private var jobs = 0
    private var lastStartId = 0
    private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // Before anything is read.
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "swiftcurrent:ringing")
            .apply {
                setReferenceCounted(false)
                acquire(WAKE_LIMIT.toMillis())
            }
        graph = ClockGraph.of(this)
        graph.ringer.host = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        synchronized(lock) { lastStartId = startId }
        val token = AndroidScheduler.token(intent?.data)
        val action = intent?.action.takeIf { token != null }
        goForeground(token.takeIf { action == ACTION_RING })
        when (action) {
            ACTION_RING -> fire(token!!)
            ACTION_SNOOZE -> work { engine { handle(token!!.alarmId, Event.Snooze(token)) } }
            ACTION_STOP -> work { engine { handle(token!!.alarmId, Event.Stop(token)) } }
            // Restarted after the process died: resume what still rings, report what is past its deadline.
            else -> work { engine { recomputeAll() } }
        }
        maybeStop()
        return START_STICKY
    }

    override fun onDestroy() {
        synchronized(lock) {
            stopping = true
            timeout?.cancel()
            if (playing != null) {
                Log.w(TAG, "destroyed while ringing ${playing?.token}")
                quiet()
            }
            playing = null
        }
        if (graph.ringer.host === this) graph.ringer.host = null
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    override fun startRinging(token: Token, info: RingInfo) = begin(token, info, byEngine = true)

    override fun stopRinging(alarmId: Long) {
        synchronized(lock) {
            val now = playing ?: return
            if (now.token.alarmId != alarmId) return
            playing = null
            timeout?.cancel()
            timeout = null
            quiet()
        }
        maybeStop()
    }

    private fun fire(token: Token) {
        synchronized(lock) {
            if (playing?.token?.ring == token.ring || token.ring in superseded) return
        }
        work {
            val fallback = graph.scope.launch {
                delay(FALLBACK_AFTER.toMillis())
                Log.w(TAG, "engine slow to fire $token: ringing with the default sound")
                begin(token, null, byEngine = false)
            }
            val fired = engine { handle(token.alarmId, Event.Fired(token)) }
            fallback.cancel()
            if (!fired) {
                // The store could not say what to ring: ring this anyway.
                begin(token, null, byEngine = false)
                return@work
            }
            // Ask the store, not the effects: a ring the engine wrote must play even if its effect went astray.
            val info = graph.ringer.info(token.alarmId)
            val occurrence = info.occurrence
            if (occurrence?.phase == Phase.RINGING && occurrence.token.ring == token.ring) {
                begin(occurrence.token, info, byEngine = true)
            } else {
                // Stale or too late: the engine rang nothing, so a fallback sound for it ends.
                val unconfirmed = synchronized(lock) { playing?.takeIf { it.token.ring == token.ring && !it.byEngine } }
                if (unconfirmed != null) stopRinging(token.alarmId)
            }
        }
    }

    private fun begin(token: Token, info: RingInfo?, byEngine: Boolean) {
        val settings = info?.settings ?: Settings()
        val occurrence = info?.occurrence?.takeIf { it.token.ring == token.ring }
        val label = info?.alarm?.label
        val replaced: Playing?
        synchronized(lock) {
            if (stopping) {
                // On its way out: a new instance takes the ring.
                start(this, token)
                return
            }
            if (token.ring in superseded) return
            val current = playing
            if (current != null && current.token.ring == token.ring) {
                val next = current.copy(
                    token = token,
                    label = label ?: current.label,
                    deadline = occurrence?.deadline ?: current.deadline,
                    byEngine = current.byEngine || byEngine,
                )
                if (next != current) {
                    playing = next
                    show(next, restartTimer = next.deadline != current.deadline)
                }
                return
            }
            replaced = current
            if (current != null) superseded += current.token.ring
            val next = Playing(token, label, occurrence?.deadline ?: graph.now().plus(settings.silenceAfter), byEngine)
            playing = next
            wakeLock.acquire(WAKE_LIMIT.toMillis())
            val alarm = info?.alarm
            val sounds = if (alarm != null) {
                graph.sounds.candidates(alarm, graph.defaultSound(), graph.unlocked())
            } else {
                graph.sounds.fallback(graph.defaultSound())
            }
            try {
                graph.klaxon.start(sounds, alarm?.vibrate ?: true, settings.crescendo)
            } catch (e: RuntimeException) {
                Log.e(TAG, "klaxon failed for $token", e)
            }
            show(next, restartTimer = true)
        }
        if (replaced != null) retire(replaced)
    }

    /** The ring taken over ends as missed; written by the engine, or reported here if that cannot be done. */
    private fun retire(old: Playing) = work {
        val ended = engine { handle(old.token.alarmId, Event.TimedOut(old.token)) }
        if (!ended || !old.byEngine) graph.notifications.missed(old.token.alarmId, old.label, old.token.scheduledFor)
    }

    /** At the deadline the sound stops, whatever the store says; then the engine is told. */
    private fun timedOut(token: Token) = work {
        val ended = synchronized(lock) { playing?.takeIf { it.token.ring == token.ring } } ?: return@work
        stopRinging(token.alarmId)
        val written = engine { handle(ended.token.alarmId, Event.TimedOut(ended.token)) }
        if (!written || !ended.byEngine) graph.notifications.missed(ended.token.alarmId, ended.label, ended.token.scheduledFor)
    }

    /** Notification, screen and timer for what rings now. Called with the lock held. */
    private fun show(now: Playing, restartTimer: Boolean) {
        try {
            startForeground(
                RingNotifications.RINGING_ID,
                graph.notifications.ringing(now.token, now.label),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
            )
            getSystemService(NotificationManager::class.java).cancel(RingNotifications.PREPARING_ID)
            // Started from the backup notification's screen: its own insistent sound must not play over this one.
            graph.notifications.clearBackup(now.token.alarmId)
        } catch (e: Exception) {
            // The sound plays on regardless; the backup notification can still bring up the screen.
            Log.e(TAG, "cannot show the ring of ${now.token} in the foreground", e)
            graph.notifications.backup(now.token)
        }
        graph.ringer.show(Ringing(now.token, now.label))
        if (restartTimer) {
            timeout?.cancel()
            timeout = graph.scope.launch {
                delay(Duration.between(graph.now(), now.deadline).toMillis().coerceAtLeast(0))
                timedOut(now.token)
            }
        }
    }

    /** Called with the lock held. */
    private fun quiet() {
        try {
            graph.klaxon.stop()
        } catch (e: RuntimeException) {
            Log.e(TAG, "klaxon would not stop", e)
        }
        graph.ringer.show(null)
    }

    private fun goForeground(ring: Token?) {
        val now = synchronized(lock) { playing }
        try {
            if (now != null) {
                startForeground(
                    RingNotifications.RINGING_ID,
                    graph.notifications.ringing(now.token, now.label),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
                )
            } else {
                startForeground(
                    RingNotifications.PREPARING_ID,
                    graph.notifications.preparing(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
                )
            }
        } catch (e: Exception) {
            // Refused (started from the background, or the type not allowed): carry on and alert as best we can.
            Log.e(TAG, "foreground refused", e)
            ring?.let { graph.notifications.backup(it) }
        }
    }

    /** Runs [block] on the alarm scope; the service stays until all such work is done and nothing rings. */
    private fun work(block: suspend () -> Unit) {
        synchronized(lock) { jobs++ }
        graph.scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "ringing work failed", e)
            } finally {
                synchronized(lock) { jobs-- }
                maybeStop()
            }
        }
    }

    /** True when the engine finished the call; false when it threw or took too long. */
    private suspend fun engine(call: suspend me.jhot.swiftcurrent.clock.engine.AlarmEngine.() -> Unit): Boolean = try {
        withTimeoutOrNull(ENGINE_LIMIT.toMillis()) { graph.engine.call() } != null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "engine call failed", e)
        false
    }

    private fun maybeStop() {
        synchronized(lock) {
            if (playing != null || jobs > 0 || stopping) return
            // False when a newer start is on its way; that one stops the service when its work is done.
            if (stopSelfResult(lastStartId)) {
                stopping = true
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
        }
    }

    companion object {
        const val ACTION_RING = "me.jhot.swiftcurrent.clock.action.RING"
        const val ACTION_SNOOZE = "me.jhot.swiftcurrent.clock.action.SNOOZE"
        const val ACTION_STOP = "me.jhot.swiftcurrent.clock.action.STOP"

        /** How long the engine may take to answer a fire before a ring starts without it. */
        val FALLBACK_AFTER: Duration = Duration.ofSeconds(3)

        /** An engine call taking longer is given up; a fire then keeps ringing with what it has. */
        private val ENGINE_LIMIT: Duration = Duration.ofSeconds(30)

        /** Renewed at each ring; far longer than any ring lasts. */
        private val WAKE_LIMIT: Duration = Duration.ofHours(1)

        private val Token.ring get() = alarmId to scheduledFor

        fun intent(context: Context, action: String, token: Token): Intent =
            Intent(context, RingingService::class.java).setAction(action).setData(AndroidScheduler.uri(token, "service"))

        /**
         * Starts the service for the ring of [token]. False if the system refused, which is logged and answered with
         * a notification that rings by itself and opens the ringing screen, which can start the service.
         */
        fun start(context: Context, token: Token): Boolean = try {
            context.startForegroundService(intent(context, ACTION_RING, token))
            true
        } catch (e: IllegalStateException) {
            refused(context, token, e)
        } catch (e: SecurityException) {
            refused(context, token, e)
        }

        private fun refused(context: Context, token: Token, e: Exception): Boolean {
            Log.e(TAG, "ringing service refused for $token", e)
            RingNotifications(context).backup(token)
            return false
        }
    }
}
