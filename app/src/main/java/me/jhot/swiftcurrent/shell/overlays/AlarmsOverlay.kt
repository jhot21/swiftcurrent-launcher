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
import me.jhot.swiftcurrent.clock.ui.nextWholeHour
import me.jhot.swiftcurrent.clock.ui.rememberDatePicker
import me.jhot.swiftcurrent.clock.ui.rememberSoundPicker
import me.jhot.swiftcurrent.clock.ui.rememberTimePicker
import me.jhot.swiftcurrent.shell.Overlay
import java.time.Instant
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

    fun report(result: SaveResult) {
        when (result) {
            is SaveResult.Saved -> editing = null
            SaveResult.PastDate -> onMessage(past)
            SaveResult.TooMany -> onMessage(tooMany)
            SaveResult.Gone -> {
                editing = null
                onMessage(gone)
            }
        }
    }

    AlarmListScreen(
        cards = cards,
        formats = formats,
        onToggle = { id, on -> scope.launch { if (!withContext(io) { presenter.toggle(id, on) }) onMessage(cannotRing) } },
        onOpen = { id -> scope.launch { editing = withContext(io) { presenter.draftFor(id) } } },
        onAdd = {
            pickTime(nextWholeHour(now().atZone(zone).toLocalTime())) { time ->
                scope.launch { report(withContext(io) { presenter.create(time) }) }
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
            onSave = { scope.launch { report(withContext(io) { presenter.save(it) }) } },
            onDelete = if (draft.id == 0L) {
                null
            } else {
                {
                    editing = null
                    scope.launch {
                        withContext(io) { presenter.delete(draft.id) }
                        onMessage(deleted)
                    }
                }
            },
            onDismiss = { editing = null },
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
