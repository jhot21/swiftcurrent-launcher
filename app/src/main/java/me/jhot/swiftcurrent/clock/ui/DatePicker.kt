package me.jhot.swiftcurrent.clock.ui

import android.app.DatePickerDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.jhot.swiftcurrent.R
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** Asks for a date no earlier than [earliest], starting at [initial]; nothing if cancelled. */
typealias PickDate = (initial: LocalDate, earliest: LocalDate, onPicked: (LocalDate) -> Unit) -> Unit

/** The platform's date dialog, its weeks starting on [weekStart]; tests pass their own [PickDate]. */
@Composable
fun rememberDatePicker(weekStart: DayOfWeek = DayOfWeek.SUNDAY): PickDate {
    val context = LocalContext.current
    return remember(context, weekStart) {
        { initial, earliest, onPicked ->
            DatePickerDialog(
                context,
                R.style.Theme_Swiftcurrent_AlarmDialog,
                // The dialog counts months from 0.
                { _, year, month, day -> onPicked(LocalDate.of(year, month + 1, day)) },
                initial.year,
                initial.monthValue - 1,
                initial.dayOfMonth,
            ).apply {
                // Calendar numbers Sunday 1 to Saturday 7.
                datePicker.firstDayOfWeek = weekStart.value % 7 + 1
                datePicker.minDate = earliest.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.show()
        }
    }
}
