package me.jhot.swiftcurrent.ui.agenda

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import me.jhot.swiftcurrent.clock.events.EventTiming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class EventAlarmSheetsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneId.of("America/Denver")
    private fun at(d: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 11, d, h, m, 0, 0, zone).toInstant()

    // Sunday 8 November, 22:23: the default hour before an event tomorrow is still ahead.
    private val now = at(8, 22, 23)
    private fun event(title: String, start: Instant, allDay: Boolean = false, id: Long = 1) =
        AgendaEvent(title, start, start.plusSeconds(if (allDay) 86_400 else 1_800), allDay, null, 0x2E7D32, 1, eventId = id)

    private val standup = event("Standup", at(9, 11, 30), id = 11)
    private val holiday = event("Holiday", at(12, 0), allDay = true, id = 12)
    private val early = event("Early", at(8, 23), id = 13)
    private val soon = event("Soon", at(8, 23, 40), id = 14)
    private val conference = event("Conference", at(12, 11, 30), id = 15)

    private fun showMenu(
        hasAlarm: Boolean = false,
        onCreate: () -> Unit = {},
        onChange: () -> Unit = {},
        onRemove: () -> Unit = {},
        onDismiss: () -> Unit = {},
    ) = compose.setContent {
        EventMenuSheet("Standup", hasAlarm, onCreate, onChange, onRemove, onDismiss)
    }

    @Test
    fun extra_items_follow_the_alarm_items_and_click() {
        var clicked = 0
        compose.setContent {
            EventMenuSheet("Standup", false, {}, {}, {}, {}, listOf(EventMenuItem("event-menu-extra", "Open link", EventMenuIcon.LINK) { clicked++ }))
        }

        val create = compose.onNodeWithTag("event-menu-create").fetchSemanticsNode().positionInRoot.y
        val extra = compose.onNodeWithTag("event-menu-extra").fetchSemanticsNode().positionInRoot.y
        assertTrue(extra > create)
        compose.onNodeWithTag("event-menu-extra").performClick()
        assertEquals(1, clicked)
    }

    @Test
    fun hide_is_the_very_last_item_after_the_extras() {
        var hidden = 0
        compose.setContent {
            EventMenuSheet(
                "Standup", false, {}, {}, {}, {},
                listOf(EventMenuItem("event-menu-share", "Share", EventMenuIcon.SHARE) {}),
                onHide = { hidden++ },
            )
        }

        val share = compose.onNodeWithTag("event-menu-share").fetchSemanticsNode().positionInRoot.y
        val hide = compose.onNodeWithTag("event-menu-hide").fetchSemanticsNode().positionInRoot.y
        assertTrue(hide > share)
        compose.onNodeWithTag("event-menu-hide").performClick()
        assertEquals(1, hidden)
    }

    @Test
    fun without_a_hide_callback_the_menu_has_no_hide_item() {
        showMenu()
        compose.onAllNodesWithTag("event-menu-hide").assertCountEquals(0)
    }

    private fun showSheet(
        event: AgendaEvent = standup,
        pickTime: (LocalTime, (LocalTime) -> Unit) -> Unit = { _, _ -> },
        onSave: (EventTiming) -> Unit = {},
        onDismiss: () -> Unit = {},
        initial: EventTiming? = null,
    ) = compose.setContent {
        EventAlarmSheet(event, now, zone, onSave, onDismiss, pickTime, initial)
    }

    @Test
    fun the_menu_without_an_alarm_offers_only_create() {
        var created = 0
        var changed = 0
        var removed = 0
        showMenu(onCreate = { created++ }, onChange = { changed++ }, onRemove = { removed++ })

        compose.onNodeWithText("Create alarm").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Change alarm").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Remove alarm").fetchSemanticsNodes().size)

        compose.onNodeWithText("Create alarm").performClick()
        assertEquals(1, created)
        assertEquals(0, changed)
        assertEquals(0, removed)
    }

    @Test
    fun the_menu_with_an_alarm_offers_change_and_remove() {
        var created = 0
        var changed = 0
        var removed = 0
        showMenu(hasAlarm = true, onCreate = { created++ }, onChange = { changed++ }, onRemove = { removed++ })

        assertEquals(0, compose.onAllNodesWithText("Create alarm").fetchSemanticsNodes().size)
        compose.onNodeWithText("Change alarm").performClick()
        compose.onNodeWithText("Remove alarm").performClick()
        assertEquals(1, changed)
        assertEquals(1, removed)
        assertEquals(0, created)
    }

    @Test
    fun both_sheets_dismiss_with_back() {
        var dismissed = 0
        showMenu(onDismiss = { dismissed++ })
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun a_timed_event_offers_the_minute_chips_with_sixty_selected_and_shows_the_result() {
        showSheet()

        for (minutes in listOf(15, 30, 45, 60, 90)) {
            compose.onNodeWithTag("alarm-chip-$minutes").assertIsDisplayed()
        }
        compose.onNodeWithTag("alarm-chip-custom").assertIsDisplayed()
        compose.onNodeWithTag("alarm-chip-60").assertIsSelected()
        // The event start and the time the alarm would ring.
        compose.onNodeWithText("11:30 AM", substring = true).assertIsDisplayed()
        compose.onNodeWithText("10:30 AM", substring = true).assertIsDisplayed()
    }

    @Test
    fun save_reports_the_default_sixty_minutes_before_the_start() {
        val saved = mutableListOf<EventTiming>()
        showSheet(onSave = { saved += it })

        compose.onNodeWithTag("alarm-save").performClick()
        assertEquals(listOf<EventTiming>(EventTiming.BeforeStart(60)), saved)
    }

    @Test
    fun another_chip_changes_the_resulting_time_and_the_saved_rule() {
        val saved = mutableListOf<EventTiming>()
        showSheet(onSave = { saved += it })

        compose.onNodeWithTag("alarm-chip-15").performClick()
        compose.onNodeWithTag("alarm-chip-15").assertIsSelected()
        compose.onNodeWithText("11:15 AM", substring = true).assertIsDisplayed()

        compose.onNodeWithTag("alarm-save").performClick()
        assertEquals(listOf<EventTiming>(EventTiming.BeforeStart(15)), saved)
    }

    @Test
    fun custom_accepts_one_to_1440_minutes() {
        val saved = mutableListOf<EventTiming>()
        showSheet(event = conference, onSave = { saved += it })

        compose.onNodeWithTag("alarm-chip-custom").performClick()
        compose.onNodeWithTag("alarm-custom").performTextClearance()
        compose.onNodeWithTag("alarm-custom").performTextInput("1440")
        compose.onNodeWithTag("alarm-save").assertIsEnabled().performClick()
        assertEquals(listOf<EventTiming>(EventTiming.BeforeStart(1440)), saved)

        compose.onNodeWithTag("alarm-custom").performTextClearance()
        compose.onNodeWithTag("alarm-custom").performTextInput("0")
        compose.onNodeWithTag("alarm-save").assertIsNotEnabled()

        compose.onNodeWithTag("alarm-custom").performTextClearance()
        compose.onNodeWithTag("alarm-custom").performTextInput("1441")
        compose.onNodeWithTag("alarm-save").assertIsNotEnabled()

        compose.onNodeWithTag("alarm-custom").performTextClearance()
        compose.onNodeWithTag("alarm-custom").performTextInput("1")
        compose.onNodeWithTag("alarm-save").assertIsEnabled().performClick()
        assertEquals(EventTiming.BeforeStart(1), saved.last())
    }

    @Test
    fun at_a_time_opens_the_picker_an_hour_before_the_start_and_saves_that_instant() {
        val initials = mutableListOf<LocalTime>()
        val saved = mutableListOf<EventTiming>()
        showSheet(
            pickTime = { initial, onPicked ->
                initials += initial
                onPicked(LocalTime.of(9, 15))
            },
            onSave = { saved += it },
        )

        compose.onNodeWithTag("alarm-mode-at").performClick()
        compose.onNodeWithTag("alarm-mode-at").assertIsSelected()
        assertEquals(listOf(LocalTime.of(10, 30)), initials)
        compose.onNodeWithText("9:15 AM", substring = true).assertIsDisplayed()

        compose.onNodeWithTag("alarm-save").performClick()
        assertEquals(listOf<EventTiming>(EventTiming.At(at(9, 9, 15))), saved)
    }

    @Test
    fun at_a_time_without_a_pick_defaults_to_an_hour_before_the_start() {
        val saved = mutableListOf<EventTiming>()
        showSheet(pickTime = { _, _ -> }, onSave = { saved += it })

        compose.onNodeWithTag("alarm-mode-at").performClick()
        compose.onNodeWithTag("alarm-save").performClick()
        assertEquals(listOf<EventTiming>(EventTiming.At(at(9, 10, 30))), saved)
    }

    @Test
    fun an_all_day_event_chooses_its_day_or_the_evening_before() {
        val saved = mutableListOf<EventTiming>()
        showSheet(event = holiday, onSave = { saved += it })

        assertEquals(0, compose.onAllNodesWithTag("alarm-mode-before").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Before start").fetchSemanticsNodes().size)
        compose.onNodeWithTag("alarm-mode-that-day").assertIsSelected()
        compose.onNodeWithText("8:00 AM", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("alarm-save").performClick()
        assertEquals(listOf<EventTiming>(EventTiming.At(at(12, 8, 0))), saved)

        compose.onNodeWithTag("alarm-mode-evening-before").performClick()
        compose.onNodeWithTag("alarm-mode-evening-before").assertIsSelected()
        compose.onNodeWithText("8:00 PM", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("alarm-save").performClick()
        assertEquals(EventTiming.At(at(11, 20, 0)), saved.last())
    }

    @Test
    fun a_time_that_has_already_passed_cannot_be_saved() {
        showSheet(event = early)

        compose.onNodeWithTag("alarm-save").assertIsNotEnabled()
        // Fifteen minutes before its start is still ahead, so it can be saved again.
        compose.onNodeWithTag("alarm-chip-15").performClick()
        compose.onNodeWithTag("alarm-save").assertIsEnabled()
    }

    // An hour before a 00:30 start is the evening before; the picked-time default stays on the event's date.
    @Test
    fun at_a_time_for_an_event_just_after_midnight_does_not_default_to_after_it() {
        val saved = mutableListOf<EventTiming>()
        showSheet(event("Flight", at(10, 0, 30), id = 16), onSave = { saved += it })

        compose.onNodeWithTag("alarm-mode-at").performClick()
        compose.onNodeWithTag("alarm-save").performClick()

        assertEquals(listOf<EventTiming>(EventTiming.At(at(10, 0, 0))), saved)
    }

    private val saves = mutableListOf<EventTiming>()

    private fun edit(timing: EventTiming, event: AgendaEvent = conference, picks: LocalTime? = null) =
        showSheet(event, pickTime = { _, onPicked -> picks?.let(onPicked) }, onSave = { saves += it }, initial = timing)

    private fun save() = compose.onNodeWithTag("alarm-save").performClick()

    @Test
    fun editing_an_offset_alarm_selects_its_minutes() {
        edit(EventTiming.BeforeStart(45))

        compose.onNodeWithTag("alarm-chip-45").assertIsSelected()
        save()
        assertEquals(listOf<EventTiming>(EventTiming.BeforeStart(45)), saves)
    }

    @Test
    fun editing_an_unlisted_offset_fills_custom() {
        edit(EventTiming.BeforeStart(20))

        compose.onNodeWithTag("alarm-chip-custom").assertIsSelected()
        compose.onNodeWithText("20").assertIsDisplayed()
        save()
        assertEquals(listOf<EventTiming>(EventTiming.BeforeStart(20)), saves)
    }

    @Test
    fun editing_a_picked_time_keeps_its_date() {
        edit(EventTiming.At(at(10, 17)), picks = LocalTime.of(18, 0))

        compose.onNodeWithText("Nov 10", substring = true).assertIsDisplayed()
        save()
        compose.onNodeWithTag("alarm-time").performClick()
        save()
        assertEquals(listOf<EventTiming>(EventTiming.At(at(10, 17)), EventTiming.At(at(10, 18))), saves)
    }

    @Test
    fun tapping_the_selected_mode_again_keeps_the_date_too() {
        edit(EventTiming.At(at(10, 17)), picks = LocalTime.of(18, 0))

        compose.onNodeWithTag("alarm-mode-at").performClick()
        save()
        assertEquals(listOf<EventTiming>(EventTiming.At(at(10, 18))), saves)
    }

    @Test
    fun switching_mode_dates_a_picked_time_from_the_event_again() {
        edit(EventTiming.At(at(10, 17)), picks = LocalTime.of(9, 0))

        compose.onNodeWithTag("alarm-mode-before").performClick()
        compose.onNodeWithTag("alarm-mode-at").performClick()
        save()
        assertEquals(listOf<EventTiming>(EventTiming.At(at(12, 9))), saves)
    }

    @Test
    fun editing_an_all_day_alarm_the_evening_before_selects_that() {
        edit(EventTiming.At(at(11, 19)), holiday)

        compose.onNodeWithTag("alarm-mode-evening-before").assertIsSelected()
        save()
        assertEquals(listOf<EventTiming>(EventTiming.At(at(11, 19))), saves)
    }

    @Test
    fun editing_an_all_day_alarm_on_the_day_selects_that_day() {
        edit(EventTiming.At(at(12, 7)), holiday)

        compose.onNodeWithTag("alarm-mode-that-day").assertIsSelected()
        save()
        assertEquals(listOf<EventTiming>(EventTiming.At(at(12, 7))), saves)
    }

    @Test
    fun an_all_day_alarm_on_another_date_keeps_it_until_a_mode_is_chosen() {
        edit(EventTiming.At(at(9, 7)), holiday)

        compose.onNodeWithTag("alarm-mode-that-day").assertIsNotSelected()
        compose.onNodeWithTag("alarm-mode-evening-before").assertIsNotSelected()
        save()
        compose.onNodeWithTag("alarm-mode-that-day").performClick()
        save()
        assertEquals(listOf<EventTiming>(EventTiming.At(at(9, 7)), EventTiming.At(at(12, 7))), saves)
    }

    @Test
    fun an_all_day_event_with_an_offset_alarm_keeps_its_ring_time() {
        // A timed event that became all-day keeps its "before start" alarm, which the all-day form has no mode for.
        edit(EventTiming.BeforeStart(60), holiday)

        save()
        assertEquals(listOf<EventTiming>(EventTiming.At(at(11, 23))), saves)
    }
}
