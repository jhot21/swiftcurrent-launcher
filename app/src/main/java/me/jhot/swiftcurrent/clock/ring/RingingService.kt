package me.jhot.swiftcurrent.clock.ring

import android.app.Notification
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
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Event
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.engine.AlarmEngine
import me.jhot.swiftcurrent.clock.engine.AndroidScheduler
import me.jhot.swiftcurrent.clock.engine.ClockGraph
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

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

    // Guarded by lock, which is only ever held for bookkeeping: never while waiting for the engine (which delivers
    // effects into this service from inside its own lock), for a sound probe, or for a notification.
    private val lock = Any()
    private var playing: Playing? = null
    private var timeout: Job? = null
    private var jobs = 0
    private var stopping = false

    /** What the notification shows, read without the lock so a start command reaches startForeground at once. */
    @Volatile private var shown: Playing? = null

    /** Rings whose klaxon could play nothing: their backup notification is the sound, so it stays. */
    private val soundless = ConcurrentHashMap.newKeySet<Pair<Long, Instant>>()
    private val lastStartId = AtomicInteger()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // Before anything is read; then the receiver's lock, held from the alarm until now, can go.
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "swiftcurrent:ringing")
            .apply {
                setReferenceCounted(false)
                acquire(WAKE_LIMIT.toMillis())
            }
        releaseAwake()
        graph = ClockGraph.of(this)
        graph.ringer.host = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId.set(startId)
        val token = AndroidScheduler.token(intent?.data)
        val action = intent?.action.takeIf { token != null }
        goForeground(token.takeIf { action == ACTION_RING })
        releaseAwake()
        when (action) {
            ACTION_RING -> fire(token!!)
            // A snooze the engine cannot write keeps ringing: a quiet ring with only this process to wake it again
            // could be lost with the process, a ring that keeps sounding cannot.
            ACTION_SNOOZE -> work {
                // A snooze written moves the ring on: an ending recorded meanwhile (a deadline or a takeover that
                // raced it) must not keep the snooze from ringing.
                if (engine { handle(token!!.alarmId, Event.Snooze(token)) }) forgetIfPast(token!!)
            }
            ACTION_STOP -> work { stop(token!!) }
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
            shown = null
        }
        if (graph.ringer.host === this) graph.ringer.host = null
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    override fun startRinging(token: Token, info: RingInfo) {
        begin(token, info, byEngine = true)
    }

    override fun stopRinging(alarmId: Long) {
        synchronized(lock) {
            val now = playing ?: return
            if (now.token.alarmId != alarmId) return
            playing = null
            shown = null
            timeout?.cancel()
            timeout = null
            quiet()
            if (soundless.remove(now.token.ring)) graph.notifications.clearBackup(alarmId)
        }
        maybeStop()
    }

    private fun fire(token: Token) {
        graph.ringer.ended[token.ring]?.let { ending ->
            work { settle(token, ending) }
            return
        }
        if (synchronized(lock) { playing?.token?.ring == token.ring }) return
        work {
            val fallback = graph.scope.launch {
                delay(FALLBACK_AFTER.toMillis())
                Log.w(TAG, "engine slow to fire $token: ringing with the default sound")
                begin(token, null, byEngine = false)
            }
            val fired = engine { handle(token.alarmId, Event.Fired(token)) }
            fallback.cancel()
            if (!fired) {
                // The store could not say what to ring: ring this anyway, unless a confirmed ring is sounding.
                if (!begin(token, null, byEngine = false)) {
                    graph.notifications.missed(token.alarmId, null, token.scheduledFor)
                }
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

    /** Stop silences at once, whatever the store can do; the store is then brought along, now or at the next ask. */
    private suspend fun stop(token: Token) {
        val sounding = synchronized(lock) { playing?.takeIf { it.token.ring == token.ring } }
        if (sounding != null) {
            graph.ringer.ended[token.ring] = Ending.STOP
            stopRinging(token.alarmId)
        }
        settle(sounding?.token ?: token, Ending.STOP)
    }

    /**
     * Ends the ring in the store. True when the engine answered; the ring's record of being ended goes once the store
     * has moved past it.
     */
    private suspend fun settle(token: Token, ending: Ending): Boolean {
        val event = when (ending) {
            Ending.STOP -> Event.Stop(token)
            Ending.TIMED_OUT -> Event.TimedOut(token)
        }
        if (!engine { handle(token.alarmId, event) }) return false
        forgetIfPast(token)
        return true
    }

    /**
     * Drops the ended record once the store has moved past the ring: gone, another occurrence, or snoozed. It stays
     * while the store still has the ring ringing, or waiting at that same time, which is a ring whose fire was never
     * written and would otherwise ring again when a recompute finds it due.
     */
    private suspend fun forgetIfPast(token: Token) {
        val now = graph.ringer.info(token.alarmId).occurrence
        val pending = now != null && now.token.ring == token.ring && now.phase != Phase.SNOOZED
        if (!pending) graph.ringer.ended.remove(token.ring)
    }

    /**
     * Rings [token], carries on with it if it already rings, or takes over from another ring. False only when this is
     * a ring the engine has not confirmed and a confirmed one is sounding: that one is never replaced by a guess.
     */
    private fun begin(token: Token, info: RingInfo?, byEngine: Boolean): Boolean {
        graph.ringer.ended[token.ring]?.let { ending ->
            graph.scope.launch { settle(token, ending) }
            return true
        }
        val settings = info?.settings ?: Settings()
        val occurrence = info?.occurrence?.takeIf { it.token.ring == token.ring }
        val label = info?.alarm?.label
        val alarm = info?.alarm
        // Chosen before taking the lock: the probe reads storage.
        val continuing = synchronized(lock) { playing?.token?.ring == token.ring }
        val sounds = if (continuing) emptyList() else sounds(alarm)
        var present: Playing? = null
        // A new ring alerts (pops up, or brings the screen) unless the ringing screen is up to show it.
        var alert = false
        var replacedBackup = false
        val replaced: Playing?
        synchronized(lock) {
            if (stopping) {
                // On its way out: a new instance takes the ring.
                start(this, token)
                return true
            }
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
                    shown = next
                    present = next
                    if (next.deadline != current.deadline) restartTimer(next)
                }
                replaced = null
            } else {
                if (current != null && current.byEngine && !byEngine) {
                    Log.w(TAG, "unconfirmed $token does not take over the confirmed ${current.token}")
                    return false
                }
                replaced = current
                if (current != null) {
                    graph.ringer.ended[current.token.ring] = Ending.TIMED_OUT
                    replacedBackup = soundless.remove(current.token.ring)
                }
                val next = Playing(token, label, occurrence?.deadline ?: graph.now().plus(settings.silenceAfter), byEngine)
                playing = next
                shown = next
                present = next
                alert = !graph.ringer.screenShown
                wakeLock.acquire(WAKE_LIMIT.toMillis())
                // A rare race made this a new ring after all: choose its sounds now.
                val chosen = if (continuing) sounds(alarm) else sounds
                try {
                    graph.klaxon.start(chosen, alarm?.vibrate ?: true, settings.crescendo) {
                        // From the klaxon's thread, maybe after this ring ended: only a ring still sounding.
                        synchronized(lock) {
                            if (playing?.token?.ring == token.ring) {
                                Log.e(TAG, "no sound plays for $token")
                                soundless(token)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "klaxon failed for $token", e)
                    soundless(token)
                }
                restartTimer(next)
            }
        }
        // A soundless ring was sounding through its backup notification, which must end with it.
        if (replacedBackup) replaced?.let { graph.notifications.clearBackup(it.token.alarmId) }
        present?.let { present(it, alert) }
        replaced?.let { retire(it) }
        return true
    }

    /** The notification that rings through the system, and vibrates, stands in for the klaxon. Lock held. */
    private fun soundless(token: Token) {
        soundless += token.ring
        graph.notifications.backup(token)
    }

    private fun sounds(alarm: Alarm?) = if (alarm != null) {
        graph.sounds.candidates(alarm, graph.defaultSound(), graph.unlocked())
    } else {
        graph.sounds.fallback(graph.defaultSound())
    }

    /** The ring taken over ends as missed; written by the engine, or reported here if that cannot be done. */
    private fun retire(old: Playing) = work {
        val ended = settle(old.token, Ending.TIMED_OUT)
        if (!ended || !old.byEngine) graph.notifications.missed(old.token.alarmId, old.label, old.token.scheduledFor)
    }

    /** At the deadline the sound stops, whatever the store says; then the engine is told. */
    private fun timedOut(token: Token) = work {
        val ended = synchronized(lock) { playing?.takeIf { it.token.ring == token.ring } } ?: return@work
        graph.ringer.ended[token.ring] = Ending.TIMED_OUT
        stopRinging(token.alarmId)
        val written = settle(ended.token, Ending.TIMED_OUT)
        if (!written || !ended.byEngine) graph.notifications.missed(ended.token.alarmId, ended.label, ended.token.scheduledFor)
    }

    /** Called with the lock held. */
    private fun restartTimer(now: Playing) {
        timeout?.cancel()
        timeout = graph.scope.launch {
            delay(Duration.between(graph.now(), now.deadline).toMillis().coerceAtLeast(0))
            timedOut(now.token)
        }
    }

    /** Notification and screen for what rings now. Outside the lock. */
    private fun present(now: Playing, alert: Boolean) {
        if (shown !== now) return
        try {
            startForeground(RingNotifications.RINGING_ID, notification { graph.notifications.ringing(now.token, now.label, alert) }, TYPE)
            getSystemService(NotificationManager::class.java).cancel(RingNotifications.PREPARING_ID)
            // Started from the backup notification's screen: its own insistent sound must not play over this one.
            if (now.token.ring !in soundless) graph.notifications.clearBackup(now.token.alarmId)
        } catch (e: Exception) {
            // The sound plays on regardless; the backup notification can still bring up the screen.
            Log.e(TAG, "cannot show the ring of ${now.token} in the foreground", e)
            graph.notifications.backup(now.token)
        }
        graph.ringer.show(Ringing(now.token, now.label))
        if (alert) openScreenIfNeeded(this, now.token, start = false, screenShown = graph.ringer.screenShown)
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
        val now = shown
        try {
            if (now != null) {
                startForeground(RingNotifications.RINGING_ID, notification { graph.notifications.ringing(now.token, now.label) }, TYPE)
            } else {
                startForeground(RingNotifications.PREPARING_ID, notification { graph.notifications.preparing() }, TYPE)
            }
        } catch (e: Exception) {
            // Refused (started from the background, or the type not allowed): carry on and alert as best we can.
            Log.e(TAG, "foreground refused", e)
            ring?.let { graph.notifications.backup(it) }
        }
    }

    /** The notification [build] makes, or a bare one if that fails: going foreground must not wait on looks. */
    private fun notification(build: () -> Notification): Notification = try {
        build()
    } catch (e: Exception) {
        Log.e(TAG, "cannot build the notification", e)
        graph.notifications.minimal()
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
    private suspend fun engine(call: suspend AlarmEngine.() -> Unit): Boolean = try {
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
            if (stopSelfResult(lastStartId.get())) {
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

        private const val TYPE = ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED

        /** The receiver's hold on the device, from the alarm until the service has its own. */
        private val AWAKE_LIMIT: Duration = Duration.ofSeconds(60)
        private val awakeGuard = Any()
        private var awake: PowerManager.WakeLock? = null

        internal val Token.ring get() = alarmId to scheduledFor

        /** Keeps the device awake from a fire until the service takes over, at most [AWAKE_LIMIT]. */
        fun holdAwake(context: Context) {
            synchronized(awakeGuard) {
                awake?.takeIf { it.isHeld }?.release()
                awake = context.getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "swiftcurrent:fire")
                    .apply {
                        setReferenceCounted(false)
                        acquire(AWAKE_LIMIT.toMillis())
                    }
            }
        }

        private fun releaseAwake() {
            synchronized(awakeGuard) {
                awake?.takeIf { it.isHeld }?.release()
                awake = null
            }
        }

        fun intent(context: Context, action: String, token: Token): Intent =
            Intent(context, RingingService::class.java).setAction(action).setData(AndroidScheduler.uri(token, "service"))

        /**
         * Starts the service for the ring of [token]. False if the system refused, which is logged and answered with
         * a notification that rings by itself and opens the ringing screen, which can start the service.
         */
        fun start(context: Context, token: Token, openScreen: Boolean = true): Boolean = try {
            context.startForegroundService(intent(context, ACTION_RING, token))
            true
        } catch (e: IllegalStateException) {
            refused(context, token, e, openScreen)
        } catch (e: SecurityException) {
            refused(context, token, e, openScreen)
        }

        private fun refused(context: Context, token: Token, e: Exception, openScreen: Boolean): Boolean {
            Log.e(TAG, "ringing service refused for $token", e)
            RingNotifications(context).backup(token)
            // No notification to carry the backup: its screen, which starts the service from the foreground, opens.
            if (openScreen) openScreenIfNeeded(context, token, start = true, screenShown = false)
            return false
        }

        /**
         * Opens the ringing screen directly when the system will not from the ring's notification (see
         * [RingScreen.startsItself]). Allowed from the background because Swiftcurrent is the home app; refused
         * otherwise, which is logged and leaves the sound and the health banner.
         */
        private fun openScreenIfNeeded(context: Context, token: Token, start: Boolean, screenShown: Boolean) {
            if (!RingScreen.startsItself(RingScreen.read(context, screenShown))) return
            try {
                context.startActivity(RingingActivity.intent(context, token, start))
            } catch (e: RuntimeException) {
                Log.e(TAG, "cannot open the ringing screen for $token", e)
            }
        }
    }
}
