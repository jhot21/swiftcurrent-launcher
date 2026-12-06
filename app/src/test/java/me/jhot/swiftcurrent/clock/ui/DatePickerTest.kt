package me.jhot.swiftcurrent.clock.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate

/** Clock's date and pause pickers (Material 3) as the editor uses them: what they offer and what they hand back. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DatePickerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 12, 7)
    private val dates = mutableListOf<LocalDate>()
    private val ranges = mutableListOf<ClosedRange<LocalDate>>()

    private fun openDate(initial: LocalDate?, weekStart: DayOfWeek = DayOfWeek.SUNDAY) {
        var pick: PickDate? = null
        compose.setContent { pick = rememberDatePicker(weekStart) }
        compose.waitForIdle()
        compose.runOnUiThread { pick!!(initial, today) { dates += it } }
        compose.waitForIdle()
    }

    private fun openRange(shown: ClosedRange<LocalDate>?) {
        var pick: PickRange? = null
        compose.setContent { pick = rememberRangePicker(DayOfWeek.SUNDAY) }
        compose.waitForIdle()
        compose.runOnUiThread { pick!!(shown, today) { ranges += it } }
        compose.waitForIdle()
    }

    private fun day(date: LocalDate) = compose.onNode(hasText("${date.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${date.dayOfMonth}, ${date.year}", substring = true))

    private fun left(description: String) = compose.onNodeWithContentDescription(description).fetchSemanticsNode().boundsInRoot.left

    // Review 10b, kept with Material's picker: the weeks start on the day the settings say, as the weekday buttons do.
    @Test
    fun weeksStartOnMonday_whenTheSettingsSaySo() {
        openDate(null, DayOfWeek.MONDAY)
        assertTrue(left("Monday") < left("Sunday"))
    }

    @Test
    fun weeksStartOnSunday_whenTheSettingsSaySo() {
        openDate(null, DayOfWeek.SUNDAY)
        assertTrue(left("Sunday") < left("Monday"))
    }

    @Test
    fun noDayBeforeTheEarliest_isOffered() {
        openDate(null)
        day(today.minusDays(1)).assertIsNotEnabled()
        day(today).assertIsEnabled()
        day(today.plusDays(8)).assertIsEnabled()
    }

    @Test
    fun ok_waitsForADay_thenHandsItBack() {
        openDate(null)
        compose.onNodeWithTag("alarm-date-ok").assertIsNotEnabled()
        day(today.plusDays(8)).performClick()
        compose.onNodeWithTag("alarm-date-ok").performClick()
        assertEquals(listOf(today.plusDays(8)), dates)
    }

    @Test
    fun aScheduledDate_isPicked_andCancelHandsNothingBack() {
        openDate(today.plusDays(3))
        compose.onNodeWithTag("alarm-date-ok").assertIsEnabled()
        compose.onNodeWithTag("alarm-date-cancel").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<LocalDate>(), dates)
    }

    // Two taps on OK before the dialog has gone set one date.
    @Test
    fun okTwice_handsBackOnce() {
        openDate(today.plusDays(3))
        val ok = compose.onNodeWithTag("alarm-date-ok").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread {
            ok()
            ok()
        }
        assertEquals(listOf(today.plusDays(3)), dates)
    }

    @Test
    fun range_handsBackTheRangeShown() {
        openRange(today.plusDays(1)..today.plusDays(3))
        compose.onNodeWithTag("alarm-range-ok").performClick()
        assertEquals(listOf<ClosedRange<LocalDate>>(today.plusDays(1)..today.plusDays(3)), ranges)
    }

    @Test
    fun range_ofOneDayPicked_isThatDay() {
        openRange(null)
        compose.onNodeWithTag("alarm-range-ok").assertIsNotEnabled()
        day(today.plusDays(2)).performClick()
        compose.onNodeWithTag("alarm-range-ok").performClick()
        assertEquals(listOf<ClosedRange<LocalDate>>(today.plusDays(2)..today.plusDays(2)), ranges)
    }

    @Test
    fun range_offersNoDayBeforeTheEarliest() {
        openRange(null)
        day(today.minusDays(1)).assertIsNotEnabled()
        day(today).assertIsEnabled()
    }

    @Test
    fun rangeOkTwice_handsBackOnce() {
        openRange(today..today.plusDays(1))
        val ok = compose.onNodeWithTag("alarm-range-ok").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread {
            ok()
            ok()
        }
        assertEquals(1, ranges.size)
    }

    // Review 10c: a day picked, or a range, survives the screen's state being saved and restored.
    @Test
    fun aPickedDay_survivesSaveAndRestore() {
        val restoring = StateRestorationTester(compose)
        restoring.setContent { AlarmDateDialog(null, today, DayOfWeek.MONDAY, onConfirm = { dates += it }, onDismiss = {}) }
        compose.waitForIdle()
        day(today.plusDays(8)).performClick()

        restoring.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("alarm-date-ok").performClick()
        assertEquals(listOf(today.plusDays(8)), dates)
        // The week start is kept with it.
        assertTrue(left("Monday") < left("Sunday"))
    }

    @Test
    fun aPickedRange_survivesSaveAndRestore() {
        val restoring = StateRestorationTester(compose)
        restoring.setContent { AlarmRangeDialog(null, today, DayOfWeek.SUNDAY, onConfirm = { ranges += it }, onDismiss = {}) }
        compose.waitForIdle()
        day(today.plusDays(2)).performClick()
        day(today.plusDays(4)).performClick()

        restoring.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("alarm-range-ok").performClick()
        assertEquals(listOf<ClosedRange<LocalDate>>(today.plusDays(2)..today.plusDays(4)), ranges)
    }
}
