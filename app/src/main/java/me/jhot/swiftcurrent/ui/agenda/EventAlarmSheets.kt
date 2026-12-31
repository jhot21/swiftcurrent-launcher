package me.jhot.swiftcurrent.ui.agenda

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import me.jhot.swiftcurrent.clock.events.EventTiming
import me.jhot.swiftcurrent.clock.events.FollowCalendar
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.SheetScaffold
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.checkGlyph
import me.jhot.swiftcurrent.ui.design.linkGlyph
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val DEFAULT_MINUTES = 60
private const val CUSTOM_LEAST = 1
private const val CUSTOM_MOST = 1440
private const val CUSTOM_DIGITS = 4
private val MINUTE_CHOICES = listOf(15, 30, 45, 60, 90)
private val MORNING = LocalTime.of(8, 0)
private val EVENING = LocalTime.of(20, 0)

/** One of the menu's items besides the alarm's own. */
data class EventMenuItem(val tag: String, val label: String, val icon: EventMenuIcon, val onClick: () -> Unit)

/**
 * The long-press menu for an agenda event: one way to make an alarm, or [hasAlarm] the two ways to change or remove it.
 * [title] is the event's name, exactly as the row showed it.
 */
@Composable
fun EventMenuSheet(
    title: String,
    hasAlarm: Boolean,
    onCreate: () -> Unit,
    onChange: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
    extras: List<EventMenuItem> = emptyList(),
    /** Hides the event; offered last, below the extras, so the harmless items come first. */
    onHide: (() -> Unit)? = null,
) {
    SheetScaffold(title = title, onDismiss = onDismiss) {
        if (hasAlarm) {
            SheetCard(
                icon = { AlarmGlyph() }, title = stringResource(R.string.alarm_menu_change),
                onClick = onChange, modifier = Modifier.testTag("event-menu-change"),
            )
            SheetCard(
                icon = { AlarmGlyph() }, title = stringResource(R.string.alarm_menu_remove),
                onClick = onRemove, modifier = Modifier.testTag("event-menu-remove"),
            )
        } else {
            SheetCard(
                icon = { AlarmGlyph() }, title = stringResource(R.string.alarm_menu_create),
                onClick = onCreate, modifier = Modifier.testTag("event-menu-create"),
            )
        }
        for (item in extras) {
            SheetCard(icon = { ItemGlyph(item.icon) }, title = item.label, onClick = item.onClick, modifier = Modifier.testTag(item.tag))
        }
        if (onHide != null) {
            SheetCard(
                icon = { ItemGlyph(EventMenuIcon.HIDE) }, title = stringResource(R.string.event_menu_hide),
                onClick = onHide, modifier = Modifier.testTag("event-menu-hide"),
            )
        }
    }
}

/**
 * Places an alarm for [event]: minutes before a timed event's start, a picked time on its date, or, for an all-day
 * event, a picked time on that day or the evening before. The alarm's own instant decides whether Save is offered.
 *
 * [initial] fills the form with an alarm being edited. A picked time keeps its own date, which can differ from the
 * event's after a move, until another mode is chosen.
 *
 * [pickTime] is the platform dialog in the app and a fake in tests.
 */
