package me.jhot.swiftcurrent.clock.ui

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.jhot.swiftcurrent.R
import java.time.LocalTime

/** Asks for a time, starting at the first argument, and passes the one picked on; nothing if cancelled. */
typealias PickTime = (initial: LocalTime, onPicked: (LocalTime) -> Unit) -> Unit

/** The platform time dialog in the app theme, in the phone's 12 or 24 hour format; tests pass their own [PickTime]. */
@Composable
fun rememberTimePicker(): PickTime {
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    return remember(context, is24Hour) {
        { initial, onPicked ->
            TimePickerDialog(
                context,
                R.style.Theme_Swiftcurrent_AlarmDialog,
                { _, hour, minute -> onPicked(LocalTime.of(hour, minute)) },
                initial.hour,
                initial.minute,
                is24Hour,
            ).show()
        }
    }
}

/** Where the picker for a new alarm starts: the next whole hour, as in Clock. */
fun nextWholeHour(now: LocalTime): LocalTime = now.withMinute(0).withSecond(0).withNano(0).plusHours(1)
