package me.jhot.swiftcurrent.clock.ring

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.engine.AndroidScheduler
import me.jhot.swiftcurrent.clock.engine.ClockGraph

private const val TAG = "RingingActivity"

/**
 * The ringing screen, shown by the system from the ring's full-screen intent, over the lock screen. It never starts
 * a ring itself, except from the backup notification, where the service was refused in the background and this
 * screen, being in the foreground, may start it. Plain for now.
 */
class RingingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The screen stays on while the alarm rings.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val ringer = ClockGraph.of(this).ringer
        setContent {
            val ringing by ringer.current.collectAsState()
            ringing?.let { Screen(it) }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Ended, snoozed or timed out: nothing left to show.
                ringer.current.collect {
                    if (it != null) {
                        waitingForStart = false
                    } else if (!waitingForStart) {
                        finish()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    // Started, so in the foreground, where starting the service is allowed.
    override fun onStart() {
        super.onStart()
        startIfAsked(intent)
    }

    private var waitingForStart = false

    private fun startIfAsked(intent: Intent) {
        val token = AndroidScheduler.token(intent.data) ?: return
        val ringer = ClockGraph.of(this).ringer
        if (intent.data?.lastPathSegment != START || ringer.current.value != null) return
        waitingForStart = RingingService.start(this, token)
        if (!waitingForStart) {
            Log.e(TAG, "service refused even from the ringing screen")
            return
        }
        lifecycleScope.launch {
            // Nothing rang after all (stale, or the service failed): do not stay as a blank screen.
            delay(START_LIMIT_MS)
            if (ringer.current.value == null) {
                waitingForStart = false
                finish()
            }
        }
    }

    private fun send(action: String, token: Token) {
        try {
            startForegroundService(RingingService.intent(this, action, token))
        } catch (e: RuntimeException) {
            Log.e(TAG, "cannot send $action", e)
        }
    }

    @Composable
    private fun Screen(ringing: Ringing) {
        Column(
            Modifier.fillMaxSize().background(Color.Black).padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(
                ringing.label?.takeIf { it.isNotBlank() } ?: stringResource(R.string.alarm_default_label),
                style = TextStyle(color = Color.White, fontSize = 32.sp),
            )
            Spacer(Modifier.height(64.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                Button(stringResource(R.string.alarm_snooze)) { send(RingingService.ACTION_SNOOZE, ringing.token) }
                Button(stringResource(R.string.alarm_stop)) { send(RingingService.ACTION_STOP, ringing.token) }
            }
        }
    }

    @Composable
    private fun Button(text: String, onClick: () -> Unit) {
        Box(
            Modifier.size(120.dp).clip(CircleShape).background(Color(0xFF3A3A3A)).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(text, style = TextStyle(color = Color.White, fontSize = 20.sp))
        }
    }

    companion object {
        private const val SCREEN = "screen"
        private const val START = "start"
        private const val START_LIMIT_MS = 10_000L

        /** With [start], the screen starts the ringing service if nothing rings yet. */
        fun intent(context: Context, token: Token, start: Boolean): Intent =
            Intent(context, RingingActivity::class.java)
                .setData(AndroidScheduler.uri(token, if (start) START else SCREEN))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}
