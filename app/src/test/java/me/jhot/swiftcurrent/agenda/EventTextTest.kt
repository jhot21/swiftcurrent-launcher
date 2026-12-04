package me.jhot.swiftcurrent.agenda

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class EventTextTest {
    private val zone = ZoneId.of("America/Denver")
    private val us = Locale.US

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Instant =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, zone).toInstant()

    private fun event(title: String?, start: Instant, end: Instant, allDay: Boolean = false, location: String? = null) =
        AgendaEvent(title, start, end, allDay, location, 0xFF3366, 1)

    private val timed = event("Holiday gathering", at(2026, 12, 12, 18), at(2026, 12, 12, 21), location = "123 Main St")
    private val oneDayAllDay = event("Holiday gathering", at(2026, 12, 12, 0), at(2026, 12, 13, 0), allDay = true)
    private val twoDayAllDay = event("Holiday gathering", at(2026, 12, 12, 0), at(2026, 12, 14, 0), allDay = true)
    private val overnight = event("Holiday gathering", at(2026, 12, 12, 18), at(2026, 12, 13, 9))
    private val toMidnight = event("Holiday gathering", at(2026, 12, 12, 18), at(2026, 12, 13, 0))

    @Test
    fun plain_text_that_looks_like_html_but_is_not_known_html_passes_through() {
        assertEquals("Bring chips\nand <https://x.example>", EventText.plain("Bring chips\nand <https://x.example>"))
    }

    @Test
    fun an_html_link_becomes_its_text_and_url() {
        assertEquals(
            "Bring chips\nJoin (https://zoom.us/j/1)",
            EventText.plain("""<p>Bring chips</p><a href="https://zoom.us/j/1">Join</a>"""),
        )
    }

    @Test
    fun newlines_survive_when_the_only_html_is_inline() {
        assertEquals(
            "Bring chips\nand dip\nJoin (https://zoom.us/j/1)",
            EventText.plain("Bring chips\nand dip\n<a href=\"https://zoom.us/j/1\">Join</a>"),
        )
    }

    @Test
    fun an_address_in_angle_brackets_is_not_a_tag() {
        val text = "From: Ann <a.smith@example.com>, <b@example.com>\nBring chips"
        assertEquals(text, EventText.plain(text))
    }

    @Test
    fun formatting_and_table_tags_are_not_shown_raw() {
        assertEquals("Bring chips", EventText.plain("<strong>Bring</strong> <em>chips</em>"))
        assertEquals("Bring chips", EventText.plain("<font color=\"red\">Bring chips</font>"))
        assertEquals("Bring chips", EventText.plain("<table><tr><td>Bring chips</td></tr></table>").trim())
    }

    @Test
    fun a_null_description_is_empty() {
        assertEquals("", EventText.plain(null))
    }

    @Test
    fun a_link_whose_text_is_its_url_is_not_repeated() {
        assertEquals("https://zoom.us/j/1", EventText.plain("""<a href="https://zoom.us/j/1">https://zoom.us/j/1</a>"""))
    }

    @Test
    fun html_breaks_collapse_to_at_most_two_newlines() {
        assertEquals("a\n\nb", EventText.plain("<br><p>a</p><br><br><br><p>b</p><br>"))
    }

    @Test
    fun a_timed_event_shows_its_date_then_its_time_range() {
        assertEquals("Sat, Dec 12, 2026 · 6:00 PM–9:00 PM", EventText.whenLine(timed, zone, us))
    }

    @Test
    fun an_all_day_event_shows_the_date_alone() {
        assertEquals("Sat, Dec 12, 2026", EventText.whenLine(oneDayAllDay, zone, us))
    }

    @Test
    fun an_all_day_event_spans_its_exclusive_end_date() {
        assertEquals("Sat, Dec 12, 2026 – Sun, Dec 13, 2026", EventText.whenLine(twoDayAllDay, zone, us))
    }

    @Test
    fun an_event_across_dates_shows_both_dates_and_times() {
        assertEquals(
            "Sat, Dec 12, 2026 6:00 PM – Sun, Dec 13, 2026 9:00 AM",
            EventText.whenLine(overnight, zone, us),
        )
    }

    @Test
    fun an_event_ending_at_midnight_is_not_overnight() {
        assertEquals("Sat, Dec 12, 2026 · 6:00 PM–12:00 AM", EventText.whenLine(toMidnight, zone, us))
    }

    @Test
    fun details_lists_title_when_location_and_description() {
        assertEquals(
            "Holiday gathering\nSat, Dec 12, 2026 · 6:00 PM–9:00 PM\n123 Main St\n\nBring a side dish.",
            EventText.details(timed, "Holiday gathering", "Bring a side dish.", zone, us),
        )
    }

    @Test
    fun details_omits_missing_location_and_description() {
        assertEquals(
            "Holiday gathering\nSat, Dec 12, 2026",
            EventText.details(oneDayAllDay, "Holiday gathering", null, zone, us),
        )
    }
}
