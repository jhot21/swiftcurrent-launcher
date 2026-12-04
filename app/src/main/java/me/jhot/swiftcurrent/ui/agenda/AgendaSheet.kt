package me.jhot.swiftcurrent.ui.agenda

import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BasicTooltipBox
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberBasicTooltipState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import kotlinx.coroutines.launch
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.agenda.AgendaDay
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.rememberAgendaFormatter
import me.jhot.swiftcurrent.alarms.OccurrenceKey
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.SheetScaffold
import me.jhot.swiftcurrent.ui.design.Tokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.coroutines.coroutineContext

/** An event's alarm as the agenda shows it: [time] when it rings, or a [dropped] mark when a move put that time in the past. */
data class AlarmMark(val time: String, val dropped: Boolean = false)

/** A clock alarm still to be dismissed, and the sentence that explains why. The caller builds the whole [text]. */
data class RemovalLine(val id: Long, val text: String)

/**
 * "Your agenda": days with their events, a colored bar per calendar, the time range with how soon it
 * starts, the location, and a plus button in the header for a new event. Which calendars show is a setting, not
 * a control here. [now] and [zone] are passed in so the sheet shows exactly what the shell computed.
 *
 * [alarms] marks the events that have one, [removals] are clock alarms to dismiss before the days, a tap opens an
 * event and a hold reports it as [onEventHold] so the shell can change its alarm.
 */
