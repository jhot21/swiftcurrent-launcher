package me.jhot.swiftcurrent.clock.ui

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Toggle
import me.jhot.swiftcurrent.ui.design.Tokens
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** How the list writes times and dates, in the phone's locale and 12 or 24 hour format. */
class AlarmFormats(
    val time: DateTimeFormatter,
    val date: DateTimeFormatter,
    val locale: Locale,
    val zone: ZoneId,
    val weekStart: DayOfWeek = DayOfWeek.SUNDAY,
)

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
    is Day.On -> stringResource(R.string.alarm_scheduled_for, formats.date.format(day.date))
    is Day.Event -> stringResource(R.string.alarm_event_before, day.title, day.minutes)
    is Day.EventAt -> day.title
    Day.NotScheduled -> stringResource(R.string.alarm_not_scheduled)
    is Day.Resume -> stringResource(
        R.string.alarm_resume_on,
        if (day.withinAWeek) day.date.dayOfWeek.getDisplayName(TextStyle.FULL, formats.locale) else formats.date.format(day.date),
    )
}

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

/** One alarm: days or date and name, the time, and its switch. A tap opens the editor. Plain until restyled to Clock. */
@Composable
fun AlarmCardView(card: AlarmCard, formats: AlarmFormats, onToggle: (Boolean) -> Unit, onOpen: () -> Unit) {
    val id = card.alarm.id
    val time = formats.time.format(card.time)
    Row(
        Modifier.fillMaxWidth().testTag("alarm-card-$id")
            .background(Tokens.card, Tokens.cardShape)
            .clickable(onClick = onOpen)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).alpha(if (card.on) 1f else DIMMED)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                AppText(dayText(card.day, formats), AppType.label, Modifier.testTag("alarm-day-$id"))
                if (card.alarm.label.isNotBlank() && card.day !is Day.Event && card.day !is Day.EventAt) {
                    AppText(card.alarm.label, AppType.label, Modifier.testTag("alarm-name-$id"), color = Tokens.dimText)
                }
            }
            AppText(time, AppType.title, Modifier.testTag("alarm-time-$id"))
            val until = card.snoozedUntil
            if (until != null) {
                AppText(
                    stringResource(R.string.alarm_snoozing_until, formats.time.format(until.atZone(formats.zone))),
                    AppType.label,
                    color = Tokens.dimText,
                )
            }
        }
        Toggle(card.on, stringResource(R.string.alarm_switch, time), "alarm-switch-$id", onToggle)
    }
}

private const val DIMMED = 0.5f
