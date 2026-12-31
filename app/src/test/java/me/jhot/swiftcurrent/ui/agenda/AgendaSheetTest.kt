package me.jhot.swiftcurrent.ui.agenda

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.agenda.AgendaDay
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class AgendaSheetTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneId.of("America/Denver")
    private fun at(d: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 11, d, h, m, 0, 0, zone).toInstant()
    private val now = at(8, 22, 23)

    private val standup = AgendaEvent("Standup", at(9, 11, 30), at(9, 12), false, null, 0x2E7D32, 1, eventId = 11)
    private val sync = AgendaEvent("Team sync", at(9, 18), at(9, 19), false, "Room 4", 0xD50000, 1, eventId = 12)
    private val dentist = AgendaEvent("Dentist", at(8, 0), at(9, 0), true, null, 0x9C27B0, 2, eventId = 13)

    private val days = listOf(
        AgendaDay(LocalDate.of(2026, 11, 8), "today", listOf(dentist)),
        AgendaDay(LocalDate.of(2026, 11, 9), "tomorrow", listOf(standup, sync)),
        AgendaDay(LocalDate.of(2026, 11, 11), null, listOf(sync.copy(title = "Dentist", location = null, eventId = 14))),
    )

    private fun show(
        days: List<AgendaDay> = this.days,
        onNewEvent: (LocalDate) -> Unit = {},
        onDismiss: () -> Unit = {},
        alarms: Map<OccurrenceKey, AlarmMark> = emptyMap(),
    ) = compose.setContent {
        AgendaSheet(days, onNewEvent, onDismiss, now, zone, alarms) { AppText("details of ${it.title}", AppType.label) }
    }

    @Test
    fun a_hint_says_events_can_be_tapped() {
        show()
        compose.onNodeWithText("Tap an event for details").assertIsDisplayed()
    }

    @Test
    fun there_is_no_hint_without_an_event_to_tap() {
        show(emptyList())
        compose.onAllNodesWithText("Tap an event for details").assertCountEquals(0)
    }

    @Test
    fun the_sheet_shows_days_events_ranges_and_how_soon_they_start() {
        show()
        compose.onNodeWithText("Your agenda").assertIsDisplayed()
        compose.onNodeWithText("today").assertIsDisplayed()
        compose.onNodeWithText("tomorrow").assertIsDisplayed()
        compose.onNodeWithText("Team sync").assertIsDisplayed()
        compose.onNodeWithText("11:30 AM–12:00 PM · in 13h").assertIsDisplayed()
        compose.onAllNodesWithText("6:00 PM\u20137:00 PM \u00b7 in 19h").assertCountEquals(2)
        // The location shows under the time.
        compose.onNodeWithText("Room 4").assertIsDisplayed()
    }

    @Test
    fun an_all_day_event_has_a_title_and_no_time_line() {
        show(listOf(days[0]))
        compose.onNodeWithText("Dentist").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("in ", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun one_new_event_button_in_the_header_reports_today() {
        val picked = mutableListOf<LocalDate>()
        show(onNewEvent = { picked += it })
        assertEquals(1, compose.onAllNodesWithTag("agenda-new-event").fetchSemanticsNodes().size)
        compose.onNodeWithTag("agenda-new-event").performClick()
        assertEquals(listOf(LocalDate.of(2026, 11, 8)), picked)
    }

    @Test
    fun the_new_event_button_is_still_there_when_the_agenda_is_empty() {
        val picked = mutableListOf<LocalDate>()
        show(emptyList(), onNewEvent = { picked += it })
        compose.onNodeWithTag("agenda-new-event").performClick()
        assertEquals(listOf(LocalDate.of(2026, 11, 8)), picked)
    }

    @Test
    fun long_pressing_the_new_event_button_shows_a_tooltip_and_does_not_add_an_event() {
        val picked = mutableListOf<LocalDate>()
        show(onNewEvent = { picked += it })
        // The button is described by its label, but the visible text only exists once the tooltip is up.
        assertEquals(0, compose.onAllNodesWithText("New event").fetchSemanticsNodes().size)
        compose.onNodeWithTag("agenda-new-event").performTouchInput { longClick() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("New event").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(emptyList<LocalDate>(), picked)
    }

    // Two weeks of busy days: 14 days of 4 events, far more than the sheet can show at once.
    private val busy = (0 until 14).map { d ->
        AgendaDay(
            LocalDate.of(2026, 11, 8).plusDays(d.toLong()), null,
            (0 until 4).map { n -> AgendaEvent("Event $d-$n", at(8 + d, 9 + n), at(8 + d, 10 + n), false, null, 0x2E7D32, 1, eventId = (d * 10 + n).toLong()) },
        )
    }

    @Test
    fun only_the_rows_that_fit_are_composed() {
        show(busy)
        compose.waitForIdle()
        val composed = compose.onAllNodesWithTag("agenda-event").fetchSemanticsNodes().size
        assertTrue("composed $composed of 56 rows", composed in 1..20)
    }

    @Test
    fun a_row_far_down_is_reached_by_scrolling_and_opens() {
        show(busy)
        compose.onNodeWithTag("agenda-sheet", useUnmergedTree = true).performScrollToNode(hasText("Event 13-3"))
        compose.onNodeWithText("Event 13-3").performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        compose.onNodeWithText("details of Event 13-3").assertIsDisplayed()
        compose.onNodeWithText("Event 13-3").assertIsDisplayed()
    }

    private fun assertWhollyInView(title: String) {
        val row = compose.onNode(hasTestTag("agenda-event") and hasText(title)).fetchSemanticsNode()
        assertEquals("$title is cut off", row.size.height.toFloat(), row.boundsInRoot.height, 1f)
    }

    // Eight events are too long for the sheet at its usual height but nearly all fit at full height, so opening takes
    // the list back to near its top and the last row would be left below the fold on closing.
    private fun openLastRow() {
        val day = busy.first().copy(events = busy.take(2).flatMap { it.events }.mapIndexed { n, e -> e.copy(title = "Event $n") })
        compose.setContent {
            AgendaSheet(listOf(day), {}, {}, now, zone) { AppText("details of ${it.title}", AppType.label, Modifier.height(100.dp)) }
        }
        compose.onNodeWithTag("agenda-sheet", useUnmergedTree = true).performScrollToNode(hasText("Event 7"))
        compose.onNodeWithText("Event 7").performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertWhollyInView("Event 7")
    }

    @Test
    fun a_row_closed_by_back_is_still_in_view_when_the_sheet_has_shrunk() {
        openLastRow()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        assertWhollyInView("Event 7")
    }

    @Test
    fun a_row_closed_by_a_tap_is_still_in_view_when_the_sheet_has_shrunk() {
        openLastRow()

        compose.onNodeWithText("Event 7").performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        assertWhollyInView("Event 7")
    }

    // The sheet shrinks and the row collapses while the list moves it; none of that may send it back up.
    @Test
    fun closing_the_last_row_moves_it_down_without_turning_back() {
        openLastRow()

        val path = framesAfterTapping("Event 7") { rowTop("Event 7") }

        assertTrue("turned back: $path", path.zipWithNext().all { (a, b) -> b >= a - 1f })
    }

    private fun showBusyWithTallDetails() = compose.setContent {
        AgendaSheet(busy, {}, {}, now, zone) { AppText("details of ${it.title}", AppType.label, Modifier.height(320.dp)) }
    }

    private fun rowTop(title: String) =
        compose.onNode(hasTestTag("agenda-event") and hasText(title)).fetchSemanticsNode().positionInRoot.y

    /** What [measure] reads on each frame after [title] is tapped. */
    private fun framesAfterTapping(title: String, measure: () -> Float): List<Float> {
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText(title).performClick()
        return List(90) {
            compose.mainClock.advanceTimeByFrame()
            measure()
        }.also { compose.mainClock.autoAdvance = true }
    }

    private fun assertGradual(what: String, path: List<Float>) {
        val ends = setOf(path.first(), path.last())
        assertTrue("$what jumped: $path", path.count { it !in ends } > 3)
    }

    @Test
    fun a_row_grows_open_and_shrinks_closed() {
        showBusyWithTallDetails()
        val height = { rowTop("Event 0-1") - rowTop("Event 0-0") }

        assertGradual("opening", framesAfterTapping("Event 0-0", height))
        compose.waitForIdle()
        assertGradual("closing", framesAfterTapping("Event 0-0", height))
    }

    // As for the weather sheet: one movement, with what collapses above never carrying the tapped row past the top.
    @Test
    fun switching_to_a_row_below_is_one_movement_to_the_top() {
        showBusyWithTallDetails()
        compose.onNodeWithText("Event 0-0").performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        val path = framesAfterTapping("Event 0-1") { rowTop("Event 0-1") }

        assertTrue("went to ${path.min()} and ended at ${path.last()}", path.min() >= path.last() - 1f)
        val moving = path.indexOfFirst { it < path.first() }
        val nearly = path.indexOfFirst { it - path.last() <= 30f }
        for (frame in moving until nearly) {
            assertTrue("stood still at ${path[frame]} on frame $frame", path[frame + 1] < path[frame])
        }
    }

    @Test
    fun a_day_that_repeats_an_event_still_lists_it_on_both_days() {
        val trip = AgendaEvent("Trip", at(8, 0), at(10, 0), true, null, 0x2E7D32, 1, eventId = 77)
        val two = listOf(
            AgendaDay(LocalDate.of(2026, 11, 8), "today", listOf(trip)),
            AgendaDay(LocalDate.of(2026, 11, 9), "tomorrow", listOf(trip)),
        )
        show(two)
        compose.onAllNodesWithText("Trip").assertCountEquals(2)
    }

    @Test
    fun two_events_with_the_same_key_on_a_day_both_show_instead_of_crashing() {
        // The provider should never repeat an id, but a lazy list throws on a repeated key, so the sheet must cope.
        val a = AgendaEvent("First", at(9, 9), at(9, 10), false, null, 0x2E7D32, 1)
        val b = AgendaEvent("Second", at(9, 11), at(9, 12), false, null, 0x2E7D32, 1)
        assertEquals(a.key, b.key)
        show(listOf(AgendaDay(LocalDate.of(2026, 11, 9), null, listOf(a, b))))
        compose.onNodeWithText("First").assertIsDisplayed()
        compose.onNodeWithText("Second").assertIsDisplayed()
    }

    @Test
    fun an_empty_agenda_says_so() {
        show(emptyList())
        compose.onNodeWithText("Nothing coming up").assertIsDisplayed()
    }

    @Test
    fun back_dismisses() {
        var dismissed = 0
        show(onDismiss = { dismissed++ })
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun an_event_with_an_alarm_shows_its_time() {
        show(alarms = mapOf(standup.key to AlarmMark("10:45 AM")))
        compose.onNodeWithTag("agenda-alarm", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Alarm", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("10:45 AM").assertIsDisplayed()
    }

    @Test
    fun a_dropped_mark_is_struck_through_and_explains_itself() {
        val dropped = AlarmMark("10:45 AM", dropped = true)
        val retro = standup.copy(title = "Retro", eventId = 15)
        val days = listOf(
            AgendaDay(LocalDate.of(2026, 11, 8), "today", listOf(standup)),
            AgendaDay(LocalDate.of(2026, 11, 9), "tomorrow", listOf(retro)),
        )
        show(days, alarms = mapOf(standup.key to dropped, retro.key to dropped))

        assertEquals(2, compose.onAllNodesWithTag("agenda-alarm-dropped").fetchSemanticsNodes().size)
        // A dropped mark has no time of its own to show.
        assertEquals(0, compose.onAllNodesWithText("10:45 AM").fetchSemanticsNodes().size)

        compose.onAllNodesWithTag("agenda-alarm-dropped").onFirst().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(DROPPED).fetchSemanticsNodes().size == 1 }

        compose.onAllNodesWithTag("agenda-alarm-dropped").onLast().performTouchInput { longClick() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(DROPPED).fetchSemanticsNodes().size == 2 }

        // Neither press reached the row under the mark.
        compose.onAllNodesWithText("details of ", substring = true).assertCountEquals(0)
    }

    @Test
    fun the_dropped_explanation_stays_until_dismissed() {
        show(alarms = mapOf(standup.key to AlarmMark("10:45 AM", dropped = true)))
        compose.onNodeWithTag("agenda-alarm-dropped").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(DROPPED).fetchSemanticsNodes().size == 1 }

        compose.mainClock.advanceTimeBy(10_000)
        compose.waitForIdle()
        compose.onNodeWithText(DROPPED).assertIsDisplayed()
    }

    private companion object {
        const val DROPPED = "Alarm dropped: the event moved and its alarm time had passed"
    }

    private fun row(title: String) = compose.onAllNodesWithText(title).onFirst()

    // Unmerged: the sheet's surface folds every plain text under it into one node, which would count two open rows as one.
    private fun details(title: String) = compose.onAllNodesWithText("details of $title", useUnmergedTree = true)

    private fun sheet() = compose.onNodeWithTag("sheet-surface").fetchSemanticsNode().boundsInRoot

    private fun expanded(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    @Test
    fun a_tap_opens_a_row_and_another_closes_it() {
        show()
        compose.onAllNodesWithTag("agenda-event").onFirst().assert(expanded("Collapsed"))

        row("Dentist").performClick()
        details("Dentist").assertCountEquals(1)
        compose.onAllNodesWithTag("agenda-event").onFirst().assert(expanded("Expanded"))

        row("Dentist").performClick()
        details("Dentist").assertCountEquals(0)
    }

    @Test
    fun only_one_row_is_open() {
        show()
        row("Dentist").performClick()
        row("Standup").performClick()

        details("Dentist").assertCountEquals(0)
        details("Standup").assertCountEquals(1)
    }

    @Test
    fun an_event_on_two_days_opens_only_where_tapped() {
        show(listOf(AgendaDay(LocalDate.of(2026, 11, 9), null, listOf(sync)), AgendaDay(LocalDate.of(2026, 11, 10), null, listOf(sync))))

        row("Team sync").performClick()

        details("Team sync").assertCountEquals(1)
    }

    @Test
    fun the_open_row_has_no_mark() {
        show(alarms = mapOf(standup.key to AlarmMark("10:45 AM", more = 1)))
        compose.onNodeWithText("10:45 AM +1").assertIsDisplayed()

        row("Standup").performClick()

        compose.onAllNodesWithTag("agenda-alarm", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun the_sheet_fills_the_screen_while_a_row_is_open_and_back_closes_the_row_first() {
        var dismissed = 0
        show(onDismiss = { dismissed++ })
        val before = sheet()

        row("Standup").performClick()
        compose.waitForIdle()
        assertEquals(0f, sheet().top, 1f)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        details("Standup").assertCountEquals(0)
        assertEquals(before, sheet())
        assertEquals(0, dismissed)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun the_open_row_survives_recreation() {
        val restore = StateRestorationTester(compose)
        restore.setContent { AgendaSheet(days, {}, {}, now, zone) { AppText("details of ${it.title}", AppType.label) } }
        row("Standup").performClick()

        restore.emulateSavedInstanceStateRestore()

        details("Standup").assertCountEquals(1)
    }

    @Test
    fun an_open_event_that_leaves_the_list_restores_the_height() {
        var shown by mutableStateOf(days)
        compose.setContent { AgendaSheet(shown, {}, {}, now, zone) { AppText("details of ${it.title}", AppType.label) } }
        val before = sheet()
        row("Standup").performClick()
        compose.waitForIdle()

        shown = listOf(days[0], days[1].copy(events = listOf(sync)), days[2])
        compose.waitForIdle()

        assertTrue("still full height", sheet().top >= before.top - 1f)
        details("Standup").assertCountEquals(0)
    }

    @Test
    fun a_long_press_does_nothing() {
        show()
        row("Standup").performTouchInput { longClick() }
        details("Standup").assertCountEquals(0)
    }

    // The sheet's surface is clickable, so text that is not a node of its own is read as part of the whole sheet.
    @Test
    fun an_open_rows_alarms_and_description_are_read_apart_from_the_sheet() {
        val alarms = listOf(
            EventAlarmItem(1, "10:30 AM", 60, "Mon, Nov 9", off = false, dropped = false),
            EventAlarmItem(2, "10:45 AM", 45, "Mon, Nov 9", off = false, dropped = true),
        )
        compose.setContent {
            AgendaSheet(days, {}, {}, now, zone) { ExpandedEvent("Bring notes.", emptyList(), alarms, true, {}, {}, {}) }
        }
        row("Standup").performClick()
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Remove 10:30 AM alarm").assertExists()
        compose.onNodeWithContentDescription("Remove 10:45 AM alarm").assertExists()
        compose.onNode(hasTestTag("event-alarm-edit") and hasText(DROPPED, substring = true)).assertExists()
        compose.onNode(hasTestTag("event-description") and hasText("Bring notes.")).assertExists()
    }
}
