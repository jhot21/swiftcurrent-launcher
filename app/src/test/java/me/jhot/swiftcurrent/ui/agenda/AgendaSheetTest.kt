package me.jhot.swiftcurrent.ui.agenda

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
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
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.agenda.AgendaDay
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.ui.design.Tokens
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
        onEvent: (AgendaEvent) -> Unit = {},
        onDismiss: () -> Unit = {},
        alarms: Map<OccurrenceKey, AlarmMark> = emptyMap(),
        onEventHold: (AgendaEvent) -> Unit = {},
    ) = compose.setContent {
        AgendaSheet(days, onNewEvent, onDismiss, now, zone, onEvent, alarms, onEventHold)
    }

    @Test
    fun a_hint_says_events_can_be_held() {
        show()
        compose.onNodeWithText("Hold an event for options").assertIsDisplayed()
    }

    @Test
    fun there_is_no_hint_without_an_event_to_hold() {
        show(emptyList())
        compose.onAllNodesWithText("Hold an event for options").assertCountEquals(0)
    }

    // How much of the first event row is filled, read along its top edge where nothing else is drawn.
    // captureToImage waits for frames the paused clock never produces, so the window is drawn to a bitmap by hand.
    private fun filled(): Float {
        val row = compose.onAllNodesWithTag("agenda-event").onFirst().fetchSemanticsNode().boundsInRoot
        val view = compose.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        val y = row.top.toInt() + 2
        val xs = row.left.toInt() until row.right.toInt()
        return xs.count { bitmap.getPixel(it, y) == Tokens.card.toArgb() } / xs.count().toFloat()
    }

    private fun press() = compose.onAllNodesWithTag("agenda-event").onFirst().performTouchInput { down(center) }

    private fun lift() = compose.onAllNodesWithTag("agenda-event").onFirst().performTouchInput { up() }

    @Test
    fun holding_a_row_fills_it_by_the_time_the_hold_registers() {
        var held = 0
        var timeout = 0L
        compose.setContent {
            timeout = LocalViewConfiguration.current.longPressTimeoutMillis
            AgendaSheet(days, {}, {}, now, zone, onEventHold = { held++ })
        }
        compose.mainClock.autoAdvance = false
        press()
        compose.mainClock.advanceTimeBy(timeout / 2)
        assertTrue("part way: ${filled()}", filled() in 0.1f..0.8f)
        assertEquals(0, held)
        compose.mainClock.advanceTimeBy(timeout / 2 + 32)
        assertEquals(1, held)
        assertTrue("full: ${filled()}", filled() > 0.9f)
        lift()
        compose.mainClock.advanceTimeBy(500)
        assertEquals(0f, filled())
    }

    @Test
    fun a_quick_tap_shows_no_fill() {
        show()
        compose.mainClock.autoAdvance = false
        press()
        compose.mainClock.advanceTimeBy(64)
        assertEquals(0f, filled())
        lift()
        compose.mainClock.advanceTimeBy(500)
        assertEquals(0f, filled())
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

    @Test
    fun tapping_an_event_reports_it() {
        val opened = mutableListOf<AgendaEvent>()
        show(onEvent = { opened += it })
        compose.onNodeWithText("Team sync").performClick()
        assertEquals(listOf(sync), opened)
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
        val opened = mutableListOf<AgendaEvent>()
        show(busy, onEvent = { opened += it })
        compose.onNodeWithTag("agenda-sheet", useUnmergedTree = true).performScrollToNode(hasText("Event 13-3"))
        compose.onNodeWithText("Event 13-3").assertIsDisplayed()
        compose.onNodeWithText("Event 13-3").performClick()
        assertEquals(listOf("Event 13-3"), opened.map { it.title })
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
    fun a_long_press_reports_the_event_and_a_tap_still_opens_it() {
        val opened = mutableListOf<AgendaEvent>()
        val held = mutableListOf<AgendaEvent>()
        show(onEvent = { opened += it }, onEventHold = { held += it })

        compose.onNodeWithText("Team sync").performTouchInput { longClick() }
        assertEquals(listOf(sync), held)
        assertEquals(emptyList<AgendaEvent>(), opened)

        compose.onNodeWithText("Team sync").performClick()
        assertEquals(listOf(sync), opened)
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
        val opened = mutableListOf<AgendaEvent>()
        val held = mutableListOf<AgendaEvent>()
        show(
            days,
            alarms = mapOf(standup.key to dropped, retro.key to dropped),
            onEvent = { opened += it },
            onEventHold = { held += it },
        )

        assertEquals(2, compose.onAllNodesWithTag("agenda-alarm-dropped").fetchSemanticsNodes().size)
        // A dropped mark has no time of its own to show.
        assertEquals(0, compose.onAllNodesWithText("10:45 AM").fetchSemanticsNodes().size)

        compose.onAllNodesWithTag("agenda-alarm-dropped").onFirst().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(DROPPED).fetchSemanticsNodes().size == 1 }

        compose.onAllNodesWithTag("agenda-alarm-dropped").onLast().performTouchInput { longClick() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(DROPPED).fetchSemanticsNodes().size == 2 }

        assertEquals(emptyList<AgendaEvent>(), opened)
        assertEquals(emptyList<AgendaEvent>(), held)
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
}
