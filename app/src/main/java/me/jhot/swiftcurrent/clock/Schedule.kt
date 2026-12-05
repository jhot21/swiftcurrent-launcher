package me.jhot.swiftcurrent.clock

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

object Schedule {
    /** The next time the clock reads [time]: today if still ahead, else tomorrow. */
    fun oneOff(time: LocalTime, now: Instant, zone: ZoneId): Rule.Once {
        val today = now.atZone(zone).toLocalDate()
        val date = if (instantOf(today, time, zone) > now) today else today.plusDays(1)
        return Rule.Once(time, date)
    }

    /** The first ring strictly after [after], or null if the rule never rings again. */
    fun nextRing(rule: Rule, after: Instant, zone: ZoneId): Instant? = when (rule) {
        is Rule.Once -> instantOf(rule.date, rule.time, zone).takeIf { it > after }
        is Rule.Weekly -> nextWeekly(rule, after, zone)
        is Rule.EventOffset ->
            rule.event.start.minus(rule.minutes.toLong(), ChronoUnit.MINUTES)
                .truncatedTo(ChronoUnit.MINUTES)
                .takeIf { it > after }
        is Rule.EventFixed -> rule.at.takeIf { it > after }
    }

    /** A weekly rule on [days], or a one-off when there are none. */
    fun weeklyOrOnce(time: LocalTime, days: Set<DayOfWeek>, now: Instant, zone: ZoneId): Rule =
        if (days.isEmpty()) oneOff(time, now, zone) else Rule.Weekly(time, days)

    private fun nextWeekly(rule: Rule.Weekly, after: Instant, zone: ZoneId): Instant? {
        if (rule.days.isEmpty()) return null
        // A day early, because a time skipped by DST at midnight lands on the following date.
        var date = after.atZone(zone).toLocalDate().minusDays(1)
        while (true) {
            val pause = rule.pause
            if (pause != null && date in pause) {
                date = pause.endInclusive.plusDays(1)
                continue
            }
            if (date.dayOfWeek in rule.days) {
                val ring = instantOf(date, rule.time, zone)
                if (ring > after) return ring
            }
            date = date.plusDays(1)
        }
    }

    // atZone moves a time skipped by DST forward by the gap and takes the earlier offset of a repeated one.
    private fun instantOf(date: LocalDate, time: LocalTime, zone: ZoneId): Instant =
        date.atTime(time).atZone(zone).toInstant()
}
