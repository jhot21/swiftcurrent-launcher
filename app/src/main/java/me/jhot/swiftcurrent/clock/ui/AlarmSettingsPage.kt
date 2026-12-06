package me.jhot.swiftcurrent.clock.ui

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.clock.AlarmVolume
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.VolumeButtons
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens
import java.time.DayOfWeek
import java.time.Duration
import java.time.format.TextStyle
import java.util.Locale

/**
 * The choices each setting offers, as Clock's (ref 14b-14f). "Never" for Silence after is left out: the engine ends
 * every ring at its silence deadline and arms a backstop for it, and a ring with no end is not designed. Clock's
 * "Dismiss alarm with" is left out too: only Tap exists here.
 */
internal object AlarmChoices {
    val silenceAfter: List<Duration> = listOf(1L, 5, 10, 15, 20, 25).map(Duration::ofMinutes)
    val snooze: List<Duration> = (1L..30).map(Duration::ofMinutes)

    /** Zero is "Never": full volume at once. */
    val crescendo: List<Duration> = listOf(Duration.ZERO) + (5L..60 step 5).map(Duration::ofSeconds)
    val volumeButtons: List<VolumeButtons> = listOf(VolumeButtons.CONTROL, VolumeButtons.SNOOZE, VolumeButtons.STOP, VolumeButtons.NOTHING)
    val weekStart: List<DayOfWeek> = listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY, DayOfWeek.MONDAY)
}

private enum class Choice { SILENCE, SNOOZE, CRESCENDO, VOLUME_BUTTONS, WEEK_START }

/**
 * Clock's alarm settings page over the list: Silence after, Snooze length, the alarm volume, Gradually increase volume,
 * Volume buttons during alarm and Start week on. A choice opens a dialog of options that applies on a tap, as Clock's.
 * [volume] null leaves the slider out.
 */
@Composable
fun AlarmSettingsPage(
    settings: Settings,
    volume: AlarmVolume?,
    onChange: ((Settings) -> Settings) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val res = LocalContext.current.resources
    val locale = LocalLocale.current.platformLocale
    val list = rememberLazyListState()
    val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    var open by rememberSaveable { mutableStateOf<Choice?>(null) }
    Box(
        Modifier.fillMaxSize().testTag("alarm-settings").background(AlarmLook.background)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
    ) {
        Column(Modifier.fillMaxSize()) {
            // The large title scrolls away into the toolbar, as Clock's collapsing one does (ref 14c).
            Row(
                Modifier.fillMaxWidth().background(if (scrolled) AlarmLook.cardOff else AlarmLook.background)
                    .windowInsetsPadding(WindowInsets.statusBars).height(64.dp).padding(start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val back = stringResource(R.string.alarm_settings_back)
                Box(
                    Modifier.size(48.dp).testTag("alarm-settings-back").semantics { contentDescription = back }
                        .clip(CircleShape).clickable(role = Role.Button, onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) { AlarmIcon(Tokens.text) { backArrow(it) } }
                if (scrolled) AppText(stringResource(R.string.alarm_settings), AppType.toolbar, Modifier.padding(start = 20.dp))
            }
            LazyColumn(Modifier.fillMaxSize().testTag("alarm-settings-list"), state = list) {
                item {
                    AppText(
                        stringResource(R.string.alarm_settings), AppType.title,
                        Modifier.padding(start = 24.dp, top = 56.dp, bottom = 40.dp),
                    )
                }
                item {
                    AppText(
                        stringResource(R.string.alarm_settings_section), AppType.label,
                        Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = AlarmLook.accent,
                    )
                }
                item { SettingRow(R.string.alarm_silence_after, minutes(res, settings.silenceAfter), "setting-silence") { open = Choice.SILENCE } }
                item { SettingRow(R.string.alarm_snooze_length, minutes(res, settings.snooze), "setting-snooze") { open = Choice.SNOOZE } }
                if (volume != null) item { VolumeRow(volume) }
                item { SettingRow(R.string.alarm_crescendo, seconds(res, settings.crescendo), "setting-crescendo") { open = Choice.CRESCENDO } }
                item {
                    SettingRow(R.string.alarm_volume_buttons, stringResource(buttonsLabel(settings.volumeButtons)), "setting-volume-buttons") {
                        open = Choice.VOLUME_BUTTONS
                    }
                }
                item { SettingRow(R.string.alarm_week_start, dayName(settings.weekStart, locale), "setting-week-start") { open = Choice.WEEK_START } }
                item { Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars).height(24.dp)) }
            }
        }
    }
    val close = { open = null }
    when (open) {
        Choice.SILENCE -> ChoiceDialog(
            R.string.alarm_silence_after, AlarmChoices.silenceAfter.map { minutes(res, it) }, AlarmChoices.silenceAfter.indexOf(settings.silenceAfter), close,
        ) { i -> onChange { it.copy(silenceAfter = AlarmChoices.silenceAfter[i]) } }
        Choice.SNOOZE -> ChoiceDialog(
            R.string.alarm_snooze_length, AlarmChoices.snooze.map { minutes(res, it) }, AlarmChoices.snooze.indexOf(settings.snooze), close,
        ) { i -> onChange { it.copy(snooze = AlarmChoices.snooze[i]) } }
        Choice.CRESCENDO -> ChoiceDialog(
            R.string.alarm_crescendo, AlarmChoices.crescendo.map { seconds(res, it) }, AlarmChoices.crescendo.indexOf(settings.crescendo), close,
        ) { i -> onChange { it.copy(crescendo = AlarmChoices.crescendo[i]) } }
        Choice.VOLUME_BUTTONS -> ChoiceDialog(
            R.string.alarm_volume_buttons, AlarmChoices.volumeButtons.map { res.getString(buttonsLabel(it)) },
            AlarmChoices.volumeButtons.indexOf(settings.volumeButtons), close,
        ) { i -> onChange { it.copy(volumeButtons = AlarmChoices.volumeButtons[i]) } }
        Choice.WEEK_START -> ChoiceDialog(
            R.string.alarm_week_start, AlarmChoices.weekStart.map { dayName(it, locale) }, AlarmChoices.weekStart.indexOf(settings.weekStart), close,
        ) { i -> onChange { it.copy(weekStart = AlarmChoices.weekStart[i]) } }
        null -> Unit
    }
}