@Composable
fun EventAlarmSheet(
    event: AgendaEvent,
    now: Instant,
    zone: ZoneId,
    onSave: (EventTiming) -> Unit,
    onDismiss: () -> Unit,
    pickTime: (initial: LocalTime, onPicked: (LocalTime) -> Unit) -> Unit = rememberPlatformTimePicker(),
    initial: EventTiming? = null,
) {
    val locale = LocalLocale.current.platformLocale
    val timeFormat = remember(locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
    val dateFormat = remember(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale)
    }
    val eventDate = event.start.atZone(zone).toLocalDate()
    // An hour before, but never back across midnight: a picked time is placed on the event's own date.
    val defaultAtTime = maxOf(event.start.minus(Duration.ofHours(1)), eventDate.atStartOfDay(zone).toInstant())
        .atZone(zone).toLocalTime()

    // The all-day form has no "before start" mode, so such an alarm, left by an event that became all-day, is shown as
    // the time it rings.
    val seed = if (event.allDay && initial is EventTiming.BeforeStart) EventTiming.At(initial.ringsAt(event.start)) else initial
    val seedMinutes = (seed as? EventTiming.BeforeStart)?.minutes
    val seedAt = (seed as? EventTiming.At)?.instant?.atZone(zone)
    val seedDate = seedAt?.toLocalDate()

    var byMinutes by remember(event, initial) { mutableStateOf(!event.allDay && seedAt == null) }
    var minutes by remember(event, initial) { mutableStateOf(seedMinutes ?: DEFAULT_MINUTES) }
    var custom by remember(event, initial) { mutableStateOf(seedMinutes != null && seedMinutes !in MINUTE_CHOICES) }
    var customText by remember(event, initial) { mutableStateOf(if (custom) seedMinutes.toString() else "") }
    var pickedAt by remember(event, initial) { mutableStateOf(seedAt?.toInstant()) }
    var eveningBefore by remember(event, initial) { mutableStateOf(seedDate == eventDate.minusDays(1)) }
    var allDayTime by remember(event, initial) { mutableStateOf(seedAt?.toLocalTime()) }
    // An all-day alarm's date that is neither of the two modes'.
    var ownDate by remember(event, initial) {
        mutableStateOf(seedDate?.takeIf { it != eventDate && it != eventDate.minusDays(1) })
    }

    val minutesValue = if (custom) customText.toIntOrNull() else minutes
    val minutesValid = minutesValue != null && minutesValue in CUSTOM_LEAST..CUSTOM_MOST
    val beforeStart = minutesValue?.takeIf { it in CUSTOM_LEAST..CUSTOM_MOST }
        ?.let { EventTiming.BeforeStart(it).ringsAt(event.start) }
    val atInstant = pickedAt ?: LocalDateTime.of(eventDate, defaultAtTime).atZone(zone).toInstant()
    val allDayDate = ownDate ?: if (eveningBefore) eventDate.minusDays(1) else eventDate
    val allDayTimeNow = allDayTime ?: if (eveningBefore) EVENING else MORNING
    val allDayInstant = LocalDateTime.of(allDayDate, allDayTimeNow).atZone(zone).toInstant()

    val at = when {
        event.allDay -> allDayInstant
        byMinutes -> beforeStart
        else -> atInstant
    }
    val canSave = at != null && FollowCalendar.canSave(at, now)

    val atDate = atInstant.atZone(zone).toLocalDate()
    fun pick(from: LocalTime, onPicked: (LocalTime) -> Unit) = pickTime(from) { onPicked(it) }

    SheetScaffold(
        title = event.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.alarm_untitled),
        onDismiss = onDismiss,
    ) {
        Box(Modifier.testTag("event-alarm-sheet"))
        if (event.allDay) {
            OptionRow {
                OptionChip(stringResource(R.string.alarm_that_day), ownDate == null && !eveningBefore, "alarm-mode-that-day") {
                    ownDate = null
                    eveningBefore = false
                }
                OptionChip(stringResource(R.string.alarm_evening_before), ownDate == null && eveningBefore, "alarm-mode-evening-before") {
                    ownDate = null
                    eveningBefore = true
                }
            }
            TimeChoiceCard(
                title = stringResource(R.string.alarm_at_time, timeFormat.text(allDayInstant, zone)),
                description = dateFormat.format(allDayDate),
                onClick = { pick(allDayTimeNow) { allDayTime = it } },
            )
        } else {
            OptionRow {
                OptionChip(stringResource(R.string.alarm_before_start), byMinutes, "alarm-mode-before") {
                    byMinutes = true
                    pickedAt = null
                }
                OptionChip(stringResource(R.string.alarm_at_a_time), !byMinutes, "alarm-mode-at") {
                    // Chosen again it only changes the time; switched to, it starts from the event.
                    val date = if (byMinutes) eventDate else atDate
                    val from = if (byMinutes) defaultAtTime else atInstant.atZone(zone).toLocalTime()
                    byMinutes = false
                    pick(from) { pickedAt = onDate(date, it, zone) }
                }
            }
            if (byMinutes) {
                OptionRow {
                    for (m in MINUTE_CHOICES) {
                        OptionChip(stringResource(R.string.alarm_minutes_option, m), !custom && minutes == m, "alarm-chip-$m") {
                            custom = false
                            minutes = m
                        }
                    }
                    OptionChip(stringResource(R.string.alarm_custom), custom, "alarm-chip-custom") {
                        custom = true
                        if (customText.isBlank()) customText = minutes.toString()
                    }
                }
                if (custom) CustomMinutesField(customText) { customText = it }
                AppText(
                    stringResource(R.string.alarm_starts, dateFormat.format(event.start.atZone(zone)) + ", " + timeFormat.text(event.start, zone)),
                    AppType.label, color = Tokens.dimText,
                )
                beforeStart?.let { AppText(stringResource(R.string.alarm_at_time, timeFormat.text(it, zone)), AppType.body) }
            } else {
                TimeChoiceCard(
                    title = stringResource(R.string.alarm_at_time, timeFormat.text(atInstant, zone)),
                    description = dateFormat.format(atDate),
                    onClick = { pick(atInstant.atZone(zone).toLocalTime()) { pickedAt = onDate(atDate, it, zone) } },
                )
            }
        }
        SaveButton(canSave) {
            val rule = when {
                event.allDay -> EventTiming.At(allDayInstant)
                byMinutes -> minutesValue?.takeIf { it in CUSTOM_LEAST..CUSTOM_MOST }?.let { EventTiming.BeforeStart(it) }
                else -> EventTiming.At(atInstant)
            }
            if (rule != null) onSave(rule)
        }
    }
}

