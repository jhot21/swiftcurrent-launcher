package me.jhot.swiftcurrent.ui.agenda

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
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
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.agenda.AgendaDay
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.alarms.OccurrenceKey
import org.junit.Assert.assertEquals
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
        removals: List<RemovalLine> = emptyList(),
        onEventHold: (AgendaEvent) -> Unit = {},
        onRemoveNow: (Long) -> Unit = {},
    ) = compose.setContent {
        AgendaSheet(days, onNewEvent, onDismiss, now, zone, onEvent, alarms, removals, onEventHold, onRemoveNow)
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

    @Test
    fun a_pending_removal_shows_its_line_and_remove_button() {
        val removed = mutableListOf<Long>()
        show(
            emptyList(),
            removals = listOf(RemovalLine(7, "Standup was cancelled, alarm still set for 8:00")),
            onRemoveNow = { removed += it },
        )

        compose.onNodeWithText("Standup was cancelled, alarm still set for 8:00").assertIsDisplayed()
        compose.onNodeWithText("Remove").performClick()
        assertEquals(listOf(7L), removed)
    }

    private companion object {
        const val DROPPED = "Alarm dropped: the event moved and its alarm time had passed"
    }
}
