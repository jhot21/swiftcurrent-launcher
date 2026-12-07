package me.jhot.swiftcurrent.clock.ui

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * How the list writes times and dates, in the phone's locale and 12 or 24 hour format. [digits] and [meridiem] split a
 * time as Clock draws it ("7:00" large, "AM" small); [meridiem] is null in 24-hour format.
 */
class AlarmFormats(
    val time: DateTimeFormatter,
    val date: DateTimeFormatter,
    val locale: Locale,
    val zone: ZoneId,
    val weekStart: DayOfWeek = DayOfWeek.SUNDAY,
    val digits: DateTimeFormatter = time,
    val meridiem: DateTimeFormatter? = null,
    /** "Sun 1:58 AM": a snooze's end. */
    val dayAndTime: DateTimeFormatter = time,
    /** "December 15": a card's date, as Clock writes it there; the editor keeps [date]. */
    val monthDay: DateTimeFormatter = date,
) {
    fun timeParts(time: LocalTime): Pair<String, String?> = digits.format(time) to meridiem?.format(time)

    fun dayTime(at: Instant): String = dayAndTime.format(at.atZone(zone))

    fun withWeekStart(start: DayOfWeek) =
        AlarmFormats(time, date, locale, zone, start, digits, meridiem, dayAndTime, monthDay)
}

/**
 * The days in week order from [weekStart], by short name, three or more days in a row as a range ("Mon-Fri"), as Clock
 * writes them; "every day" is the caller's.
 */
fun daysText(days: Set<DayOfWeek>, weekStart: DayOfWeek, locale: Locale): String {
    val week = (0L until 7L).map { weekStart.plus(it) }
    val runs = mutableListOf<MutableList<DayOfWeek>>()
    for ((i, day) in week.withIndex()) {
        if (day !in days) continue
        if (i > 0 && week[i - 1] in days) runs.last() += day else runs += mutableListOf(day)
    }
    fun name(day: DayOfWeek) = day.getDisplayName(TextStyle.SHORT, locale)
    return runs.joinToString(" ") { run ->
        if (run.size >= RANGE_MIN) "${name(run.first())}-${name(run.last())}" else run.joinToString(" ", transform = ::name)
    }
}

private const val RANGE_MIN = 3

@Composable
fun dayText(day: Day, formats: AlarmFormats): String = when (day) {
    is Day.Weekly ->
        if (day.days.size == 7) stringResource(R.string.alarm_every_day) else daysText(day.days, formats.weekStart, formats.locale)
    Day.Today -> stringResource(R.string.alarm_today)
    Day.Tomorrow -> stringResource(R.string.alarm_tomorrow)
    is Day.On -> stringResource(R.string.alarm_scheduled_for, formats.monthDay.format(day.date))
    // An event alarm leads with its date, the way a scheduled one does; the title and offset follow as its name.
    is Day.Event -> eventDayText(day.on, formats)
    is Day.EventAt -> eventDayText(day.on, formats)
    Day.NotScheduled -> stringResource(R.string.alarm_not_scheduled)
    is Day.Resume -> stringResource(
        R.string.alarm_resume_on,
        if (day.withinAWeek) day.date.dayOfWeek.getDisplayName(TextStyle.FULL, formats.locale) else formats.monthDay.format(day.date),
    )
}

/** Just the date, without a scheduled alarm's "Scheduled for". */
@Composable
private fun eventDayText(on: Day, formats: AlarmFormats): String =
    if (on is Day.On) formats.monthDay.format(on.date) else dayText(on, formats)

/**
 * "Alarm set for 5 hours and 21 minutes from now.", as Clock words it. A part of a minute counts as a whole one, so it
 * never says less time than is left.
 */
fun alarmSetText(res: Resources, now: Instant, ringsAt: Instant): String {
    val left = Duration.between(now, ringsAt)
    if (left <= Duration.ZERO) return res.getString(R.string.alarm_set_soon)
    val minutes = left.plusMinutes(1).minusNanos(1).toMinutes()
    val parts = listOfNotNull(
        (minutes / MINUTES_A_DAY).toInt().takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.alarm_set_days, it, it) },
        (minutes / 60 % 24).toInt().takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.alarm_set_hours, it, it) },
        (minutes % 60).toInt().takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.alarm_set_minutes, it, it) },
    )
    return when (parts.size) {
        1 -> res.getString(R.string.alarm_set_1, parts[0])
        2 -> res.getString(R.string.alarm_set_2, parts[0], parts[1])
        else -> res.getString(R.string.alarm_set_3, parts[0], parts[1], parts[2])
    }
}

private const val MINUTES_A_DAY = 24 * 60L

/**
 * One alarm as Clock draws it: a large rounded card, lighter when on, with the days (or date) and a status on the right
 * (snoozing until when, or Dismiss within the upcoming notice's lead), the name on a line of its own, and the time and
 * switch below. A tap opens the editor.
 */
