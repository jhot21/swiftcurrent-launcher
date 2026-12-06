package me.jhot.swiftcurrent.clock.ui

import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.clock.SILENT
import me.jhot.swiftcurrent.clock.api.AlarmIntents
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.SheetScaffold
import me.jhot.swiftcurrent.ui.design.Toggle
import me.jhot.swiftcurrent.ui.design.Tokens
import java.time.LocalDate
import java.time.format.TextStyle

/** Asks for a sound, starting at the current one (null the default, [SILENT] none); nothing if cancelled. */
typealias PickSound = (current: String?, onPicked: (String?) -> Unit) -> Unit

/**
 * The editor of one alarm: time, days, a scheduled date or a pause, name, sound and vibration, then Delete and Save.
 * Nothing is written until Save; Back, the scrim or a drag down discard the changes, as in Clock. [onDelete] is null for
 * an alarm not saved yet. [scheduleDate] and [pause] are the presenter's rules: null refuses the date. Plain until it is
 * restyled to Clock.
 */
@Composable
fun AlarmEditorSheet(
    initial: AlarmDraft,
    formats: AlarmFormats,
    today: LocalDate,
    scheduleDate: (AlarmDraft, LocalDate) -> AlarmDraft?,
    pause: (AlarmDraft, LocalDate, LocalDate) -> AlarmDraft?,
    onSave: (AlarmDraft) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    pickTime: PickTime = rememberTimePicker(),
    pickDate: PickDate = rememberDatePicker(),
    pickSound: PickSound = rememberSoundPicker(),
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    val current by rememberUpdatedState(draft)
    val editable = draft.event == null
    SheetScaffold(
        title = formats.time.format(draft.time),
        onDismiss = onDismiss,
        action = if (!editable) {
            null
        } else {
            {
                Pill(stringResource(R.string.alarm_edit), "alarm-editor-time") {
                    pickTime(current.time) { draft = current.copy(time = it) }
                }
            }
        },
    ) {
        Box(Modifier.testTag("alarm-editor"))
        if (editable) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (i in 0L until 7L) {
                    val day = formats.weekStart.plus(i)
                    val on = day in draft.days
                    val name = day.getDisplayName(TextStyle.FULL, formats.locale)
                    Box(
                        Modifier.size(40.dp).testTag("alarm-day-${day.name}")
                            .semantics { contentDescription = name }
                            .background(if (on) Tokens.dot else Tokens.card, CircleShape)
                            .toggleable(on, role = Role.Checkbox) { draft = current.withDay(day, it) },
                        contentAlignment = Alignment.Center,
                    ) {
                        AppText(
                            day.getDisplayName(TextStyle.NARROW, formats.locale), AppType.label,
                            color = if (on) Tokens.black else Tokens.text,
                        )
                    }
                }
            }
            val date = draft.date
            if (date != null) {
                SheetCard(
                    icon = null,
                    title = stringResource(R.string.alarm_scheduled_for, formats.date.format(date)),
                    modifier = Modifier.testTag("alarm-schedule"),
                    onClick = { pickDate(date, today) { picked -> scheduleDate(current, picked)?.let { draft = it } } },
                    trailing = { Pill(stringResource(R.string.alarm_cancel), "alarm-schedule-cancel") { draft = current.copy(date = null) } },
                )
            } else {
                SheetCard(
                    icon = null,
                    title = stringResource(R.string.alarm_schedule),
                    modifier = Modifier.testTag("alarm-schedule"),
                    onClick = { pickDate(today, today) { picked -> scheduleDate(current, picked)?.let { draft = it } } },
                )
            }
            if (draft.days.isNotEmpty()) {
                val paused = draft.pause
                SheetCard(
                    icon = null,
                    title = if (paused == null) {
                        stringResource(R.string.alarm_pause)
                    } else {
                        stringResource(R.string.alarm_paused, formats.date.format(paused.start), formats.date.format(paused.endInclusive))
                    },
                    modifier = Modifier.testTag("alarm-pause"),
                    onClick = {
                        pickDate(paused?.start ?: today, today) { start ->
                            pickDate(maxOf(start, paused?.endInclusive ?: start), start) { end ->
                                pause(current, start, end)?.let { draft = it }
                            }
                        }
                    },
                    trailing = if (paused == null) {
                        null
                    } else {
                        { Pill(stringResource(R.string.alarm_cancel), "alarm-pause-cancel") { draft = current.copy(pause = null) } }
                    },
                )
            }
        }
        NameField(draft.label) { draft = current.copy(label = it) }
        SheetCard(
            icon = null,
            title = stringResource(R.string.alarm_sound),
            description = soundName(draft.ringtone),
            modifier = Modifier.testTag("alarm-sound"),
            onClick = { pickSound(current.ringtone) { draft = current.copy(ringtone = it) } },
        )
        val vibrate = stringResource(R.string.alarm_vibrate)
        SheetCard(
            icon = null,
            title = vibrate,
            trailing = { Toggle(draft.vibrate, vibrate, "alarm-vibrate") { draft = current.copy(vibrate = it) } },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (onDelete != null) {
                Pill(stringResource(R.string.alarm_delete), "alarm-delete", color = Tokens.error, onClick = onDelete)
            } else {
                Box(Modifier)
            }
            Pill(stringResource(R.string.alarm_save), "alarm-editor-save", filled = true) { onSave(current) }
        }
    }
}

