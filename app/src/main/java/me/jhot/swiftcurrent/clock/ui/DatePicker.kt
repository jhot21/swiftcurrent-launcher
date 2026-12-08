package me.jhot.swiftcurrent.clock.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DateRangePickerDefaults
import androidx.compose.material3.DateRangePickerState
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

/** Asks for a date no earlier than [earliest], with [initial] picked (none if null); nothing if cancelled. */
typealias PickDate = (initial: LocalDate?, earliest: LocalDate, onPicked: (LocalDate) -> Unit) -> Unit

/** Asks for a range of days no earlier than [earliest], with [shown] picked (none if null); nothing if cancelled. */
typealias PickRange = (shown: ClosedRange<LocalDate>?, earliest: LocalDate, onPicked: (ClosedRange<LocalDate>) -> Unit) -> Unit

private data class DateAsk<T>(val initial: T?, val earliest: LocalDate)

/**
 * Clock's date picker: Material 3's in a dialog, offering no day before the one asked, its weeks starting on
 * [weekStart]. Shown by the composable that called this while that one is; tests pass their own [PickDate].
 */
@Composable
fun rememberDatePicker(weekStart: DayOfWeek = DayOfWeek.SUNDAY): PickDate {
    // Plain remember, as the time picker's: the pick's callback cannot be saved.
    var asked by remember { mutableStateOf<DateAsk<LocalDate>?>(null) }
    val picked = remember { arrayOfNulls<(LocalDate) -> Unit>(1) }
    asked?.let { ask ->
        AlarmDateDialog(ask.initial, ask.earliest, weekStart, onDismiss = { asked = null }, onConfirm = { date ->
            // A second tap on OK before the dialog has gone is ignored.
            if (asked != null) {
                asked = null
                picked[0]?.invoke(date)
            }
        })
    }
    return remember {
        { initial, earliest, onPicked ->
            picked[0] = onPicked
            asked = DateAsk(initial, earliest)
        }
    }
}

/** Clock's pause picker: one range of days in Material 3's range picker, as [rememberDatePicker] otherwise. */
@Composable
fun rememberRangePicker(weekStart: DayOfWeek = DayOfWeek.SUNDAY): PickRange {
    var asked by remember { mutableStateOf<DateAsk<ClosedRange<LocalDate>>?>(null) }
    val picked = remember { arrayOfNulls<(ClosedRange<LocalDate>) -> Unit>(1) }
    asked?.let { ask ->
        AlarmRangeDialog(ask.initial, ask.earliest, weekStart, onDismiss = { asked = null }, onConfirm = { range ->
            if (asked != null) {
                asked = null
                picked[0]?.invoke(range)
            }
        })
    }
    return remember {
        { shown, earliest, onPicked ->
            picked[0] = onPicked
            asked = DateAsk(shown, earliest)
        }
    }
}

/** One date from [earliest] on, [initial] picked if it is one of them; OK waits for a pick, as Clock's. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlarmDateDialog(
    initial: LocalDate?,
    earliest: LocalDate,
    weekStart: DayOfWeek,
    onConfirm: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val locale = weekStartLocale(LocalConfiguration.current.locales[0], weekStart)
    val selectable = remember(earliest) { fromDay(earliest) }
    val state = rememberSaveable(locale, earliest, saver = dateSaver(locale, selectable)) {
        val picked = initial?.takeIf { it >= earliest }
        DatePickerState(locale, picked?.let(::utcMillis), utcMillis(picked ?: earliest), selectableDates = selectable)
    }
    PickerDialog(
        okEnabled = state.selectedDateMillis != null,
        tag = "alarm-date",
        onOk = { state.selectedDateMillis?.let { onConfirm(utcDate(it)) } },
        onDismiss = onDismiss,
    ) { DatePicker(state) }
}

/**
 * A range of days from [earliest] on, [shown] picked; OK takes a start alone as a single day. Material's range picker
 * scrolls through the months where Clock's pages them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlarmRangeDialog(
    shown: ClosedRange<LocalDate>?,
    earliest: LocalDate,
    weekStart: DayOfWeek,
    onConfirm: (ClosedRange<LocalDate>) -> Unit,
    onDismiss: () -> Unit,
) {
    val locale = weekStartLocale(LocalConfiguration.current.locales[0], weekStart)
    val selectable = remember(earliest) { fromDay(earliest) }
    val state = rememberSaveable(locale, earliest, saver = rangeSaver(locale, selectable)) {
        val picked = shown?.takeIf { it.start >= earliest }
        DateRangePickerState(
            locale,
            picked?.start?.let(::utcMillis),
            picked?.endInclusive?.let(::utcMillis),
            utcMillis(picked?.start ?: earliest),
            selectableDates = selectable,
        )
    }
    PickerDialog(
        okEnabled = state.selectedStartDateMillis != null,
        tag = "alarm-range",
        onOk = {
            val start = state.selectedStartDateMillis?.let(::utcDate) ?: return@PickerDialog
            onConfirm(start..(state.selectedEndDateMillis?.let(::utcDate) ?: start))
        },
        onDismiss = onDismiss,
    ) {
        // Material lays its range picker out for a full screen: its title sits 64dp in, past a close button a dialog
        // does not have. In a dialog it lines up with the date picker's, and the range reads "Dec 7 – Dec 9", as Clock's.
        val formatter = remember { DatePickerDefaults.dateFormatter(selectedDateSkeleton = "MMMd") }
        DateRangePicker(
            state,
            Modifier.weight(1f),
            dateFormatter = formatter,
            title = {
                DateRangePickerDefaults.DateRangePickerTitle(state.displayMode, Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp))
            },
            headline = {
                DateRangePickerDefaults.DateRangePickerHeadline(
                    state.selectedStartDateMillis,
                    state.selectedEndDateMillis,
                    state.displayMode,
                    formatter,
                    Modifier.padding(start = 24.dp, end = 12.dp, bottom = 12.dp),
                )
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickerDialog(
    okEnabled: Boolean,
    tag: String,
    onOk: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    AlarmPickerTheme {
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = { PickerButton(stringResource(android.R.string.ok), "$tag-ok", enabled = okEnabled, onClick = onOk) },
            dismissButton = { PickerButton(stringResource(android.R.string.cancel), "$tag-cancel", onClick = onDismiss) },
            content = content,
        )
    }
}

// Material's own savers ignore a locale passed in, so these keep the one that carries the week start.

@OptIn(ExperimentalMaterial3Api::class)
private fun dateSaver(locale: Locale, selectable: SelectableDates) =
    listSaver<DatePickerState, Long?>(
        save = { listOf(it.selectedDateMillis, it.displayedMonthMillis, it.displayMode.saved()) },
        restore = { DatePickerState(locale, it[0], it[1], initialDisplayMode = displayMode(it[2]), selectableDates = selectable) },
    )

@OptIn(ExperimentalMaterial3Api::class)
private fun rangeSaver(locale: Locale, selectable: SelectableDates) =
    listSaver<DateRangePickerState, Long?>(
        save = { listOf(it.selectedStartDateMillis, it.selectedEndDateMillis, it.displayedMonthMillis, it.displayMode.saved()) },
        restore = {
            DateRangePickerState(locale, it[0], it[1], it[2], initialDisplayMode = displayMode(it[3]), selectableDates = selectable)
        },
    )

private fun DisplayMode.saved(): Long = if (this == DisplayMode.Input) 1L else 0L

private fun displayMode(saved: Long?) = if (saved == 1L) DisplayMode.Input else DisplayMode.Picker
