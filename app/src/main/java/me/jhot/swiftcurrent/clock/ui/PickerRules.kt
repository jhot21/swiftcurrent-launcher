package me.jhot.swiftcurrent.clock.ui

import androidx.compose.material3.SelectableDates
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/** The Material date pickers count days as UTC midnights in milliseconds. */
internal fun utcMillis(date: LocalDate): Long = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

internal fun utcDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

/** Days from [earliest] on: what the presenter accepts for a scheduled date or a pause. */
internal fun fromDay(earliest: LocalDate): SelectableDates = object : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long) = utcDate(utcTimeMillis) >= earliest

    override fun isSelectableYear(year: Int) = year >= earliest.year
}

/**
 * [locale] with its weeks starting on [weekStart]. Material's date pickers take the first day of the week from the
 * locale alone, so the settings' choice travels as the Unicode "fw" keyword.
 */
internal fun weekStartLocale(locale: Locale, weekStart: DayOfWeek): Locale =
    Locale.Builder().setLocale(locale).setUnicodeLocaleKeyword("fw", weekStart.name.take(3).lowercase(Locale.ROOT)).build()

/**
 * What the pause range dialog starts with. A pause under way has a start the dialog no longer offers, so it shows from
 * [today]; one that is over shows nothing.
 */
internal fun pauseShown(paused: ClosedRange<LocalDate>?, today: LocalDate): ClosedRange<LocalDate>? = when {
    paused == null || paused.endInclusive < today -> null
    paused.start < today -> today..paused.endInclusive
    else -> paused
}

/** The pause a pick makes: [today] as the start of a pause under way keeps that pause's own start. */
internal fun pauseFrom(paused: ClosedRange<LocalDate>?, today: LocalDate, picked: ClosedRange<LocalDate>): ClosedRange<LocalDate> =
    if (paused != null && paused.start < today && picked.start == today) paused.start..picked.endInclusive else picked
