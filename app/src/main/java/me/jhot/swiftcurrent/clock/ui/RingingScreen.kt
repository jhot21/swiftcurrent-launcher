package me.jhot.swiftcurrent.clock.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens

/** Where the ringing screen is: ringing; "Alarm off" after its own Stop; or fading out because the ring ended. */
internal enum class RingStage { RINGING, ALARM_OFF, LEAVING }

/** Clock 9.3's ringing screen (docs/scratch/clock/ref 17b, 17f), in this app's greys and font. */
internal object RingLook {
    val background: Color get() = Tokens.surface
    val text: Color get() = Tokens.text
    val snooze: Color get() = AlarmLook.accent
    val onSnooze: Color get() = AlarmLook.onAccent
    val stop: Color get() = Tokens.chip
    val onStop: Color get() = Tokens.dot

    val time = AppType.alarmTimeOn.copy(fontSize = 130.sp, lineHeight = 140.sp)
    val label get() = AppType.row.copy(
        fontSize = 36.sp,
        lineHeight = 44.sp,
        // Lifts the name off the page: a dark shadow under dark letters would only smear them.
        shadow = Shadow((if (Tokens.darkText) Color.White else Color.Black).copy(alpha = 0.6f), Offset(0f, 4f), 8f),
    )
    val button = AppType.row.copy(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium)

    /** The time's size, fixed whatever the font scale: 130 sp at 1x. */
    val timeSize = 130.dp
    val timeLine = 140.dp

    val buttonHeight = 96.dp
    val buttonGap = 2.dp
    val side = 24.dp
    val bottom = 124.dp

    // From the captures (NOTES "Motion"): the screen comes in quickly, Stop cross-fades to "Alarm off" in ~70 ms, which
    // holds ~1 s, then fades out in ~110 ms.
    const val APPEAR_MS = 150
    const val ALARM_OFF_MS = 70
    const val HOLD_MS = 1_000L
    const val LEAVE_MS = 110
}

/**
 * The ringing screen: [time] (the time now, "02:01"), the alarm's [label] (its name or "Alarm"), and the large Snooze
 * and Stop pills, tapped as in Clock's default "Dismiss alarm with a: Tap". [spokenTime] is the time as TalkBack reads
 * it. [onLeft] is called once the screen has faded out after [RingStage.ALARM_OFF] or [RingStage.LEAVING].
 */
@Composable
internal fun RingingScreen(
    time: String,
    spokenTime: String,
    label: String,
    stage: RingStage,
    buttonsEnabled: Boolean,
    onSnooze: () -> Unit,
    onStop: () -> Unit,
    onLeft: () -> Unit,
    /** The whole screen's opacity, animated here; given only by tests, to read it. */
    alpha: Animatable<Float, AnimationVector1D> = remember { Animatable(0f) },
) {
    val left by rememberUpdatedState(onLeft)
    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(RingLook.APPEAR_MS, easing = LinearEasing)) }
    LaunchedEffect(stage) {
        if (stage == RingStage.RINGING) {
            // Back to ringing mid-fade (a newer alarm took over, or a Stop did not end the ring): fully visible again.
            alpha.animateTo(1f, tween(RingLook.APPEAR_MS, easing = LinearEasing))
            return@LaunchedEffect
        }
        if (stage == RingStage.ALARM_OFF) delay(RingLook.HOLD_MS)
        alpha.animateTo(0f, tween(RingLook.LEAVE_MS, easing = LinearEasing))
        left()
    }
    val ringing = stage == RingStage.RINGING
    Box(Modifier.fillMaxSize().background(RingLook.background).alpha(alpha.value).testTag("ring-screen")) {
        Crossfade(stage == RingStage.ALARM_OFF, Modifier.fillMaxSize(), tween(RingLook.ALARM_OFF_MS), label = "alarm-off") { off ->
            Box(Modifier.fillMaxSize()) {
                if (off) {
                    AppText(
                        stringResource(R.string.alarm_off),
                        RingLook.label,
                        Modifier.align(LABEL).semantics { liveRegion = LiveRegionMode.Polite },
                        color = RingLook.text,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    val description = stringResource(R.string.alarm_ringing_description, label, spokenTime)
                    // Read as one, and again whenever it changes (a newer alarm taking over).
                    Box(
                        Modifier.fillMaxSize().clearAndSetSemantics {
                            contentDescription = description
                            liveRegion = LiveRegionMode.Polite
                        },
                    ) {
                        // Already huge: it does not grow with the font scale, which would clip it at 2x.
                        // Through the density, which knows Android's non-linear font scaling.
                        val timeStyle = with(LocalDensity.current) {
                            RingLook.time.copy(fontSize = RingLook.timeSize.toSp(), lineHeight = RingLook.timeLine.toSp())
                        }
                        AppText(time, timeStyle, Modifier.align(TIME).testTag("ring-time"), color = RingLook.text, maxLines = 1)
                        AppText(
                            label,
                            RingLook.label,
                            Modifier.align(LABEL).padding(horizontal = RingLook.side).testTag("ring-label"),
                            color = RingLook.text,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (ringing || stage == RingStage.LEAVING) {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(start = RingLook.side, end = RingLook.side, bottom = RingLook.bottom),
                horizontalArrangement = Arrangement.spacedBy(RingLook.buttonGap),
            ) {
                RingButton(stringResource(R.string.alarm_snooze), "ring-snooze", RingLook.snooze, RingLook.onSnooze, buttonsEnabled, onSnooze)
                RingButton(stringResource(R.string.alarm_stop), "ring-stop", RingLook.stop, RingLook.onStop, buttonsEnabled, onStop)
            }
        }
    }
}

@Composable
private fun RowScope.RingButton(
    text: String,
    tag: String,
    background: Color,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier.weight(1f).height(RingLook.buttonHeight).testTag(tag)
            .clip(CircleShape)
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { AppText(text, RingLook.button, color = color, maxLines = 1) }
}

// Clock centres the time at 44% of the height and the label at 60%; these biases put them there on a 891 dp screen.
private val TIME = BiasAlignment(0f, -0.15f)
private val LABEL = BiasAlignment(0f, 0.22f)
