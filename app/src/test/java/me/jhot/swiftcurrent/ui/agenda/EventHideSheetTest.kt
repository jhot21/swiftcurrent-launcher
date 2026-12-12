package me.jhot.swiftcurrent.ui.agenda

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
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
class EventHideSheetTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()

    // A clickable card takes focus only when input is by keyboard, as it is for a d-pad or a hardware keyboard.
    private fun show(repeating: Boolean) = compose.setContent {
        val input = LocalInputModeManager.current
        androidx.compose.runtime.SideEffect { input.requestInputMode(InputMode.Keyboard) }
        EventHideSheet(
            title = "Standup",
            repeating = repeating,
            onHideOccurrence = { calls += "occurrence" },
            onHideSeries = { calls += "series" },
            onCancel = { calls += "cancel" },
        )
    }

    @Test
    fun a_repeating_event_offers_this_one_and_the_series() {
        show(repeating = true)
        compose.onNodeWithTag("event-hide-occurrence").assertIsDisplayed()
        compose.onNodeWithTag("event-hide-series").assertIsDisplayed()
        compose.onNodeWithTag("event-hide-cancel").assertIsDisplayed()
        compose.onNodeWithText("Hide this event").assertIsDisplayed()
        compose.onNodeWithText("Hide all events in the series").assertIsDisplayed()
    }

    @Test
    fun a_one_off_offers_a_single_hide() {
        show(repeating = false)
        compose.onNodeWithTag("event-hide-occurrence").assertIsDisplayed()
        compose.onAllNodesWithTag("event-hide-series").assertCountEquals(0)
        compose.onNodeWithText("Hide event").assertIsDisplayed()
    }

    @Test
    fun the_warning_says_it_is_for_good() {
        show(repeating = false)
        compose.onNodeWithText("This event will be hidden for good. It can't be brought back from here.").assertIsDisplayed()
    }

    @Test
    fun the_warning_for_a_repeating_event_does_not_name_a_scope() {
        show(repeating = true)
        compose.onNodeWithText("Hidden events can't be brought back from here.").assertIsDisplayed()
    }

    @Test
    fun cancel_is_the_first_card_and_is_focused() {
        show(repeating = true)
        compose.waitForIdle()
        compose.onNodeWithTag("event-hide-cancel").assertIsFocused()
        val cancel = compose.onNodeWithTag("event-hide-cancel").fetchSemanticsNode().positionInRoot.y
        val occurrence = compose.onNodeWithTag("event-hide-occurrence").fetchSemanticsNode().positionInRoot.y
        assertTrue(cancel < occurrence)
    }

    @Test
    fun cancel_calls_only_cancel() {
        show(repeating = true)
        compose.onNodeWithTag("event-hide-cancel").performClick()
        assertEquals(listOf("cancel"), calls)
    }

    @Test
    fun each_choice_calls_only_its_own_callback() {
        show(repeating = true)
        compose.onNodeWithTag("event-hide-occurrence").performClick()
        assertEquals(listOf("occurrence"), calls)
        compose.onNodeWithTag("event-hide-series").performClick()
        assertEquals(listOf("occurrence", "series"), calls)
    }

    @Test
    fun tapping_the_scrim_calls_only_cancel() {
        show(repeating = true)
        compose.onRoot().performTouchInput { click(Offset(10f, 10f)) }
        compose.waitForIdle()
        assertEquals(listOf("cancel"), calls)
    }

    @Test
    fun back_dismisses_as_a_cancel() {
        show(repeating = true)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(listOf("cancel"), calls)
    }
}
