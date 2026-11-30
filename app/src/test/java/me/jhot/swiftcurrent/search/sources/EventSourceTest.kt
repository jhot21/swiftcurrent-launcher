package me.jhot.swiftcurrent.search.sources

import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.AgendaFormatter
import me.jhot.swiftcurrent.agenda.CalendarInfo
import me.jhot.swiftcurrent.agenda.CalendarRepository
import me.jhot.swiftcurrent.agenda.EnglishAgendaStrings
import me.jhot.swiftcurrent.agenda.EventOccurrence
import me.jhot.swiftcurrent.agenda.EventSnapshot
import me.jhot.swiftcurrent.agenda.LocationIntentSpec
import me.jhot.swiftcurrent.search.Kind
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.search.LazyIndex
import me.jhot.swiftcurrent.search.Ranking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class EventSourceTest {
    private val denver = ZoneId.of("America/Denver")
    private val now = Instant.parse("2026-11-08T12:00:00Z")

    private fun h(hours: Long) = now.plusSeconds(hours * 3600)

    private class Repo(var rows: List<EventOccurrence> = emptyList()) : CalendarRepository {
        var reads = 0
        override fun load(now: Instant, days: Int, enabled: Set<Long>?) = throw UnsupportedOperationException()
        override fun calendars(): List<CalendarInfo> = emptyList()
        override fun occurrences(now: Instant, days: Int, enabled: Set<Long>?): List<EventOccurrence> {
            reads++
            return rows.filter { enabled == null || it.event.calendarId in enabled }
        }
    }

    private class Actions : EventActions {
        val opened = mutableListOf<Long>()
        val launched = mutableListOf<LocationIntentSpec>()
        override fun open(event: AgendaEvent): LaunchOutcome {
            opened += event.eventId
            return LaunchOutcome.Launched
        }
        override fun launch(spec: LocationIntentSpec): LaunchOutcome {
            launched += spec
            return LaunchOutcome.Launched
        }
    }

    private fun occ(
        id: Long,
        title: String?,
        startH: Long = 48,
        calendar: Long = 1,
        calendarName: String = "Personal",
        location: String? = null,
        recurring: Boolean = false,
        allDay: Boolean = false,
    ) = EventOccurrence(
        AgendaEvent(title, h(startH), h(startH + 1), allDay, location, 0, calendar, id),
        calendarName, id, recurring, declined = false, cancelled = false,
    )

    private val repo = Repo()
    private val actions = Actions()
    private var granted = true
    private var enabled: Set<Long>? = null

    private fun index() = LazyIndex({ EventSnapshot(now, repo.occurrences(now, 365, null), granted = true) }, { 0L })

    private fun source(index: LazyIndex<EventSnapshot> = index(), clock: () -> Instant = { now }) = EventSource(
        index::get, { granted }, { enabled }, clock, { denver }, AgendaFormatter(EnglishAgendaStrings, Locale.US), actions,
    )

    private fun find(query: String, s: EventSource = source()) =
        Ranking.order(query, runBlocking { s.search(query) })

    @Test
    fun finds_an_event_by_title_and_opens_it_in_the_calendar() {
        repo.rows = listOf(occ(7, "Dentist", startH = 24))
        val r = find("dentist").single()
        assertEquals("Dentist", r.label)
        assertEquals(Kind.Event, r.kind)
        assertEquals("event:7", r.id)
        assertEquals("Personal", r.prefix)
        r.primary.perform()
        assertEquals(listOf(7L), actions.opened)
    }

    @Test
    fun detail_is_the_date_and_time_apart_from_the_calendar_and_marks_recurrence() {
        repo.rows = listOf(occ(1, "Standup", startH = 24, recurring = true), occ(2, "Trip", startH = 72, allDay = true))
        val s = source()
        val standup = find("standup", s).single()
        // 12:00 UTC is 05:00 in Denver, so 24h later is tomorrow at the same hour.
        assertEquals("Personal", standup.prefix)
        assertEquals("Tomorrow · 5:00 AM", standup.detail)
        assertTrue(standup.recurring)
        val trip = find("trip", s).single()
        assertEquals("Wed, Nov 11", trip.detail)
        assertFalse(trip.recurring)
    }

    @Test
    fun does_not_match_on_the_calendar_name() {
        repo.rows = listOf(occ(1, "Standup", calendarName = "Dentist office"))
        assertTrue(find("dentist").isEmpty())
    }

    @Test
    fun blank_title_events_are_not_searchable() {
        repo.rows = listOf(occ(1, null), occ(2, "  "), occ(3, "Lunch"))
        assertEquals(listOf("Lunch"), find("l").map { it.label })
        assertTrue(find(" ").isEmpty())
    }

    // The five that are listed are chosen after ranking, by the engine, so a picked event is not lost here.
    @Test
    fun returns_every_match_up_to_a_safety_cap_soonest_first() {
        repo.rows = (1L..8L).map { occ(it, "Dentist", startH = 100 - it) }
        assertEquals((8L downTo 1L).map { "event:$it" }, find("dentist").map { it.id })
        repo.rows = (1L..60L).map { occ(it, "Dentist", startH = it) }
        assertEquals((1L..50L).map { "event:$it" }, find("dentist").map { it.id })
    }

    @Test
    fun same_name_events_are_soonest_first() {
        repo.rows = listOf(occ(1, "Dinner", startH = 90), occ(2, "Dinner", startH = 30), occ(3, "Dinner", startH = 60))
        assertEquals(listOf("event:2", "event:3", "event:1"), find("dinner").map { it.id })
    }

    @Test
    fun results_carry_their_start_so_ranking_can_order_by_date() {
        repo.rows = listOf(occ(1, "Dinner", startH = 30))
        assertEquals(h(30).toEpochMilli(), find("dinner").single().startMillis)
    }

    @Test
    fun word_start_matches_are_ordered_by_date_whatever_the_word_order() {
        // Title-first and name-first wordings are equals, so late "Dentist ..." events do not go above sooner "... Dentist" ones.
        repo.rows = (1L..5L).map { occ(it, "Dentist Alex", startH = 200 + it) } +
            (6L..8L).map { occ(it, "Jordan Dentist", startH = it) }
        assertEquals(
            listOf("event:6", "event:7", "event:8", "event:1", "event:2", "event:3", "event:4", "event:5"),
            find("dentist").map { it.id },
        )
    }

    @Test
    fun location_becomes_a_single_line_secondary_action_that_performs_the_location_specs() {
        repo.rows = listOf(occ(1, "Dinner", location = "Osteria Rosa\n120 Main St"))
        val r = find("dinner").single()
        val action = r.secondary.single()
        assertEquals("Osteria Rosa 120 Main St", action.label)
        assertEquals(LaunchOutcome.Launched, action.perform())
        assertEquals("geo:0,0?q=Osteria%20Rosa%20120%20Main%20St", actions.launched.single().uri)
    }

    @Test
    fun no_location_means_no_secondary_action() {
        repo.rows = listOf(occ(1, "Dentist"), occ(2, "Lunch", location = "  "))
        assertTrue(find("dentist").single().secondary.isEmpty())
        assertTrue(find("lunch").single().secondary.isEmpty())
    }

    @Test
    fun a_calendar_left_out_of_the_selection_is_not_searched() {
        repo.rows = listOf(occ(1, "Dentist", calendar = 1), occ(2, "Dentist visit", calendar = 2))
        enabled = setOf(2L)
        assertEquals(listOf("Dentist visit"), find("dentist").map { it.label })
        enabled = emptySet()
        assertTrue(find("dentist").isEmpty())
    }

    @Test
    fun a_selection_change_applies_to_an_already_loaded_cache() {
        repo.rows = listOf(occ(1, "Dentist", calendar = 1))
        val s = source()
        assertEquals(1, find("dentist", s).size)
        enabled = setOf(2L)
        assertTrue(find("dentist", s).isEmpty())
    }

    @Test
    fun nothing_without_permission() {
        repo.rows = listOf(occ(1, "Dentist"))
        granted = false
        assertTrue(find("dentist").isEmpty())
        assertEquals(0, repo.reads)
    }

    @Test
    fun events_that_have_ended_since_the_load_drop_out() {
        repo.rows = listOf(occ(1, "Dentist", startH = 1))
        var clock = now
        val s = source(clock = { clock })
        assertEquals(1, find("dentist", s).size)
        clock = h(3)
        assertTrue(find("dentist", s).isEmpty())
    }

    @Test
    fun a_series_whose_shown_occurrence_ends_moves_to_its_next_without_another_read() {
        repo.rows = listOf(occ(1, "Standup", startH = 1), occ(1, "Standup", startH = 25))
        var clock = now
        val s = source(clock = { clock })
        assertEquals(h(1).toEpochMilli(), find("standup", s).single().startMillis)
        clock = h(3)
        assertEquals(h(25).toEpochMilli(), find("standup", s).single().startMillis)
        assertEquals(1, repo.reads)
    }

    @Test
    fun rows_are_built_once_per_snapshot_and_day() {
        repo.rows = listOf(occ(1, "Dentist", startH = 72))
        var clock = now
        val index = index()
        val s = source(index, { clock })
        val row = find("dentist", s).single()
        clock = h(1)
        assertTrue(row === find("dentist", s).single())
        // "In 3 days" is a day out of date tomorrow.
        clock = h(24)
        val tomorrow = find("dentist", s).single()
        assertFalse(row === tomorrow)
        index.invalidate()
        assertFalse(tomorrow === find("dentist", s).single())
        assertEquals(2, repo.reads)
    }

    @Test
    fun an_event_is_found_by_its_location_whatever_the_accents() {
        repo.rows = listOf(occ(1, "Dinner", location = "Caf\u00e9 Rosa\n120 Main St"), occ(2, "Standup"))
        assertEquals(listOf("event:1"), find("cafe").map { it.id })
        assertEquals(listOf("event:1"), find("main st").map { it.id })
    }

    @Test
    fun title_matches_come_before_location_matches_whatever_the_dates() {
        repo.rows = listOf(occ(1, "Lunch", startH = 1, location = "Dentist Row"), occ(2, "Dentist", startH = 90))
        assertEquals(listOf("event:2", "event:1"), runBlocking { source().search("dentist") }.map { it.id })
    }
}
