package me.jhot.swiftcurrent.clock.ui

import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.clock.SILENT
import me.jhot.swiftcurrent.clock.api.AlarmIntents
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.SheetDrag
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.dragSheet
import me.jhot.swiftcurrent.ui.design.rememberSheetDrag
import me.jhot.swiftcurrent.ui.design.sheetOffset
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.TextStyle

/** Asks for a sound, starting at the current one (null the default, [SILENT] none); nothing if cancelled. */
typealias PickSound = (current: String?, onPicked: (String?) -> Unit) -> Unit

/**
 * The editor of one alarm, as Clock's bottom sheet: the time and Edit, the weekday buttons, when it rings next with
 * Schedule alarm (a date), Pause alarm (dates, for a weekly alarm), name, sound and vibration, then Delete and Save.
 * Nothing is written until Save; Back, the scrim or a drag down discard the changes, as in Clock. [onDelete] is null for
 * an alarm not saved yet. [scheduleDate] and [pause] are the presenter's rules: null refuses the date. [upcoming] is the
 * date the draft would ring next. [visible] false slides the sheet away; it stays composed until it has gone.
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
    upcoming: (AlarmDraft) -> LocalDate? = { null },
    visible: Boolean = true,
    pickTime: PickTime = rememberTimePicker(),
    pickDate: PickDate = rememberDatePicker(formats.weekStart),
    pickRange: PickRange = rememberRangePicker(formats.weekStart),
    pickSound: PickSound = rememberSoundPicker(),
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    val current by rememberUpdatedState(draft)
    val editable = draft.event == null
    AlarmSheet(visible = visible, onDismiss = onDismiss, top = { drag ->
        Row(
            Modifier.fillMaxWidth().dragSheet(drag).padding(start = 36.dp, end = 36.dp, top = 16.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) { AlarmTimeText(draft.time, formats, AppType.alarmTime, AlarmLook.textOff) }
            if (editable) {
                AlarmPill(stringResource(R.string.alarm_edit), "alarm-editor-time") {
                    pickTime(current.time) { draft = current.copy(time = it) }
                }
            }
        }
    }) {
        Box(Modifier.testTag("alarm-editor"))
        if (editable) {
            WeekdayButtons(draft.days, formats) { day, on -> draft = current.withDay(day, on) }
        }
        StatusLine(draft, formats, today, upcoming(draft), editable, pickDate = { initialDate ->
            pickDate(initialDate, today) { picked -> scheduleDate(current, picked)?.let { draft = it } }
        }, onCancelDate = { draft = current.copy(date = null) })
        if (editable && draft.days.isNotEmpty()) {
            PauseRow(
                draft.pause,
                onPick = {
                    val paused = current.pause
                    // One range, as Clock's. It offers no day the presenter refuses, so nothing before today; a pause
                    // under way shows from today, and keeps its own start if today is still picked.
                    pickRange(pauseShown(paused, today), today) { picked ->
                        val range = pauseFrom(paused, today, picked)
                        pause(current, range.start, range.endInclusive)?.let { draft = it }
                    }
                },
                onCancel = { draft = current.copy(pause = null) },
            )
            GroupGap()
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NameRow(draft.label, first = true) { draft = current.copy(label = it) }
            OptionRow(
                icon = { bell(it) },
                title = stringResource(R.string.alarm_sound),
                shape = groupShape(first = false, last = false),
                modifier = Modifier.testTag("alarm-sound").clickable { pickSound(current.ringtone) { draft = current.copy(ringtone = it) } },
            ) { AppText(soundName(draft.ringtone), AppType.row, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            val vibrate = stringResource(R.string.alarm_vibrate)
            OptionRow(icon = { vibrate(it) }, title = vibrate, shape = groupShape(first = false, last = true)) {
                AlarmSwitch(draft.vibrate, vibrate, "alarm-vibrate", thumbOn = AlarmLook.onAccent, trackOff = AlarmLook.sheet) {
                    draft = current.copy(vibrate = it)
                }
            }
        }
        Spacer(Modifier.height(32.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (onDelete != null) {
                AlarmPill(stringResource(R.string.alarm_delete), "alarm-delete", color = Tokens.error, onClick = onDelete)
            } else {
                Box(Modifier)
            }
            AlarmPill(stringResource(R.string.alarm_save), "alarm-editor-save", background = AlarmLook.accent, color = AlarmLook.onAccent) {
                onSave(current)
            }
        }
    }
}

/**
 * Clock's sheet: full width, wrapping its content, over a scrim; it slides up as the scrim fades in, and back down on
 * [visible] false, Back, a tap on the scrim or a drag down on [top].
 */
