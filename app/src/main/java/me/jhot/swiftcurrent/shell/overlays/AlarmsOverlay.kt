package me.jhot.swiftcurrent.shell.overlays

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.clock.ui.AlarmEditorSheet
import me.jhot.swiftcurrent.clock.ui.AlarmFormats
import me.jhot.swiftcurrent.clock.ui.AlarmListScreen
import me.jhot.swiftcurrent.clock.ui.AlarmsPresenter
import me.jhot.swiftcurrent.clock.ui.PickDate
import me.jhot.swiftcurrent.clock.ui.PickSound
import me.jhot.swiftcurrent.clock.ui.PickTime
import me.jhot.swiftcurrent.clock.ui.SaveResult
import me.jhot.swiftcurrent.clock.ui.ToggleResult
import me.jhot.swiftcurrent.clock.ui.nextWholeHour
import me.jhot.swiftcurrent.clock.ui.rememberDatePicker
import me.jhot.swiftcurrent.clock.ui.rememberSoundPicker
import me.jhot.swiftcurrent.clock.ui.rememberTimePicker
import me.jhot.swiftcurrent.shell.Overlay
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The alarm list over Home, with the editor over it while one alarm is open. Writes run on [scope], the shell's, so
 * closing the list does not cancel a save; a lock does. Back closes the editor first, then the list.
 */
@Composable
internal fun AlarmsOverlay(
    overlay: Overlay.Alarms,
    presenter: AlarmsPresenter,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
    now: () -> Instant,
    zone: ZoneId,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit,
    onEditorClosed: () -> Unit = {},
    pickTime: PickTime = rememberTimePicker(),
    pickDate: PickDate = rememberDatePicker(),
    pickSound: PickSound = rememberSoundPicker(),
) {
    val formats = rememberAlarmFormats(zone)
    val cards by produceState(emptyList(), presenter, io) {
        presenter.cards.flowOn(io).collect { value = it }
    }
    var editing by remember(overlay) { mutableStateOf(overlay.draft) }
    LaunchedEffect(overlay) {
        val id = overlay.editId ?: return@LaunchedEffect
        editing = withContext(io) { presenter.draftFor(id) }
    }
    val past = stringResource(R.string.alarm_past)
    val tooMany = stringResource(R.string.alarm_too_many)
    val gone = stringResource(R.string.alarm_gone)
    val deleted = stringResource(R.string.alarm_deleted)
    val cannotRing = stringResource(R.string.alarm_cannot_ring)
    val busy = stringResource(R.string.alarm_busy)
    // One save at a time: a second tap while the first is written would add a second alarm.
    var saving by remember { mutableStateOf(false) }

    // The shell's overlay forgets the draft or alarm it was opened with, so a recreated activity does not reopen it.
    fun closeEditor() {
        editing = null
        onEditorClosed()
    }

    // Past date, too many and busy keep the editor open with the owner's edits.
    fun report(result: SaveResult) {
        when (result) {
            is SaveResult.Saved -> closeEditor()
            SaveResult.PastDate -> onMessage(past)
            SaveResult.TooMany -> onMessage(tooMany)
            SaveResult.Busy -> onMessage(busy)
            SaveResult.Gone -> {
                closeEditor()
                onMessage(gone)
            }
        }
    }

    // Cleared only while an editor stays open, or when another one opens: a save that closed the editor keeps it set,
    // so a tap that lands before the sheet has gone cannot save the same draft twice.
    LaunchedEffect(editing) { if (editing != null) saving = false }

    fun save(write: suspend () -> SaveResult) {
        if (saving) return
        saving = true
        scope.launch {
            var result: SaveResult? = null
            try {
                result = withContext(io) { write() }
                report(result)
            } finally {
                if (result !is SaveResult.Saved && result != SaveResult.Gone) saving = false
            }
        }
    }

    fun create(time: LocalTime) {
        scope.launch { report(withContext(io) { presenter.create(time) }) }
    }

    AlarmListScreen(
        cards = cards,
        formats = formats,
        onToggle = { id, on ->
            scope.launch {
                when (withContext(io) { presenter.toggle(id, on) }) {
                    ToggleResult.Done -> Unit
                    ToggleResult.CannotRing -> onMessage(cannotRing)
                    ToggleResult.Gone -> onMessage(gone)
                    ToggleResult.Busy -> onMessage(busy)
                }
            }
        },
        onOpen = { id -> scope.launch { editing = withContext(io) { presenter.draftFor(id) } } },
        onAdd = {
            pickTime(nextWholeHour(now().atZone(zone).toLocalTime())) { time ->
                create(time)
            }
        },
        onClose = onDismiss,
    )
    editing?.let { draft ->
        AlarmEditorSheet(
            initial = draft,
            formats = formats,
            today = now().atZone(zone).toLocalDate(),
            scheduleDate = presenter::scheduleDate,
            pause = presenter::pause,
            onSave = { draft -> save { presenter.save(draft) } },
            onDelete = if (draft.id == 0L) {
                null
            } else {
                {
                    closeEditor()
                    scope.launch {
                        withContext(io) { presenter.delete(draft.id) }
                        onMessage(deleted)
                    }
                }
            },
            onDismiss = ::closeEditor,
            pickTime = pickTime,
            pickDate = pickDate,
            pickSound = pickSound,
        )
    }
}

/** Times in the phone's 12 or 24 hour format, dates as "Tue, Dec 15" in its language. */
@Composable
internal fun rememberAlarmFormats(zone: ZoneId): AlarmFormats {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    val is24Hour = DateFormat.is24HourFormat(context)
    return remember(locale, is24Hour, zone) {
        AlarmFormats(
            time = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (is24Hour) "Hm" else "hma"), locale),
            date = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale),
            locale = locale,
            zone = zone,
        )
    }
}