@Composable
fun AlarmCardView(card: AlarmCard, formats: AlarmFormats, onToggle: (Boolean) -> Unit, onOpen: () -> Unit, onDismiss: () -> Unit = {}) {
    val id = card.alarm.id
    val text = if (card.on) AlarmLook.textOn else AlarmLook.textOff
    Column(
        Modifier.fillMaxWidth().heightIn(min = AlarmLook.cardHeight).testTag("alarm-card-$id")
            .clip(AlarmLook.cardShape)
            // Clock swaps the card's colour at once when it is switched (NOTES: no cross-fade).
            .background(if (card.on) AlarmLook.cardOn else AlarmLook.cardOff)
            .clickable(onClick = onOpen)
            // 10dp of Clock's 32dp top and its 12dp gap below sit inside the header, so the text sits where Clock's
            // does.
            .padding(start = AlarmLook.cardInset, end = 20.dp, top = 22.dp, bottom = 15.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // The header: the icon, day and status on one line, then the name on a line of its own. The two lines are 24dp
        // each, so they fit the 48dp block and the card keeps Clock's height; Dismiss keeps its finger's touch from
        // the touch target Compose grows around it, which takes no layout room.
        Column(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // What kind of alarm it is, before the text: a paused weekly one shows its pause, other weekly ones a
                // repeat mark, event ones a calendar. A one-off carries none.
                val mark: (DrawScope.(Color) -> Unit)? = when {
                    card.day is Day.Resume -> { c -> alarmClock(c, check = true) }
                    card.alarm.rule is Rule.Weekly -> { c -> repeatArrows(c) }
                    card.alarm.rule is Rule.EventOffset || card.alarm.rule is Rule.EventFixed -> { c -> calendarEvent(c) }
                    else -> null
                }
                if (mark != null) {
                    val tag = if (card.alarm.rule is Rule.Weekly) "alarm-repeats-$id" else "alarm-event-$id"
                    Box(Modifier.testTag(if (card.day is Day.Resume) "alarm-paused-$id" else tag)) { AlarmIcon(text, draw = mark) }
                    Spacer(Modifier.width(8.dp))
                }
                // Large font sizes wrap the day and the status onto a second line rather than cut them.
                AppText(dayText(card.day, formats), AppType.row, Modifier.testTag("alarm-day-$id"), color = text, maxLines = 2)
                // Unweighted, the status is measured with what the day leaves, so it wraps only when it must.
                Spacer(Modifier.weight(1f).widthIn(min = 16.dp))
                when {
                    card.snoozedUntil != null -> AppText(
                        stringResource(R.string.alarm_snoozing_until, formats.dayTime(card.snoozedUntil)),
                        AppType.rowStrong, Modifier.testTag("alarm-status-$id"), color = text, maxLines = 2,
                        textAlign = TextAlign.End,
                    )
                    card.upcoming != null -> AppText(
                        stringResource(R.string.alarm_dismiss),
                        AppType.rowStrong,
                        Modifier.testTag("alarm-dismiss-$id").clickable(role = Role.Button, onClick = onDismiss),
                        color = text,
                    )
                }
            }
            // An event alarm's title gives way to the ellipsis, not the "10 min before" after it: the suffix is
            // measured first and the title takes the rest of the card's width.
            val name = when (val d = card.day) {
                is Day.Event -> d.title
                is Day.EventAt -> d.title
                else -> card.alarm.label
            }
            val offset = (card.day as? Day.Event)?.let { stringResource(R.string.alarm_event_offset, it.minutes) }
            if (name.isNotBlank()) {
                Row(Modifier.fillMaxWidth()) {
                    AppText(
                        // The comma closes the name, so an ellipsis on a title that does not fit takes it with the
                        // rest instead of leaving it stranded before the suffix.
                        name + if (offset != null) stringResource(R.string.alarm_event_comma) else "",
                        AppType.row, Modifier.weight(1f, fill = false).testTag("alarm-name-$id"),
                        color = if (card.on) AlarmLook.nameOn else AlarmLook.textOff, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (offset != null) {
                        Spacer(Modifier.width(4.dp))
                        AppText(
                            offset, AppType.row, Modifier.testTag("alarm-offset-$id"),
                            color = if (card.on) AlarmLook.nameOn else AlarmLook.textOff, maxLines = 1,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                AlarmTimeText(card.time, formats, if (card.on) AppType.alarmTimeOn else AppType.alarmTime, text, tag = "alarm-time-$id")
            }
            AlarmSwitch(
                on = card.on,
                label = stringResource(R.string.alarm_switch, formats.time.format(card.time)),
                tag = "alarm-switch-$id",
                thumbOn = AlarmLook.cardOn,
                trackOff = AlarmLook.row,
                onChange = onToggle,
            )
        }
    }
}
