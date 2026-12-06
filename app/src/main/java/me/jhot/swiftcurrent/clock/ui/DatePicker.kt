package me.jhot.swiftcurrent.clock.ui

import android.app.DatePickerDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.jhot.swiftcurrent.R
import java.time.LocalDate
import java.time.ZoneId

/** Asks for a date no earlier than [earliest], starting at [initial]; nothing if cancelled. */
typealias PickDate = (initial: LocalDate, earliest: LocalDate, onPicked: (LocalDate) -> Unit) -> Unit

/** The platform's date dialog; tests pass their own [PickDate]. */
@Composable
fun rememberDatePicker(): PickDate {
    val context = LocalContext.current
    return remember(context) {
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
                datePicker.minDate = earliest.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.show()
        }
    }
}