@Composable
private fun AlarmSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    top: @Composable (SheetDrag) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = visible
    if (visible) BackHandler(onBack = onDismiss)
    val drag = rememberSheetDrag(onDismiss)
    // The sheet stays composed once closed, so a drag that dismissed it would leave it below the screen next time.
    LaunchedEffect(visible) { if (visible) drag.reset() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(state, enter = fadeIn(tween(SHEET_IN_MS)), exit = fadeOut(tween(SHEET_OUT_MS))) {
            Box(
                Modifier.fillMaxSize()
                    .background(AlarmLook.scrim.copy(alpha = AlarmLook.scrim.alpha * drag.scrimAlpha))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            )
        }
        AnimatedVisibility(
            state,
            Modifier.imePadding(),
            enter = slideInVertically(tween(SHEET_IN_MS, easing = LinearOutSlowInEasing)) { it },
            exit = slideOutVertically(tween(SHEET_OUT_MS, easing = FastOutLinearInEasing)) { it },
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .sheetOffset(drag)
                    .onSizeChanged { drag.height = it.height.toFloat() }
                    // Swallow taps so touches on the sheet itself never reach the scrim.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                    .background(AlarmLook.sheet, AlarmLook.sheetShape)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            ) {
                Box(Modifier.fillMaxWidth().dragSheet(drag).padding(top = 12.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width = 60.dp, height = 4.dp).testTag("sheet-handle").background(AlarmLook.handle, CircleShape))
                }
                top(drag)
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = AlarmLook.side),
                    content = content,
                )
            }
        }
    }
}

private const val SHEET_IN_MS = 375
private const val SHEET_OUT_MS = 175

/** Seven buttons from the week's first day: dark rounded squares, a lighter circle when picked. */
@Composable
private fun WeekdayButtons(days: Set<DayOfWeek>, formats: AlarmFormats, onChange: (DayOfWeek, Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (i in 0L until 7L) {
            val day = formats.weekStart.plus(i)
            val on = day in days
            val name = day.getDisplayName(TextStyle.FULL, formats.locale)
            Box(
                Modifier.weight(1f).height(48.dp).testTag("alarm-day-${day.name}")
                    .semantics { contentDescription = name }
                    .toggleable(on, role = Role.Checkbox) { onChange(day, it) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    if (on) Modifier.size(48.dp).background(AlarmLook.cardOn, CircleShape) else Modifier.fillMaxSize().background(AlarmLook.background, RoundedCornerShape(12.dp)),
                )
                AppText(day.getDisplayName(TextStyle.NARROW, formats.locale), AppType.row, color = if (on) AlarmLook.textOn else AlarmLook.textOff)
            }
        }
    }
}

/** "Upcoming alarm / Today" (or "Alarm is off") with Schedule alarm, or "Scheduled for ... / Edit" with Cancel. */
@Composable
private fun StatusLine(
    draft: AlarmDraft,
    formats: AlarmFormats,
    today: LocalDate,
    next: LocalDate?,
    editable: Boolean,
    /** Opens the date picker with that date picked, or none. */
    pickDate: (LocalDate?) -> Unit,
    onCancelDate: () -> Unit,
) {
    val date = draft.date
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.weight(1f).heightIn(min = 48.dp).then(
                if (date != null) Modifier.testTag("alarm-schedule").clickable { pickDate(date) } else Modifier,
            ).padding(start = 20.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            when {
                date != null -> {
                    AppText(stringResource(R.string.alarm_scheduled_for, formats.date.format(date)), AppType.row)
                    AppText(stringResource(R.string.alarm_edit), AppType.row)
                }
                !draft.enabled && draft.id != 0L -> AppText(stringResource(R.string.alarm_is_off), AppType.row)
                else -> {
                    AppText(stringResource(R.string.alarm_upcoming), AppType.row)
                    if (next != null) {
                        AppText(
                            when (next) {
                                today -> stringResource(R.string.alarm_today)
                                today.plusDays(1) -> stringResource(R.string.alarm_tomorrow)
                                else -> formats.date.format(next)
                            },
                            AppType.row,
                        )
                    }
                }
            }
        }
        if (editable) {
            Row(
                Modifier.heightIn(min = 48.dp)
                    .testTag(if (date != null) "alarm-schedule-cancel" else "alarm-schedule")
                    .clickable(role = Role.Button) { if (date != null) onCancelDate() else pickDate(null) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AlarmIcon { if (date != null) calendarCross(it) else calendarClock(it) }
                Spacer(Modifier.width(20.dp))
                AppText(stringResource(if (date != null) R.string.alarm_cancel else R.string.alarm_schedule), AppType.row)
            }
        }
    }
}