private fun onDate(date: LocalDate, time: LocalTime, zone: ZoneId): Instant =
    LocalDateTime.of(date, time).atZone(zone).toInstant()

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionRow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}

/** One of a set of mutually exclusive choices; selected fills in and reports itself as selected to accessibility. */
@Composable
private fun OptionChip(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(Tokens.pillShape)
            .background(if (selected) Tokens.dot else Tokens.card)
            .testTag(tag)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        AppText(label, AppType.label, color = if (selected) Tokens.onFill else Tokens.text)
    }
}

/** The chosen time, with its date; a tap asks for another through the platform picker. */
@Composable
private fun TimeChoiceCard(title: String, description: String, onClick: () -> Unit) {
    SheetCard(
        icon = { AlarmGlyph() }, title = title, description = description,
        onClick = onClick, modifier = Modifier.testTag("alarm-time"),
    )
}

@Composable
private fun CustomMinutesField(text: String, onChange: (String) -> Unit) {
    Column {
        AppText(stringResource(R.string.alarm_custom_minutes), AppType.label, color = Tokens.dimText)
        Box(Modifier.fillMaxWidth().background(Tokens.card, Tokens.cardShape).padding(horizontal = 20.dp, vertical = 14.dp)) {
            BasicTextField(
                value = text,
                onValueChange = { onChange(it.filter(Char::isDigit).take(CUSTOM_DIGITS)) },
                singleLine = true,
                textStyle = AppType.body.copy(color = Tokens.text),
                cursorBrush = SolidColor(Tokens.text),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().testTag("alarm-custom"),
            )
        }
    }
}

/** The save pill, dimmed and inert until the chosen time can still ring. */
@Composable
private fun SaveButton(enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().testTag("alarm-save").alpha(if (enabled) 1f else 0.4f)
            .background(Tokens.text, Tokens.pillShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) { AppText(stringResource(R.string.alarm_save), AppType.body, color = Tokens.onFill) }
}

