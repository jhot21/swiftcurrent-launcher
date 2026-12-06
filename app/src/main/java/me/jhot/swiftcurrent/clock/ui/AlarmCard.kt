package me.jhot.swiftcurrent.clock.ui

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

/** The days in week order from [weekStart], by short name; "every day" is the caller's. */
fun daysText(days: Set<DayOfWeek>, weekStart: DayOfWeek, locale: Locale): String =
    (0L until 7L).map { weekStart.plus(it) }.filter { it in days }
        .joinToString(" ") { it.getDisplayName(TextStyle.SHORT, locale) }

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
}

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
