package me.jhot.swiftcurrent.clock.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens
import java.time.LocalTime

/**
 * The alarm screens' look: Clock 9.3's layout, shapes and sizes (docs/scratch/clock/ref/NOTES.md), drawn in this app's
 * greys. Clock's accent-tinted surfaces map to the lighter greys, its dark ones to the darker.
 */
internal object AlarmLook {
    val background: Color get() = Tokens.background
    val cardOn: Color get() = Tokens.chip
    val cardOff: Color get() = Tokens.surface
    val textOn: Color get() = Tokens.text
    val textOff: Color get() = Tokens.dimText

    /** An alarm's name beside its day: a little dimmer than the day, as in Clock. */
    val nameOn: Color get() = Tokens.dot
    val sheet: Color get() = Tokens.sheet
    val row: Color get() = Tokens.card
    val pill: Color get() = Tokens.chip
    val icon: Color get() = Tokens.dimText
    val accent: Color get() = Tokens.dot
    val onAccent: Color get() = Tokens.onFill
    val snackbar: Color get() = Tokens.card
    val outline: Color get() = Tokens.dimText.copy(alpha = 0.7f)
    val handle: Color get() = Tokens.dimText.copy(alpha = 0.7f)
    val scrim = Color.Black.copy(alpha = 0.6f)

    val side = 16.dp
    val cardShape = RoundedCornerShape(24.dp)
    val cardHeight = 155.dp
    val cardGap = 2.dp
    val cardInset = 24.dp
    val fabSize = 80.dp
    val fabShape = RoundedCornerShape(24.dp)
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val groupRadius = 12.dp
    val innerRadius = 4.dp
    val pillHeight = 40.dp
    val iconSize = 24.dp
}

/** "7:00" large with "AM" small on its baseline, as Clock writes a time; 24-hour times have no second part. */
@Composable
internal fun AlarmTimeText(time: LocalTime, formats: AlarmFormats, style: TextStyle, color: Color, tag: String? = null) {
    val (digits, meridiem) = formats.timeParts(time)
    Row {
        AppText(digits, style, (if (tag != null) Modifier.testTag(tag) else Modifier).alignBy(FirstBaseline), color = color)
        if (meridiem != null) {
            Spacer(Modifier.width(2.dp))
            AppText(meridiem, AppType.row, Modifier.alignBy(FirstBaseline), color = color)
        }
    }
}

/**
 * Clock's switch: 52×32, an outlined dark track with a small thumb when off, a light track with a larger thumb in
 * [thumbOn] when on; the thumb grows while pressed. [label] is its accessible name and [tag] its test identifier.
 */
@Composable
internal fun AlarmSwitch(
    on: Boolean,
    label: String,
    tag: String,
    thumbOn: Color,
    trackOff: Color,
    onChange: (Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val thumb by animateDpAsState(
        when {
            pressed -> 28.dp
            on -> 24.dp
            else -> 16.dp
        },
        tween(100),
        label = "thumb",
    )
    // Clock swaps the colours at once (NOTES: "snaps"); only the thumb's travel is animated.
    val travel by animateDpAsState(if (on) 20.dp else 0.dp, tween(150), label = "travel")
    // Clock's switch is 32dp tall but takes a finger's 48dp: the touch box is taller than the track it centres.
    Box(
        Modifier
            .testTag(tag)
            .semantics { contentDescription = label }
            .toggleable(value = on, interactionSource = interaction, indication = null, role = Role.Switch, onValueChange = onChange)
            .size(width = 52.dp, height = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(width = 52.dp, height = 32.dp)
                .background(if (on) AlarmLook.accent else trackOff, CircleShape)
                .then(if (on) Modifier else Modifier.border(2.dp, AlarmLook.outline, CircleShape)),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.padding(start = 16.dp + travel - thumb / 2).size(thumb).background(if (on) thumbOn else AlarmLook.outline, CircleShape))
        }
    }
}

