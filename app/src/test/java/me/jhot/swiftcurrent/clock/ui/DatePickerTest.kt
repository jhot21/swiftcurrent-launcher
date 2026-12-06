package me.jhot.swiftcurrent.clock.ui

import android.app.DatePickerDialog
import android.icu.util.Calendar
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.DayOfWeek
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DatePickerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun firstDayShownFor(weekStart: DayOfWeek): Int {
        var pick: PickDate? = null
        compose.setContent { pick = rememberDatePicker(weekStart) }
        compose.waitForIdle()
        compose.runOnUiThread { pick!!(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 7)) {} }
        return (ShadowDialog.getLatestDialog() as DatePickerDialog).datePicker.firstDayOfWeek
    }

    // Review 10b: the dialog's weeks start on the day the settings say, as the weekday buttons do.
    @Test
    fun weeksStartOnMonday_whenTheSettingsSaySo() = assertEquals(Calendar.MONDAY, firstDayShownFor(DayOfWeek.MONDAY))

    @Test
    fun weeksStartOnSunday_whenTheSettingsSaySo() = assertEquals(Calendar.SUNDAY, firstDayShownFor(DayOfWeek.SUNDAY))
}