@Composable
fun AgendaSheet(
    days: List<AgendaDay>,
    onNewEvent: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    onEvent: (AgendaEvent) -> Unit = {},
    alarms: Map<OccurrenceKey, AlarmMark> = emptyMap(),
    removals: List<RemovalLine> = emptyList(),
    onEventHold: (AgendaEvent) -> Unit = {},
    onRemoveNow: (Long) -> Unit = {},
) {
    val formatter = rememberAgendaFormatter()
    val locale = LocalLocale.current.platformLocale
    val dateFormat = remember(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale)
    }
    SheetScaffold(
        title = stringResource(R.string.agenda_title), onDismiss = onDismiss,
        action = { NewEventButton { onNewEvent(LocalDate.ofInstant(now, zone)) } },
        subtitle = if (days.any { it.events.isNotEmpty() }) stringResource(R.string.agenda_hold_hint) else null,
    ) {
        Column(Modifier.testTag("agenda-sheet"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            removals.forEach { line -> RemovalRow(line, onRemoveNow) }
            if (days.none { it.events.isNotEmpty() }) {
                AppText(stringResource(R.string.agenda_empty), AppType.body, Modifier.padding(start = 4.dp), color = Tokens.dimText)
            }
            days.forEach { day ->
                Row(
                    Modifier.padding(start = 4.dp, top = 12.dp).testTag("agenda-day-${day.date}"),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppText(dateFormat.format(day.date), AppType.body)
                    if (day.label != null) AppText(day.label, AppType.label, color = Tokens.dimText)
                }
                day.events.forEach { e ->
                    EventRow(
                        e, formatter.title(e), formatter.detail(e, now, zone), alarms[e.key],
                        onClick = { onEvent(e) }, onHold = { onEventHold(e) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EventRow(
    event: AgendaEvent,
    title: String,
    detail: String?,
    mark: AlarmMark?,
    onClick: () -> Unit,
    onHold: () -> Unit,
) {
    val presses = remember { MutableInteractionSource() }
    val fill = rememberHoldFill(presses)
    Row(
        Modifier.fillMaxWidth().testTag("agenda-event")
            .drawBehind {
                if (fill.value > 0f) {
                    drawRoundRect(Tokens.card, size = size.copy(width = size.width * fill.value), cornerRadius = CornerRadius(8.dp.toPx()))
                }
            }
            .combinedClickable(
                interactionSource = presses,
                // The fill is the press feedback; the default overlay would darken it.
                indication = null,
                role = Role.Button,
                onClickLabel = stringResource(R.string.agenda_open_event),
                onLongClickLabel = stringResource(R.string.alarm_hold),
                onClick = onClick,
                onLongClick = onHold,
            )
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.padding(start = 4.dp).width(6.dp).fillMaxHeight()
                .background(Color(event.calendarColor or OPAQUE), RoundedCornerShape(3.dp)),
        )
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            AppText(title, AppType.body)
            if (detail != null) AppText(detail, AppType.label, color = Tokens.dimText)
            if (event.location != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PinGlyph(stringResource(R.string.agenda_location))
                    AppText(event.location, AppType.label, color = Tokens.dimText)
                }
            }
        }
        if (mark != null) {
            if (mark.dropped) DroppedAlarmMark() else AlarmMarkBadge(mark.time)
        }
    }
}

/**
 * How far a held row has filled, 0 to 1, reaching 1 as the long press registers. In a scrolling list a press is only
 * reported after the platform's tap timeout, so quick taps and scrolls show nothing and the fill takes what is left.
 */
@Composable
private fun rememberHoldFill(presses: InteractionSource): State<Float> {
    val pressed by presses.collectIsPressedAsState()
    val holdMillis = LocalViewConfiguration.current.longPressTimeoutMillis
    val fill = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        // The hold itself ignores the system's animation scale, so the fill undoes it; with animations off there is none.
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        val millis = holdMillis - android.view.ViewConfiguration.getTapTimeout()
        when {
            scale == 0f -> fill.snapTo(0f)
            pressed -> fill.animateTo(1f, tween((millis / scale).toInt(), easing = LinearEasing))
            else -> fill.animateTo(0f, tween(FADE_MILLIS))
        }
    }
    return fill.asState()
}

private const val FADE_MILLIS = 150

/** The alarm's glyph and time at the end of its event's row. */
@Composable
private fun AlarmMarkBadge(time: String) {
    Row(
        Modifier.testTag("agenda-alarm").padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AlarmGlyph(stringResource(R.string.alarm_icon), dropped = false)
        AppText(time, AppType.label, color = Tokens.dimText)
    }
}

/**
 * A dropped alarm keeps its own 48dp target so a tap or hold explains it instead of opening the event. The
 * explanation is a tooltip rather than a second line, since the mark has no time left to show.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DroppedAlarmMark() {
    val label = stringResource(R.string.alarm_why_dropped)
    val message = stringResource(R.string.alarm_dropped)
    // Each mark gets its own mutex: the shared default would let one open explanation block another mark's.
    val state = rememberBasicTooltipState(isPersistent = true, mutatorMutex = remember { MutatorMutex() })
    val scope = rememberCoroutineScope()
    val edge = with(LocalDensity.current) { 16.dp.roundToPx() }
    BasicTooltipBox(
        positionProvider = remember(edge) { BelowAnchorPositionProvider(edge) },
        state = state,
        tooltip = {
            AppText(
                message, AppType.label,
                Modifier.background(Tokens.card, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
            )
        },
        enableUserInput = false,
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).testTag("agenda-alarm-dropped")
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = label,
                    onLongClickLabel = label,
                    onClick = { scope.launch { state.show() } },
                    onLongClick = { scope.launch { state.show() } },
                ),
            contentAlignment = Alignment.Center,
        ) {
            AlarmGlyph(stringResource(R.string.alarm_icon), dropped = true)
        }
    }
}

/** An alarm clock, struck through when the alarm was dropped. */
@Composable
private fun AlarmGlyph(description: String, dropped: Boolean) {
    Canvas(Modifier.size(14.dp).semantics { contentDescription = description }) {
        val w = 1.5.dp.toPx()
        val r = size.minDimension / 2 - w * 2
        val c = center
        drawCircle(Tokens.dimText, radius = r, center = c, style = Stroke(w))
        // The two bells; without them the mark reads as a plain clock.
        drawLine(Tokens.dimText, Offset(0f, size.height * 0.25f), Offset(size.width * 0.25f, 0f), w)
        drawLine(Tokens.dimText, Offset(size.width * 0.75f, 0f), Offset(size.width, size.height * 0.25f), w)
        drawLine(Tokens.dimText, c, Offset(c.x, c.y - r * 0.55f), w)
        drawLine(Tokens.dimText, c, Offset(c.x + r * 0.45f, c.y), w)
        if (dropped) drawLine(Tokens.dimText, Offset(0f, size.height), Offset(size.width, 0f), w)
    }
}

/** A clock alarm to dismiss: its whole sentence, and a Remove button that does it now. */
@Composable
private fun RemovalRow(line: RemovalLine, onRemoveNow: (Long) -> Unit) {
    val remove = stringResource(R.string.alarm_remove)
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp).testTag("agenda-removal-${line.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppText(line.text, AppType.label, Modifier.weight(1f), color = Tokens.dimText)
        Box(
            Modifier.clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClickLabel = remove, onClick = { onRemoveNow(line.id) })
                .padding(horizontal = 12.dp, vertical = 14.dp),
        ) {
            AppText(remove, AppType.label)
        }
    }
}

/** The header's add button. A long press explains it, since the plus has no label of its own. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NewEventButton(onClick: () -> Unit) {
    val label = stringResource(R.string.agenda_new_event)
    val edge = with(LocalDensity.current) { 16.dp.roundToPx() }
    BasicTooltipBox(
        positionProvider = remember(edge) { BelowAnchorPositionProvider(edge) },
        state = rememberBasicTooltipState(isPersistent = false),
        tooltip = {
            AppText(
                label, AppType.label,
                Modifier.background(Tokens.card, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
            )
        },
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).testTag("agenda-new-event")
                .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(18.dp)) {
                val w = 2.dp.toPx()
                drawLine(Tokens.text, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), w)
                drawLine(Tokens.text, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), w)
            }
        }
    }
}

/** Centers the tooltip under the button, kept inside the window. */
private class BelowAnchorPositionProvider(private val edge: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(edge, (windowSize.width - popupContentSize.width - edge).coerceAtLeast(edge))
        return IntOffset(x, anchorBounds.bottom)
    }
}

/** A map pin: a ring with a point below it. */
@Composable
private fun PinGlyph(description: String) {
    Canvas(Modifier.size(width = 14.dp, height = 18.dp).semantics { contentDescription = description }) {
        val w = Stroke(1.5.dp.toPx())
        val r = size.width / 2 - w.width
        drawCircle(Tokens.dimText, radius = r, center = Offset(size.width / 2, size.width / 2), style = w)
        drawLine(Tokens.dimText, Offset(size.width / 2 - r * 0.7f, size.width / 2 + r * 0.7f), Offset(size.width / 2, size.height), w.width)
        drawLine(Tokens.dimText, Offset(size.width / 2 + r * 0.7f, size.width / 2 + r * 0.7f), Offset(size.width / 2, size.height), w.width)
    }
}

// The provider's color is RGB in some rows; force the alpha so a color is never invisible.
private const val OPAQUE = 0xFF000000.toInt()