/** A rounded button with a label, such as Edit, Cancel, Delete and Save. */
@Composable
internal fun AlarmPill(
    label: String,
    tag: String,
    background: Color = AlarmLook.pill,
    color: Color = Tokens.text,
    onClick: () -> Unit,
) {
    Box(
        Modifier.testTag(tag)
            .heightIn(min = AlarmLook.pillHeight)
            .background(background, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { AppText(label, AppType.row, color = color, maxLines = 1) }
}

@Composable
internal fun AlarmIcon(color: Color = AlarmLook.icon, size: Dp = AlarmLook.iconSize, draw: DrawScope.(Color) -> Unit) {
    Box(Modifier.size(size).drawBehind { draw(color) })
}

// Line icons in the style of the app's other glyphs, standing in for Clock's Material symbols.

private fun DrawScope.stroke() = Stroke(size.width * 0.09f, cap = StrokeCap.Round)

/** A calendar page with a small clock in its corner: "Schedule alarm". */
internal fun DrawScope.calendarClock(color: Color) {
    calendarPage(color)
    val r = size.width * 0.2f
    val c = Offset(size.width * 0.74f, size.height * 0.76f)
    drawCircle(Tokens.background, r * 1.25f, c)
    drawCircle(color, r, c, style = stroke())
    drawLine(color, c, Offset(c.x, c.y - r * 0.6f), size.width * 0.07f, StrokeCap.Round)
}

/** A calendar page: an alarm tied to a calendar event. */
internal fun DrawScope.calendarEvent(color: Color) = calendarPage(color)

/** Two arrows chasing round a loop: an alarm that repeats. */
internal fun DrawScope.repeatArrows(color: Color) {
    val w = size.width
    val box = Size(w * 0.64f, w * 0.64f)
    val corner = Offset(w * 0.18f, w * 0.18f)
    // Two arcs a little short of a half turn each, with a head on the end of each.
    drawArc(color, 200f, 140f, false, corner, box, style = stroke())
    drawArc(color, 20f, 140f, false, corner, box, style = stroke())
    val c = Offset(w * 0.5f, w * 0.5f)
    val r = w * 0.32f
    for (end in listOf(340f, 160f)) {
        val a = Math.toRadians(end.toDouble())
        val tip = Offset(c.x + r * Math.cos(a).toFloat(), c.y + r * Math.sin(a).toFloat())
        // The tangent at the end of a clockwise arc points to the next angle round.
        val t = Math.toRadians(end + 90.0)
        val dir = Offset(Math.cos(t).toFloat(), Math.sin(t).toFloat())
        val side = Offset(-dir.y, dir.x)
        val back = Offset(tip.x - dir.x * w * 0.14f, tip.y - dir.y * w * 0.14f)
        drawLine(color, tip, Offset(back.x + side.x * w * 0.1f, back.y + side.y * w * 0.1f), w * 0.08f, StrokeCap.Round)
        drawLine(color, tip, Offset(back.x - side.x * w * 0.1f, back.y - side.y * w * 0.1f), w * 0.08f, StrokeCap.Round)
    }
}

/** A calendar page crossed out: cancel the scheduled date. */
internal fun DrawScope.calendarCross(color: Color) {
    calendarPage(color)
    val w = size.width
    drawLine(color, Offset(w * 0.38f, w * 0.5f), Offset(w * 0.62f, w * 0.74f), w * 0.08f, StrokeCap.Round)
    drawLine(color, Offset(w * 0.62f, w * 0.5f), Offset(w * 0.38f, w * 0.74f), w * 0.08f, StrokeCap.Round)
}

private fun DrawScope.calendarPage(color: Color) {
    val w = size.width
    drawRoundRect(color, Offset(w * 0.14f, w * 0.2f), Size(w * 0.72f, w * 0.7f), CornerRadius(w * 0.1f), style = stroke())
    drawLine(color, Offset(w * 0.14f, w * 0.38f), Offset(w * 0.86f, w * 0.38f), w * 0.09f)
    drawLine(color, Offset(w * 0.34f, w * 0.1f), Offset(w * 0.34f, w * 0.24f), w * 0.09f, StrokeCap.Round)
    drawLine(color, Offset(w * 0.66f, w * 0.1f), Offset(w * 0.66f, w * 0.24f), w * 0.09f, StrokeCap.Round)
}

/** An alarm clock: the pause row, and with [check] the "Resume on" line of a card. */
internal fun DrawScope.alarmClock(color: Color, check: Boolean = false) {
    val w = size.width
    val c = Offset(w * 0.5f, w * 0.55f)
    drawCircle(color, w * 0.34f, c, style = stroke())
    drawLine(color, Offset(w * 0.1f, w * 0.22f), Offset(w * 0.24f, w * 0.1f), w * 0.09f, StrokeCap.Round)
    drawLine(color, Offset(w * 0.9f, w * 0.22f), Offset(w * 0.76f, w * 0.1f), w * 0.09f, StrokeCap.Round)
    if (check) {
        drawLine(color, Offset(w * 0.36f, w * 0.56f), Offset(w * 0.46f, w * 0.66f), w * 0.08f, StrokeCap.Round)
        drawLine(color, Offset(w * 0.46f, w * 0.66f), Offset(w * 0.65f, w * 0.46f), w * 0.08f, StrokeCap.Round)
    } else {
        drawLine(color, c, Offset(c.x, c.y - w * 0.18f), w * 0.08f, StrokeCap.Round)
        drawLine(color, c, Offset(c.x + w * 0.13f, c.y + w * 0.08f), w * 0.08f, StrokeCap.Round)
    }
}

/** A label tag: "Alarm name". */
internal fun DrawScope.labelTag(color: Color) {
    val w = size.width
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(w * 0.12f, w * 0.28f)
        lineTo(w * 0.62f, w * 0.28f)
        lineTo(w * 0.88f, w * 0.5f)
        lineTo(w * 0.62f, w * 0.72f)
        lineTo(w * 0.12f, w * 0.72f)
        close()
    }
    drawPath(path, color, style = Stroke(w * 0.09f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

/** A bell: "Sound". */
internal fun DrawScope.bell(color: Color) {
    val w = size.width
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(w * 0.22f, w * 0.72f)
        lineTo(w * 0.28f, w * 0.62f)
        lineTo(w * 0.28f, w * 0.44f)
        cubicTo(w * 0.28f, w * 0.18f, w * 0.72f, w * 0.18f, w * 0.72f, w * 0.44f)
        lineTo(w * 0.72f, w * 0.62f)
        lineTo(w * 0.78f, w * 0.72f)
        close()
    }
    drawPath(path, color, style = Stroke(w * 0.09f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    drawLine(color, Offset(w * 0.44f, w * 0.84f), Offset(w * 0.56f, w * 0.84f), w * 0.09f, StrokeCap.Round)
}

/** A phone between two short lines on each side: "Vibrate". */
internal fun DrawScope.vibrate(color: Color) {
    val w = size.width
    drawRoundRect(color, Offset(w * 0.32f, w * 0.14f), Size(w * 0.36f, w * 0.72f), CornerRadius(w * 0.08f), style = stroke())
    for (x in listOf(0.18f, 0.82f)) drawLine(color, Offset(w * x, w * 0.34f), Offset(w * x, w * 0.66f), w * 0.08f, StrokeCap.Round)
    for (x in listOf(0.06f, 0.94f)) drawLine(color, Offset(w * x, w * 0.42f), Offset(w * x, w * 0.58f), w * 0.08f, StrokeCap.Round)
}

/** A plus: add a pause. */
internal fun DrawScope.plus(color: Color) {
    val w = size.width
    drawLine(color, Offset(w * 0.2f, w * 0.5f), Offset(w * 0.8f, w * 0.5f), w * 0.08f, StrokeCap.Round)
    drawLine(color, Offset(w * 0.5f, w * 0.2f), Offset(w * 0.5f, w * 0.8f), w * 0.08f, StrokeCap.Round)
}

/** Three dots in a column: the list's overflow menu. */
internal fun DrawScope.moreDots(color: Color) {
    for (y in listOf(0.25f, 0.5f, 0.75f)) drawCircle(color, size.width * 0.08f, Offset(size.width * 0.5f, size.height * y))
}

/** Space as tall as Clock leaves between groups of rows in the editor. */
@Composable
internal fun GroupGap() = Spacer(Modifier.height(16.dp))