/** The line icon for one of the other items, the same size and weight as the alarm's. */
@Composable
internal fun ItemGlyph(icon: EventMenuIcon) {
    val base = Modifier.size(20.dp)
    when (icon) {
        EventMenuIcon.TASK -> Box(base.checkGlyph(Tokens.text, 1.6.dp))
        EventMenuIcon.LINK -> Box(base.linkGlyph(Tokens.text, 1.6.dp))
        EventMenuIcon.MEMO -> Canvas(base) {
            val w = 1.6.dp.toPx()
            drawRoundRect(
                Tokens.text, Offset(size.width * 0.15f, 0f), Size(size.width * 0.7f, size.height),
                CornerRadius(w * 1.5f), Stroke(w),
            )
            for (y in listOf(0.3f, 0.5f, 0.7f)) {
                drawLine(Tokens.text, Offset(size.width * 0.32f, size.height * y), Offset(size.width * 0.68f, size.height * y), w)
            }
        }
        EventMenuIcon.MAP -> Canvas(base) {
            val w = 1.6.dp.toPx()
            val r = size.width * 0.3f
            val c = Offset(size.width / 2, r + w)
            drawCircle(Tokens.text, radius = r, center = c, style = Stroke(w))
            val tip = Offset(c.x, size.height)
            drawLine(Tokens.text, Offset(c.x - r * 0.7f, c.y + r * 0.7f), tip, w)
            drawLine(Tokens.text, Offset(c.x + r * 0.7f, c.y + r * 0.7f), tip, w)
        }
        // An eye with a slash through it.
        EventMenuIcon.HIDE -> Canvas(base) {
            val w = 1.6.dp.toPx()
            drawOval(
                Tokens.text, Offset(w, size.height * 0.28f), Size(size.width - w * 2, size.height * 0.44f), style = Stroke(w),
            )
            drawCircle(Tokens.text, radius = size.width * 0.1f, center = center)
            drawLine(Tokens.text, Offset(size.width * 0.15f, size.height * 0.85f), Offset(size.width * 0.85f, size.height * 0.15f), w)
        }
        // A page with its binding rings and a header rule.
        EventMenuIcon.CALENDAR -> Canvas(base) {
            val w = 1.6.dp.toPx()
            drawRoundRect(
                Tokens.text, Offset(w, size.height * 0.15f), Size(size.width - w * 2, size.height * 0.8f),
                CornerRadius(w * 1.5f), Stroke(w),
            )
            drawLine(Tokens.text, Offset(w, size.height * 0.4f), Offset(size.width - w, size.height * 0.4f), w)
            for (x in listOf(0.32f, 0.68f)) {
                drawLine(Tokens.text, Offset(size.width * x, 0f), Offset(size.width * x, size.height * 0.25f), w)
            }
        }
        // Three joined dots.
        EventMenuIcon.SHARE -> Canvas(base) {
            val w = 1.6.dp.toPx()
            val r = size.width * 0.14f
            val from = Offset(r + w, size.height / 2)
            val up = Offset(size.width - r - w, r + w / 2)
            val down = Offset(size.width - r - w, size.height - r - w / 2)
            drawLine(Tokens.text, from, up, w)
            drawLine(Tokens.text, from, down, w)
            for (dot in listOf(from, up, down)) drawCircle(Tokens.text, radius = r, center = dot)
        }
    }
}

/** A small alarm clock, drawn like the agenda's mark. */
@Composable
internal fun AlarmGlyph(color: Color = Tokens.text) {
    Canvas(Modifier.size(20.dp)) {
        val w = 1.6.dp.toPx()
        val r = size.minDimension / 2 - w * 2
        val c = center
        drawCircle(color, radius = r, center = c, style = Stroke(w))
        drawLine(color, c, Offset(c.x, c.y - r * 0.55f), w)
        drawLine(color, c, Offset(c.x + r * 0.45f, c.y), w)
        // The two bells, as short strokes either side of the top.
        drawLine(color, Offset(r * 0.25f, 0f), Offset(r * 0.75f, r * 0.45f), w)
        drawLine(color, Offset(size.width - r * 0.25f, 0f), Offset(size.width - r * 0.75f, r * 0.45f), w)
    }
}

/** The platform's own time dialog, themed like the rest of the launcher; tests pass their own. */
@Composable
private fun rememberPlatformTimePicker(): (LocalTime, (LocalTime) -> Unit) -> Unit {
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    return remember(context, is24Hour) {
        { initial: LocalTime, onPicked: (LocalTime) -> Unit ->
            TimePickerDialog(
                context,
                android.R.style.Theme_Material_Dialog,
                { _, hour, minute -> onPicked(LocalTime.of(hour, minute)) },
                initial.hour,
                initial.minute,
                is24Hour,
            ).show()
        }
    }
}

private fun DateTimeFormatter.text(at: Instant, zone: ZoneId): String =
    format(at.atZone(zone)).replace('\u202f', ' ').replace('\u00a0', ' ')
