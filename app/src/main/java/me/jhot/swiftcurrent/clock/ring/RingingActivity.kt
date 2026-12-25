package me.jhot.swiftcurrent.clock.ring

import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.media.AudioManager
import android.os.Bundle
import android.text.format.DateFormat
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.StoredLook
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.engine.AndroidScheduler
import me.jhot.swiftcurrent.clock.engine.ClockGraph
import me.jhot.swiftcurrent.clock.ui.RingStage
import me.jhot.swiftcurrent.clock.ui.RingingScreen
import me.jhot.swiftcurrent.ui.design.Tokens
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val TAG = "RingingActivity"

/**
 * The ringing screen, over the lock screen. The system opens it from the ring's full-screen intent; the service opens
 * it itself when notifications cannot ([RingScreen.startsItself]). It never starts a ring itself, except from the
 * backup notification, where the service was refused in the background and this screen, being in the foreground,
 * may start it.
 *
 * It shows what [Ringer.current] rings, so a newer alarm taking over replaces it here, and it leaves once nothing
 * rings (stopped from the notification, snoozed, timed out). Recreated after its process died, it waits a little for
 * the restarted service to resume the ring.
 */
class RingingActivity : ComponentActivity() {
    private val graph by lazy { ClockGraph.of(this) }
    private var shown by mutableStateOf<Ringing?>(null)
    private var stage by mutableStateOf(RingStage.RINGING)

    /** A button or key was used on [shown]; buttons wait until the ring answers, or a few seconds. */
    private var pending by mutableStateOf<Token?>(null)
    private var settings = Settings()
    private var waitingForStart = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The screen fades in from nothing, so until then the window has to be its color already.
        if (StoredLook.use(this) != null) window.setBackgroundDrawable(ColorDrawable(Tokens.surface.toArgb()))
        // The screen stays on while the alarm rings; it is Clock's immersive screen, and the volume keys set the alarm
        // volume.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_ALARM
        WindowCompat.setDecorFitsSystemWindows(window, false)
        immersive()
        val ringer = graph.ringer
        shown = ringer.current.value
        // Restored after the process died: the sticky service brings the ring back within seconds.
        if (savedInstanceState != null && shown == null) waitForRing()
        setContent {
            val ringing = shown ?: return@setContent
            val now by produceState(Instant.now()) {
                while (true) {
                    value = Instant.now()
                    delay(MINUTE_MS - value.toEpochMilli() % MINUTE_MS)
                }
            }
            LaunchedEffect(pending) {
                if (pending == null) return@LaunchedEffect
                delay(PENDING_MS)
                // Still ringing (a snooze the engine could not write keeps ringing): the buttons work again.
                pending = null
            }
            val label = ringing.label?.takeIf { it.isNotBlank() } ?: getString(R.string.alarm_default_label)
            RingingScreen(
                time = clock(now),
                spokenTime = DateFormat.getTimeFormat(this).format(java.util.Date.from(now)),
                label = label,
                stage = stage,
                buttonsEnabled = pending == null && stage == RingStage.RINGING,
                onSnooze = { act(RingingService.ACTION_SNOOZE) },
                onStop = { act(RingingService.ACTION_STOP) },
                onLeft = ::left,
            )
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { graph.store.settings.collect { settings = it } }
                ringer.current.collect { now ->
                    when {
                        now != null -> {
                            waitingForStart = false
                            if (now.token != shown?.token) {
                                // A newer alarm took over: show it, with its buttons.
                                pending = null
                                stage = RingStage.RINGING
                            }
                            shown = now
                            setTitle(now.label?.takeIf { it.isNotBlank() } ?: getString(R.string.alarm_default_label))
                        }
                        shown == null -> if (!waitingForStart) finish()
                        // Ended elsewhere, or snoozed here: fade out. A Stop from here is already saying "Alarm off".
                        stage == RingStage.RINGING -> stage = RingStage.LEAVING
                    }
                }
            }
        }
    }

    // Over the lock screen the bars come back when the window first gains focus; hide them again then.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    private fun immersive() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    // Started, so in the foreground, where starting the service is allowed.
    override fun onStart() {
        super.onStart()
        graph.ringer.screenShown = true
        startIfAsked(intent)
    }

    override fun onStop() {
        graph.ringer.screenShown = false
        super.onStop()
    }

    @VisibleForTesting
    internal fun volumeButtonsForTest() = settings.volumeButtons

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = when (volumeKeyAnswer(settings.volumeButtons, keyCode)) {
        KeyAnswer.SYSTEM -> super.onKeyDown(keyCode, event)
        KeyAnswer.SNOOZE -> true.also { if (event.repeatCount == 0) act(RingingService.ACTION_SNOOZE) }
        KeyAnswer.STOP -> true.also { if (event.repeatCount == 0) act(RingingService.ACTION_STOP) }
        KeyAnswer.IGNORE -> true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        volumeKeyAnswer(settings.volumeButtons, keyCode) != KeyAnswer.SYSTEM || super.onKeyUp(keyCode, event)

    /** Faded out: gone, unless the ring is somehow still sounding (a Stop that did not reach it), then shown again. */
    private fun left() {
        val now = graph.ringer.current.value
        if (now != null) {
            shown = now
            pending = null
            stage = RingStage.RINGING
        } else {
            finish()
        }
    }

    private fun act(action: String) {
        val ringing = shown ?: return
        if (pending != null || stage != RingStage.RINGING) return
        pending = ringing.token
        if (action == RingingService.ACTION_STOP) stage = RingStage.ALARM_OFF
        try {
            startForegroundService(RingingService.intent(this, action, ringing.token))
        } catch (e: RuntimeException) {
            Log.e(TAG, "cannot send $action", e)
            pending = null
            stage = RingStage.RINGING
        }
    }

    private fun startIfAsked(intent: Intent) {
        val token = AndroidScheduler.token(intent.data) ?: return
        if (intent.data?.lastPathSegment != START || graph.ringer.current.value != null) return
        if (!startService(this, token)) {
            // Nothing will ring through this screen: do not stay as a blank one.
            Log.e(TAG, "service refused even from the ringing screen")
            finish()
            return
        }
        waitForRing()
    }

    /** Nothing rang after all (stale, or the service failed): do not stay as a blank screen. */
    private fun waitForRing() {
        waitingForStart = true
        lifecycleScope.launch {
            delay(START_LIMIT_MS)
            if (graph.ringer.current.value == null && shown == null) {
                waitingForStart = false
                finish()
            }
        }
    }

    /** Clock's ringing time: hours and minutes only, zero-padded, no AM/PM even in 12-hour mode ("02:01"). */
    private fun clock(now: Instant): String {
        val pattern = if (DateFormat.is24HourFormat(this)) "HH:mm" else "hh:mm"
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).withZone(graph.zone()).format(now)
    }

    companion object {
        private const val SCREEN = "screen"
        private const val START = "start"
        private const val START_LIMIT_MS = 10_000L
        private const val PENDING_MS = 3_000L
        private const val MINUTE_MS = 60_000L

        /**
         * Starts the service from this screen. Never opens the screen again on a refusal, which would loop. Replaced by
         * tests.
         */
        @VisibleForTesting
        internal var startService: (Context, Token) -> Boolean = { context, token -> RingingService.start(context, token, openScreen = false) }

        /** With [start], the screen starts the ringing service if nothing rings yet. */
        fun intent(context: Context, token: Token, start: Boolean): Intent =
            Intent(context, RingingActivity::class.java)
                .setData(AndroidScheduler.uri(token, if (start) START else SCREEN))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}
