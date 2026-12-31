package me.jhot.swiftcurrent.ui.agenda

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class ExpandedEventTest {
    @get:Rule
    val compose = createComposeRule()

    private val before = EventAlarmItem(7, "10:45 AM", 45, "Mon, Nov 9", off = false, dropped = false)
    private val picked = EventAlarmItem(8, "5:00 PM", null, "Sun, Nov 8", off = false, dropped = false)

    private var added = 0
    private val edited = mutableListOf<Long>()
    private val removed = mutableListOf<Long>()
    private var opened = 0

    private fun show(
        description: String? = null,
        alarms: List<EventAlarmItem> = emptyList(),
        canAlarm: Boolean = true,
        fontScale: Float = 1f,
    ) = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            ExpandedEvent(
                description,
                listOf(EventMenuItem("event-open", "Open in calendar", EventMenuIcon.CALENDAR) { opened++ }),
                alarms,
                canAlarm,
                onAddAlarm = { added++ },
                onEditAlarm = { edited += it },
                onRemoveAlarm = { removed += it },
            )
        }
    }

    private fun none(tag: String) = compose.onAllNodesWithTag(tag).assertCountEquals(0)

    @Test
    fun without_alarms_the_alarm_chip_leads_and_there_is_no_section() {
        show()

        val chip = compose.onNodeWithTag("event-alarm-add").fetchSemanticsNode().positionInRoot
        val open = compose.onNodeWithTag("event-open").fetchSemanticsNode().positionInRoot
        assertTrue(chip.y < open.y || chip.x < open.x)
        none("event-alarm-row")
        compose.onNodeWithText("Alarms").assertDoesNotExist()
        compose.onNodeWithTag("event-alarm-add").performClick()
        compose.onNodeWithTag("event-open").performClick()
        assertEquals(1, added)
        assertEquals(1, opened)
    }

    @Test
    fun with_an_alarm_the_section_replaces_the_chip() {
        show(alarms = listOf(before))

        none("event-alarm-add")
        compose.onNodeWithText("Alarms").assertIsDisplayed()
        compose.onNodeWithText("45 min before").assertIsDisplayed()
        compose.onNodeWithText("+ Add alarm").performClick()
        assertEquals(1, added)
    }

    @Test
    fun a_picked_alarm_shows_its_date() {
        show(alarms = listOf(picked))
        compose.onNodeWithText("Sun, Nov 8").assertIsDisplayed()
    }

    @Test
    fun a_switched_off_alarm_says_off() {
        show(alarms = listOf(before.copy(off = true)))
        compose.onNodeWithText("45 min before · Off").assertIsDisplayed()
    }

    @Test
    fun a_dropped_alarm_says_why_and_cannot_be_edited() {
        show(alarms = listOf(before.copy(dropped = true)))

        compose.onNodeWithText("Alarm dropped: the event moved and its alarm time had passed").assertIsDisplayed()
        compose.onNodeWithTag("event-alarm-edit").assertHasNoClickAction()
        compose.onNodeWithTag("event-alarm-remove").performClick()
        assertEquals(listOf(7L), removed)
    }

    @Test
    fun tapping_a_row_edits_it_and_the_cross_removes_it() {
        show(alarms = listOf(before))

        compose.onNodeWithTag("event-alarm-edit").performClick()
        compose.onNodeWithContentDescription("Remove 10:45 AM alarm").performClick()
        assertEquals(listOf(7L), edited)
        assertEquals(listOf(7L), removed)
    }

    private val long = List(30) { "Line $it of the invite" }.joinToString("\n")

    private fun height(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().size.height

    @Test
    fun a_long_description_is_cut_to_four_lines_until_tapped() {
        show(description = long)
        val cut = height("event-description")

        compose.onNodeWithTag("event-description").performClick()
        compose.waitForIdle()

        assertTrue(height("event-description") > cut * 3)
    }

    private fun clickLabel() =
        compose.onNodeWithTag("event-description").fetchSemanticsNode().config[SemanticsActions.OnClick].label

    @Test
    fun a_long_description_says_what_a_tap_will_do() {
        show(description = long)
        assertEquals("Show all", clickLabel())

        compose.onNodeWithTag("event-description").performClick()
        compose.waitForIdle()

        assertEquals("Show less", clickLabel())
    }

    @Test
    fun a_short_description_is_not_a_button_and_none_takes_no_room() {
        show(description = "Bring the numbers.")
        compose.onNodeWithTag("event-description").assertHasNoClickAction()
    }

    @Test
    fun no_description_no_block() {
        show(description = "  ")
        none("event-description")
    }

    @Test
    fun without_alarm_logic_there_is_no_chip() {
        show(canAlarm = false)
        none("event-alarm-add")
    }

    @Test
    @Config(qualifiers = "w360dp-h891dp-xxhdpi")
    fun at_twice_the_font_size_the_remove_button_stays_on_screen() {
        show(alarms = listOf(before), fontScale = 2f)

        val cross = compose.onNodeWithTag("event-alarm-remove").fetchSemanticsNode()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertEquals(cross.size.width.toFloat(), cross.boundsInRoot.width, 1f)
        assertTrue(cross.boundsInRoot.right <= root.right)
    }
}
