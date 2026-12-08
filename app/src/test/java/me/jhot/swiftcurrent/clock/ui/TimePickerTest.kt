package me.jhot.swiftcurrent.clock.ui

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalTime

/** Clock's time picker (Material 3): the phone's hour format, the keyboard toggle, and what OK hands back. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TimePickerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val times = mutableListOf<LocalTime>()
    private var pick: PickTime? = null

    private fun hourFormat(hours: String) =
        Settings.System.putString(compose.activity.contentResolver, Settings.System.TIME_12_24, hours)

    private fun open(initial: LocalTime) {
        if (pick == null) {
            compose.setContent { pick = rememberTimePicker() }
            compose.waitForIdle()
        }
        compose.runOnUiThread { pick!!(initial) { times += it } }
        compose.waitForIdle()
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    // The keyboard mode's hour box is a text field Material names "for hour".
    private fun typing() = compose.onAllNodesWithContentDescription("for hour").fetchSemanticsNodes().isNotEmpty()

    @Test
    fun a24HourPhone_getsA24HourPicker() {
        hourFormat("24")
        open(LocalTime.of(15, 0))
        assertTrue(shows("15"))
        assertFalse(shows("PM"))
    }

    @Test
    fun a12HourPhone_getsAMAndPM() {
        hourFormat("12")
        open(LocalTime.of(15, 0))
        assertTrue(shows("03"))
        assertTrue(shows("PM"))
    }

    @Test
    fun ok_handsBackTheTime() {
        open(LocalTime.of(6, 45))
        compose.onNodeWithTag("alarm-time-ok").performClick()
        assertEquals(listOf(LocalTime.of(6, 45)), times)
    }

    @Test
    fun cancel_handsBackNothing() {
        open(LocalTime.of(6, 45))
        compose.onNodeWithTag("alarm-time-cancel").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<LocalTime>(), times)
    }

    // Two taps on OK before the dialog has gone make one alarm (the list's own guard is the second line).
    @Test
    fun okTwice_handsBackOnce() {
        open(LocalTime.of(6, 45))
        val ok = compose.onNodeWithTag("alarm-time-ok").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread {
            ok()
            ok()
        }
        assertEquals(1, times.size)
    }

    // Clock opens the picker in the mode used last: the keyboard stays chosen for the next alarm.
    @Test
    fun keyboardMode_isKeptForTheNextOpen() {
        open(LocalTime.of(6, 45))
        assertFalse(typing())
        compose.onNodeWithTag("alarm-time-mode").performClick()
        compose.waitForIdle()
        assertTrue(typing())
        compose.onNodeWithTag("alarm-time-cancel").performClick()
        compose.waitForIdle()

        open(LocalTime.of(7, 0))
        assertTrue(typing())
    }

    private fun type(field: String, text: String) {
        compose.onNodeWithContentDescription(field).performTextReplacement(text)
        compose.waitForIdle()
    }

    private fun typeTime(hour: String, minute: String) {
        if (!typing()) {
            compose.onNodeWithTag("alarm-time-mode").performClick()
            compose.waitForIdle()
        }
        type("for hour", hour)
        type("for minutes", minute)
    }

    // Review 10c: a time changed in the picker, afternoon included, comes back as that time of day.
    @Test
    fun aPmTimeTyped_onA12HourPhone_isThatAfternoonTime() {
        hourFormat("12")
        open(LocalTime.of(6, 45))
        typeTime("03", "27")
        compose.onNodeWithText("PM", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("alarm-time-ok").performClick()
        assertEquals(listOf(LocalTime.of(15, 27)), times)
    }

    @Test
    fun anAfternoonTimeTyped_onA24HourPhone_isThatTime() {
        hourFormat("24")
        open(LocalTime.of(6, 45))
        typeTime("15", "08")
        compose.onNodeWithTag("alarm-time-ok").performClick()
        assertEquals(listOf(LocalTime.of(15, 8)), times)
    }

    // Review 10c: what was picked survives the screen's state being saved and restored.
    @Test
    fun aChangedTime_survivesSaveAndRestore() {
        hourFormat("24")
        val restoring = StateRestorationTester(compose)
        restoring.setContent {
            AlarmTimeDialog(LocalTime.of(6, 45), is24Hour = true, keyboard = true, onKeyboard = {}, onConfirm = { times += it }, onDismiss = {})
        }
        compose.waitForIdle()
        type("for hour", "15")
        type("for minutes", "08")

        restoring.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("alarm-time-ok").performClick()
        assertEquals(listOf(LocalTime.of(15, 8)), times)
    }

    private fun dialWithTicks(keyboard: Boolean) {
        hourFormat("12")
        compose.setContent {
            AlarmTimeDialog(LocalTime.of(6, 45), is24Hour = false, keyboard = keyboard, onKeyboard = {}, onConfirm = {}, onDismiss = {}, onTick = { ticks++ })
        }
        compose.waitForIdle()
    }

    private var ticks = 0

    // The dial ticks as the time moves, as the alphabet strip does per letter; opening it is not a move.
    @Test
    fun dial_ticksWhenTheTimeMoves_notWhenItOpens() {
        dialWithTicks(keyboard = false)
        assertEquals(0, ticks)
        compose.onNodeWithText("PM", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(1, ticks)
    }

    @Test
    fun typing_doesNotTick() {
        dialWithTicks(keyboard = true)
        type("for hour", "03")
        type("for minutes", "27")
        assertEquals(0, ticks)
    }

    @Test
    fun keyboardMode_survivesSaveAndRestore() {
        val restoring = StateRestorationTester(compose)
        restoring.setContent { pick = rememberTimePicker() }
        compose.waitForIdle()
        compose.runOnUiThread { pick!!(LocalTime.of(6, 45)) {} }
        compose.waitForIdle()
        compose.onNodeWithTag("alarm-time-mode").performClick()
        compose.onNodeWithTag("alarm-time-cancel").performClick()
        compose.waitForIdle()

        restoring.emulateSavedInstanceStateRestore()
        compose.runOnUiThread { pick!!(LocalTime.of(7, 0)) {} }
        compose.waitForIdle()
        assertTrue(typing())
    }
}
