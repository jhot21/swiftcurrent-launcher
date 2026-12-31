package me.jhot.swiftcurrent.ui.agenda

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BasicTooltipBox
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberBasicTooltipState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.LazySheetScaffold
import me.jhot.swiftcurrent.ui.design.SheetReveal
import me.jhot.swiftcurrent.ui.design.Tokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** An event's alarm as the agenda shows it: [time] when it rings, or a [dropped] mark when a move put that time in the past. */
data class AlarmMark(val time: String, val dropped: Boolean = false, val more: Int = 0)

/**
 * "Your agenda": days with their events, a colored bar per calendar, the time range with how soon it
 * starts, the location, and a plus button in the header for a new event. Which calendars show is a setting, not
 * a control here. [now] and [zone] are passed in so the sheet shows exactly what the shell computed.
 *
 * [alarms] marks the events that have one. A tap opens an event in place with its [details] under it, one at a time,
 * and the sheet takes the whole screen until it is closed by another tap or back.
 */
@Composable
fun AgendaSheet(
    days: List<AgendaDay>,
    onNewEvent: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    alarms: Map<OccurrenceKey, AlarmMark> = emptyMap(),
    details: @Composable (AgendaEvent) -> Unit = {},
) {
    val formatter = rememberAgendaFormatter()
    val locale = LocalLocale.current.platformLocale
    val dateFormat = remember(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale)
    }
    // The open row's key, which names a day as well as an event: one spanning days opens only where it was tapped.
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // The row just closed, which the shrinking sheet must not leave below the fold.
    var closed by remember { mutableStateOf<String?>(null) }
    val close = {
        closed = open
        open = null
    }
    // Null once the open event has left the list.
    val reveal = revealOf(days, open)
    // Two weeks of events can be dozens of rows, so only the ones in view are composed when the sheet opens.
    LazySheetScaffold(
        title = stringResource(R.string.agenda_title), onDismiss = onDismiss,
        action = { NewEventButton { onNewEvent(LocalDate.ofInstant(now, zone)) } },
        subtitle = if (days.any { it.events.isNotEmpty() }) stringResource(R.string.agenda_tap_hint) else null,
        listModifier = Modifier.testTag("agenda-sheet"),
        expanded = reveal != null,
        reveal = reveal,
        keep = revealOf(days, closed),
        onBack = if (reveal != null) close else null,
    ) {
        if (days.none { it.events.isNotEmpty() }) {
            item(key = "empty") {
                AppText(stringResource(R.string.agenda_empty), AppType.body, Modifier.padding(start = 4.dp), color = Tokens.dimText)
            }
        }
        days.forEach { day ->
            // Keys are strings so they survive a saved state; an event spanning days is listed on each, hence the date.
            item(key = "day-${day.date}") {
                Row(
                    Modifier.padding(start = 4.dp, top = 12.dp).testTag("agenda-day-${day.date}"),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppText(dateFormat.format(day.date), AppType.body)
                    if (day.label != null) AppText(day.label, AppType.label, color = Tokens.dimText)
                }
            }
            val keys = rowKeys(day)
            items(day.events.size, key = { keys[it] }) { i ->
                val e = day.events[i]
                val expanded = open == keys[i]
                // The card fades in and out as the row grows and shrinks, so neither shows as a jump.
                val card by animateColorAsState(if (expanded) Tokens.card else Tokens.card.copy(alpha = 0f))
                // The top padding keeps the calendar's bar inside the card's rounded corner.
                val inset by animateDpAsState(if (expanded) 8.dp else 0.dp)
                Column(Modifier.fillMaxWidth().background(card, Tokens.cardShape).padding(top = inset)) {
                    EventRow(
                        e, formatter.title(e), formatter.detail(e, now, zone),
                        // The open row lists its alarms, so it needs no mark.
                        if (expanded) null else alarms[e.key],
                        expanded = expanded,
                        onClick = {
                            if (expanded) {
                                close()
                            } else {
                                closed = null
                                open = keys[i]
                            }
                        },
                    )
                    AnimatedVisibility(expanded) { Box(Modifier.padding(12.dp)) { details(e) } }
                }
            }
        }
    }
}

/** Where the row with [key] sits in the list, counting the day headers above it, or null when it is not there. */
private fun revealOf(days: List<AgendaDay>, key: String?): SheetReveal? {
    if (key == null) return null
    var index = 0
    for (day in days) {
        index++
        val row = rowKeys(day).indexOf(key)
        if (row >= 0) return SheetReveal(key, index + row)
        index += day.events.size
    }
    return null
}

/** A key for each of [day]'s events: the date and the occurrence, with a count added to any that repeat, which a lazy list rejects. */
private fun rowKeys(day: AgendaDay): List<String> {
    val seen = HashMap<String, Int>()
    return day.events.map { e ->
        val base = "${day.date}/${e.key.seriesId}/${e.key.instanceMs}"
        val n = seen.merge(base, 1, Int::plus)!!
        if (n == 1) base else "$base#$n"
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EventRow(
    event: AgendaEvent,
    title: String,
    detail: String?,
    mark: AlarmMark?,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val state = stringResource(if (expanded) R.string.agenda_event_expanded else R.string.agenda_event_collapsed)
    val barColor = Color(event.calendarColor or OPAQUE)
    Row(
        Modifier.fillMaxWidth().testTag("agenda-event")
            .drawBehind {
                // The calendar's bar is drawn rather than laid out as a full-height child: that needed an intrinsic
                // height pass, which measures every row's text again.
                drawRoundRect(barColor, topLeft = Offset(4.dp.toPx(), 0f), size = Size(6.dp.toPx(), size.height), cornerRadius = CornerRadius(3.dp.toPx()))
            }
            // A plain clickable would take a held press as a tap when the finger lifts; holding a row does nothing.
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = {}, hapticFeedbackEnabled = false)
            .semantics { stateDescription = state },
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Past the bar: 4dp in, 6dp wide, then the 20dp gap.
        Column(Modifier.weight(1f).padding(start = 30.dp, top = 4.dp, bottom = 4.dp)) {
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
            if (mark.dropped) DroppedAlarmMark() else AlarmMarkBadge(if (mark.more > 0) "${mark.time} +${mark.more}" else mark.time)
        }
    }
}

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
