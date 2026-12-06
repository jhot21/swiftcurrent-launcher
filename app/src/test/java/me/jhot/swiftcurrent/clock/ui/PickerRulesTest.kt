package me.jhot.swiftcurrent.clock.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale

class PickerRulesTest {
    private val today = LocalDate.of(2026, 12, 7)

    @Test
    fun dates_goToUtcMidnightsAndBack() {
        assertEquals(1796601600000L, utcMillis(today))
        assertEquals(today, utcDate(utcMillis(today)))
        // The pickers hand back any instant of the day, not only its midnight.
        assertEquals(today, utcDate(utcMillis(today) + 23 * 3_600_000L))
    }

    @Test
    fun fromDay_refusesEveryDayBeforeIt() {
        val dates = fromDay(today)
        assertFalse(dates.isSelectableDate(utcMillis(today.minusDays(1))))
        assertTrue(dates.isSelectableDate(utcMillis(today)))
        assertTrue(dates.isSelectableDate(utcMillis(today.plusYears(1))))
        assertFalse(dates.isSelectableYear(2025))
        assertTrue(dates.isSelectableYear(2026))
        assertTrue(dates.isSelectableYear(2027))
    }

    @Test
    fun weekStartLocale_startsWeeksOnTheSetDay_whateverTheLanguageSays() {
        assertEquals(DayOfWeek.MONDAY, WeekFields.of(weekStartLocale(Locale.US, DayOfWeek.MONDAY)).firstDayOfWeek)
        assertEquals(DayOfWeek.SUNDAY, WeekFields.of(weekStartLocale(Locale.UK, DayOfWeek.SUNDAY)).firstDayOfWeek)
        assertEquals(DayOfWeek.SATURDAY, WeekFields.of(weekStartLocale(Locale.US, DayOfWeek.SATURDAY)).firstDayOfWeek)
        // Only the week changes: the language and country stay.
        assertEquals("en-US", weekStartLocale(Locale.US, DayOfWeek.MONDAY).toLanguageTag().substringBefore("-u-"))
    }

    @Test
    fun pauseShown_isThePauseFromToday() {
        assertNull(pauseShown(null, today))
        val later = today.plusDays(2)..today.plusDays(4)
        assertEquals(later, pauseShown(later, today))
        assertEquals(today..today.plusDays(3), pauseShown(today.minusDays(2)..today.plusDays(3), today))
        assertNull(pauseShown(today.minusDays(5)..today.minusDays(1), today))
    }

    @Test
    fun pauseFrom_keepsTheStartOfAPauseUnderWay_whenTodayIsPicked() {
        val underWay = today.minusDays(2)..today.plusDays(3)
        assertEquals(today.minusDays(2)..today.plusDays(6), pauseFrom(underWay, today, today..today.plusDays(6)))
        // Any later start is a new pause.
        assertEquals(today.plusDays(1)..today.plusDays(6), pauseFrom(underWay, today, today.plusDays(1)..today.plusDays(6)))
    }

    @Test
    fun pauseFrom_takesThePick_whenNoPauseIsUnderWay() {
        assertEquals(today..today, pauseFrom(null, today, today..today))
        val later = today.plusDays(2)..today.plusDays(4)
        assertEquals(today..today.plusDays(1), pauseFrom(later, today, today..today.plusDays(1)))
    }
}
