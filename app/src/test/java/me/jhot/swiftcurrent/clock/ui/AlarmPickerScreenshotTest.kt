package me.jhot.swiftcurrent.clock.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import me.jhot.swiftcurrent.ui.ScreenshotBackdrop
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * Baselines of Clock's pickers (docs/scratch/clock/ref 03, 03b, 07, 08b) in the app's greys and font. They are dialogs,
 * in a window of their own, so the whole screen is captured. Look-and-verify.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class AlarmPickerScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    // Material rings the real today in its calendar, so the month shown is one that has passed: the baselines must not
    // change with the date they are checked on.
    private val earliest = LocalDate.of(2025, 12, 7)

    @OptIn(ExperimentalRoborazziApi::class)
    private fun shoot(name: String, dialog: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { ScreenshotBackdrop { Box(Modifier.fillMaxSize()) { dialog() } } }
        compose.mainClock.advanceTimeBy(1_000)
        captureScreenRoboImage("src/test/snapshots/$name.png")
    }

    @Test
    fun timePicker_dial() = shoot("alarmPicker_time_dial") {
        AlarmTimeDialog(LocalTime.of(2, 0), is24Hour = false, keyboard = false, onKeyboard = {}, onConfirm = {}, onDismiss = {})
    }

    @Test
    fun timePicker_keyboard() = shoot("alarmPicker_time_keyboard") {
        AlarmTimeDialog(LocalTime.of(2, 0), is24Hour = false, keyboard = true, onKeyboard = {}, onConfirm = {}, onDismiss = {})
    }

    @Test
    fun timePicker_24Hour() = shoot("alarmPicker_time_24h") {
        AlarmTimeDialog(LocalTime.of(14, 30), is24Hour = true, keyboard = false, onKeyboard = {}, onConfirm = {}, onDismiss = {})
    }

    @Test
    fun datePicker_nothingPicked() = shoot("alarmPicker_date") {
        AlarmDateDialog(null, earliest, DayOfWeek.SUNDAY, onConfirm = {}, onDismiss = {})
    }

    @Test
    fun datePicker_mondayFirst_picked() = shoot("alarmPicker_date_monday_picked") {
        AlarmDateDialog(earliest.plusDays(8), earliest, DayOfWeek.MONDAY, onConfirm = {}, onDismiss = {})
    }

    @Test
    fun rangePicker_picked() = shoot("alarmPicker_range") {
        AlarmRangeDialog(earliest.plusDays(1)..earliest.plusDays(3), earliest, DayOfWeek.SUNDAY, onConfirm = {}, onDismiss = {})
    }
}