@Composable
private fun NameField(text: String, onChange: (String) -> Unit) {
    val hint = stringResource(R.string.alarm_name)
    Box(Modifier.fillMaxWidth().background(Tokens.card, Tokens.cardShape).padding(horizontal = 16.dp, vertical = 14.dp)) {
        if (text.isEmpty()) AppText(hint, AppType.body, color = Tokens.dimText)
        BasicTextField(
            value = text,
            onValueChange = { onChange(it.take(AlarmIntents.LABEL_MAX)) },
            singleLine = true,
            textStyle = AppType.body.copy(color = Tokens.text),
            cursorBrush = SolidColor(Tokens.text),
            modifier = Modifier.fillMaxWidth().testTag("alarm-name").semantics { contentDescription = hint },
        )
    }
}

@Composable
private fun Pill(label: String, tag: String, filled: Boolean = false, color: Color = Tokens.text, onClick: () -> Unit) {
    Box(
        Modifier.testTag(tag)
            .background(if (filled) Tokens.text else Tokens.chip, Tokens.pillShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) { AppText(label, AppType.label, color = if (filled) Tokens.black else color) }
}

/** "Default", "Silent", or the chosen sound's title, read off the main thread. */
@Composable
private fun soundName(ringtone: String?): String {
    val context = LocalContext.current
    val default = stringResource(R.string.alarm_sound_default)
    val silent = stringResource(R.string.alarm_sound_silent)
    val chosen = stringResource(R.string.alarm_sound_chosen)
    val title by produceState<String?>(null, ringtone) {
        value = if (ringtone == null || ringtone == SILENT) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { RingtoneManager.getRingtone(context, Uri.parse(ringtone))?.getTitle(context) }.getOrNull()
            }
        }
    }
    return when (ringtone) {
        null -> default
        SILENT -> silent
        else -> title ?: chosen
    }
}

/** The system's alarm sound picker; tests pass their own [PickSound]. */
@Composable
fun rememberSoundPicker(): PickSound {
    // Lost with the process, as is the editor's draft it writes to.
    var onPicked by remember { mutableStateOf<((String?) -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult
        if (result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        @Suppress("DEPRECATION")
        val uri = data.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        val sound = when (uri) {
            null -> SILENT
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) -> null
            else -> uri.toString()
        }
        onPicked?.invoke(sound)
    }
    return remember(launcher) {
        { current, picked ->
            onPicked = picked
            launcher.launch(
                Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                    .putExtra(
                        RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                        when (current) {
                            null -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                            SILENT -> null
                            else -> Uri.parse(current)
                        },
                    ),
            )
        }
    }
}
