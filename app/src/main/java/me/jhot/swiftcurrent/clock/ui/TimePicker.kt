package me.jhot.swiftcurrent.clock.ui

import android.text.format.DateFormat
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.flow.drop
import java.time.LocalTime

/** Asks for a time, starting at the first argument, and passes the one picked on; nothing if cancelled. */
typealias PickTime = (initial: LocalTime, onPicked: (LocalTime) -> Unit) -> Unit

/**
 * Clock's time picker: Material 3's dial or keyboard entry in a dialog, in the phone's 12 or 24 hour format. It is
 * shown by the composable that called this, and only while that one is; tests pass their own [PickTime].
 */
@Composable
fun rememberTimePicker(onTick: () -> Unit = {}): PickTime {
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    // Plain remember: what to do with the pick cannot be saved, so a recreated screen must not show an orphan dialog.
    // HomeActivity keeps itself through configuration changes, and the picker's own hour and minute are saved by
    // Material (rememberSaveable).
    var shown by remember { mutableStateOf<LocalTime?>(null) }
    val picked = remember { arrayOfNulls<(LocalTime) -> Unit>(1) }
    // Clock opens the picker in the mode last used.
    var keyboard by rememberSaveable { mutableStateOf(false) }
    shown?.let { initial ->
        AlarmTimeDialog(
            initial = initial,
            is24Hour = is24Hour,
            keyboard = keyboard,
            onKeyboard = { keyboard = it },
            onTick = onTick,
            onConfirm = { time ->
                // A second tap on OK before the dialog has gone is ignored.
                if (shown != null) {
                    shown = null
                    picked[0]?.invoke(time)
                }
            },
            onDismiss = { shown = null },
        )
    }
    return remember {
        { initial, onPicked ->
            picked[0] = onPicked
            shown = initial
        }
    }
}

/** The picker itself, the dial or ([keyboard]) the two boxes to type in, with the toggle, Cancel and OK. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlarmTimeDialog(
    initial: LocalTime,
    is24Hour: Boolean,
    keyboard: Boolean,
    onKeyboard: (Boolean) -> Unit,
    onConfirm: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
    /** A tick each time the dial moves the time to a new hour or minute, as scrubbing the alphabet ticks per letter. */
    onTick: () -> Unit = {},
) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour)
    val tick by rememberUpdatedState(onTick)
    // Typing is not a drag, so only the dial ticks; each start of the effect skips the time it begins with.
    LaunchedEffect(keyboard) {
        snapshotFlow { state.hour to state.minute }.drop(1).collect { if (!keyboard) tick() }
    }
    val mode = if (keyboard) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker
    AlarmPickerTheme {
        TimePickerDialog(
            onDismissRequest = onDismiss,
            title = { TimePickerDialogDefaults.Title(mode) },
            modeToggleButton = {
                TimePickerDialogDefaults.DisplayModeToggle({ onKeyboard(!keyboard) }, mode, Modifier.testTag("alarm-time-mode"))
            },
            dismissButton = { PickerButton(stringResource(android.R.string.cancel), "alarm-time-cancel", onClick = onDismiss) },
            confirmButton = {
                PickerButton(stringResource(android.R.string.ok), "alarm-time-ok") { onConfirm(LocalTime.of(state.hour, state.minute)) }
            },
        ) {
            if (keyboard) TimeInput(state) else TimePicker(state)
        }
    }
}

/** Where the picker for a new alarm starts: the next whole hour, as in Clock. */
fun nextWholeHour(now: LocalTime): LocalTime = now.withMinute(0).withSecond(0).withNano(0).plusHours(1)