@Composable
private fun SettingRow(title: Int, value: String, tag: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().testTag(tag).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 72.dp).padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        AppText(stringResource(title), AppType.body, color = AlarmLook.textOn)
        AppText(value, AppType.row, Modifier.testTag("$tag-value"), color = AlarmLook.textOff)
    }
}

/** The alarm stream's slider, read again on each return to the page since the volume keys may have moved it. */
@Composable
private fun VolumeRow(volume: AlarmVolume) {
    val min = volume.min
    val max = volume.max.coerceAtLeast(min + 1)
    var level by remember { mutableFloatStateOf((volume.get() ?: max).toFloat()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) volume.get()?.let { level = it.toFloat() } }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AlarmIcon(AlarmLook.icon) { alarmClock(it) }
        Spacer(Modifier.width(32.dp))
        Column(Modifier.weight(1f)) {
            AppText(stringResource(R.string.alarm_volume), AppType.body, color = AlarmLook.textOn)
            val label = stringResource(R.string.alarm_volume)
            AlarmPickerTheme {
                Slider(
                    value = level,
                    onValueChange = {
                        val step = Math.round(it)
                        if (step.toFloat() != level) volume.set(step)
                        level = step.toFloat()
                    },
                    valueRange = min.toFloat()..max.toFloat(),
                    steps = (max - min - 1).coerceAtLeast(0),
                    // Clock's slider shows no step marks.
                    colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
                    modifier = Modifier.testTag("setting-volume").semantics { contentDescription = label },
                )
            }
        }
    }
}

/** Clock's single-choice dialog: the options as radio rows; a tap applies and closes, Cancel only closes. */
@Composable
private fun ChoiceDialog(title: Int, options: List<String>, selected: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    // Wider than the platform's dialog, as Clock's: 26dp from each side (ref 14e).
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        AlarmPickerTheme {
            Column(
                Modifier.padding(horizontal = 26.dp, vertical = 40.dp).fillMaxWidth().testTag("choice-dialog").background(Tokens.card, RoundedCornerShape(28.dp))
                    .padding(top = 24.dp, bottom = 12.dp),
            ) {
                AppText(stringResource(title), AppType.toolbar, Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp), color = AlarmLook.textOn)
                LazyColumn(Modifier.weight(1f, fill = false).testTag("choice-list"), state = rememberLazyListState((selected - 2).coerceAtLeast(0))) {
                    itemsIndexed(options) { i, option ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("choice-$i")
                                .selectable(selected = i == selected, role = Role.RadioButton) {
                                    onPick(i)
                                    onDismiss()
                                }
                                .padding(horizontal = 24.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = i == selected, onClick = null)
                            Spacer(Modifier.width(24.dp))
                            AppText(option, AppType.body, color = AlarmLook.textOn)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Spacer(Modifier.weight(1f))
                    PickerButton(stringResource(R.string.alarm_cancel), "choice-cancel", onClick = onDismiss)
                }
            }
        }
    }
}

private fun minutes(res: Resources, d: Duration) = d.toMinutes().toInt().let { res.getQuantityString(R.plurals.alarm_set_minutes, it, it) }

private fun seconds(res: Resources, d: Duration): String =
    if (d.isZero) res.getString(R.string.alarm_never) else d.seconds.toInt().let { res.getQuantityString(R.plurals.alarm_seconds, it, it) }

private fun buttonsLabel(v: VolumeButtons) = when (v) {
    VolumeButtons.CONTROL -> R.string.alarm_volume_control
    VolumeButtons.SNOOZE -> R.string.alarm_volume_snooze
    VolumeButtons.STOP -> R.string.alarm_volume_dismiss
    VolumeButtons.NOTHING -> R.string.alarm_volume_nothing
}

private fun dayName(day: DayOfWeek, locale: Locale) = day.getDisplayName(TextStyle.FULL, locale)

/** A left arrow: back. */
internal fun DrawScope.backArrow(color: Color) {
    val w = size.width
    val stroke = w * 0.09f
    drawLine(color, Offset(w * 0.2f, w * 0.5f), Offset(w * 0.82f, w * 0.5f), stroke, StrokeCap.Round)
    drawLine(color, Offset(w * 0.2f, w * 0.5f), Offset(w * 0.46f, w * 0.24f), stroke, StrokeCap.Round)
    drawLine(color, Offset(w * 0.2f, w * 0.5f), Offset(w * 0.46f, w * 0.76f), stroke, StrokeCap.Round)
}