/** "Pause alarm" with a plus, or "Pause alarm Dec 7 – 9 / Edit" with Cancel. */
@Composable
private fun PauseRow(paused: ClosedRange<LocalDate>?, onPick: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("alarm-pause")
            // A background shape, not a clip: Robolectric's clip drops the touches of what is inside (Cancel).
            .background(AlarmLook.row, RoundedCornerShape(AlarmLook.groupRadius))
            .clickable(onClick = onPick)
            .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AlarmIcon { alarmClock(it) }
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            if (paused == null) {
                AppText(stringResource(R.string.alarm_pause), AppType.row)
            } else {
                AppText(stringResource(R.string.alarm_paused, dateRange(context, paused)), AppType.row)
                AppText(stringResource(R.string.alarm_edit), AppType.row)
            }
        }
        if (paused == null) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { AlarmIcon(Tokens.text) { plus(it) } }
        } else {
            AlarmPill(stringResource(R.string.alarm_cancel), "alarm-pause-cancel", onClick = onCancel)
        }
    }
}

/** "Dec 7 – 9", as Clock writes a pause. */
private fun dateRange(context: Context, range: ClosedRange<LocalDate>): String {
    fun noon(date: LocalDate) = date.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR or DateUtils.FORMAT_UTC
    return DateUtils.formatDateRange(context, noon(range.start), noon(range.endInclusive), flags)
}

/** Corners of a row in a group: round outside, nearly square where rows meet. */
private fun groupShape(first: Boolean, last: Boolean): RoundedCornerShape {
    val outer = AlarmLook.groupRadius
    val inner = AlarmLook.innerRadius
    return RoundedCornerShape(
        topStart = if (first) outer else inner,
        topEnd = if (first) outer else inner,
        bottomStart = if (last) outer else inner,
        bottomEnd = if (last) outer else inner,
    )
}

/** A 48dp row of a group: an icon, a title, and a value or control at the end. */
@Composable
private fun OptionRow(
    icon: DrawScope.(Color) -> Unit,
    title: String,
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier,
    end: @Composable () -> Unit,
) {
    Row(
        // A background shape, not a clip, which in Robolectric drops the touches of what is inside.
        Modifier.fillMaxWidth().heightIn(min = 48.dp).background(AlarmLook.row, shape).then(modifier)
            // No padding above or below: the 48dp minimum makes the height, and the switch's 48dp touch box fits it.
            .padding(start = 20.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AlarmIcon(draw = icon)
        AppText(title, AppType.row, Modifier.padding(start = 16.dp, end = 16.dp), maxLines = 1)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { end() }
    }
}

/** "Alarm name" with the name typed in place at the end of the row; "Alarm" in grey until one is typed. */
@Composable
private fun NameRow(text: String, first: Boolean, onChange: (String) -> Unit) {
    val title = stringResource(R.string.alarm_name)
    val hint = stringResource(R.string.alarm_default_label)
    OptionRow(icon = { labelTag(it) }, title = title, shape = groupShape(first = first, last = false)) {
        Box(contentAlignment = Alignment.CenterEnd) {
            if (text.isEmpty()) AppText(hint, AppType.row, color = Tokens.dimText)
            BasicTextField(
                value = text,
                onValueChange = { onChange(it.take(AlarmIntents.LABEL_MAX)) },
                singleLine = true,
                textStyle = AppType.row.copy(color = Tokens.text, textAlign = TextAlign.End),
                cursorBrush = SolidColor(Tokens.text),
                modifier = Modifier.fillMaxWidth().testTag("alarm-name").semantics { contentDescription = title },
            )
        }
    }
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
