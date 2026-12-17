package me.jhot.swiftcurrent.ui.settings

import android.content.res.Resources
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.clock.AlarmVolume
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.VolumeButtons
import me.jhot.swiftcurrent.ui.design.SettingsPage
import me.jhot.swiftcurrent.ui.design.SettingsScope
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.SheetScaffold
import me.jhot.swiftcurrent.ui.design.StepSlider
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.checkGlyph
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

private enum class AlarmChoice { SILENCE, SNOOZE, CRESCENDO, VOLUME_BUTTONS, WEEK_START }

/**
 * Alarms: how long an alarm rings and snoozes, how loud it is, what the volume keys do and the day the week starts on.
 * A choice applies on a tap. [volume] null leaves the slider out.
 */
@Composable
fun AlarmsSettings(settings: Settings, volume: AlarmVolume?, onChange: ((Settings) -> Settings) -> Unit) {
    val res = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    var open by rememberSaveable { mutableStateOf<AlarmChoice?>(null) }
    val silenceTitle = stringResource(R.string.alarm_silence_after)
    val snoozeTitle = stringResource(R.string.alarm_snooze_length)
    val volumeTitle = stringResource(R.string.alarm_volume)
    val crescendoTitle = stringResource(R.string.alarm_crescendo)
    val buttonsTitle = stringResource(R.string.alarm_volume_buttons)
    val weekTitle = stringResource(R.string.alarm_week_start)
    Box(Modifier.fillMaxSize().testTag("settings-alarms")) {
        SettingsPage(title = stringResource(R.string.settings_alarms)) {
            choiceRow(silenceTitle, minutes(res, settings.silenceAfter), "setting-silence") { open = AlarmChoice.SILENCE }
            choiceRow(snoozeTitle, minutes(res, settings.snooze), "setting-snooze") { open = AlarmChoice.SNOOZE }
            if (volume != null) row(icon = {}, title = volumeTitle, trailing = { VolumeSlider(volume, volumeTitle) })
            choiceRow(crescendoTitle, seconds(res, settings.crescendo), "setting-crescendo") { open = AlarmChoice.CRESCENDO }
            choiceRow(buttonsTitle, res.getString(buttonsLabel(settings.volumeButtons)), "setting-volume-buttons") {
                open = AlarmChoice.VOLUME_BUTTONS
            }
            choiceRow(weekTitle, dayName(settings.weekStart, locale), "setting-week-start") { open = AlarmChoice.WEEK_START }
        }
        val close = { open = null }
        when (open) {
            AlarmChoice.SILENCE -> ChoiceSheet(
                silenceTitle, AlarmChoices.silenceAfter.map { minutes(res, it) },
                AlarmChoices.silenceAfter.indexOf(settings.silenceAfter), close,
            ) { i -> onChange { it.copy(silenceAfter = AlarmChoices.silenceAfter[i]) } }
            AlarmChoice.SNOOZE -> ChoiceSheet(
                snoozeTitle, AlarmChoices.snooze.map { minutes(res, it) }, AlarmChoices.snooze.indexOf(settings.snooze), close,
            ) { i -> onChange { it.copy(snooze = AlarmChoices.snooze[i]) } }
            AlarmChoice.CRESCENDO -> ChoiceSheet(
                crescendoTitle, AlarmChoices.crescendo.map { seconds(res, it) },
                AlarmChoices.crescendo.indexOf(settings.crescendo), close,
            ) { i -> onChange { it.copy(crescendo = AlarmChoices.crescendo[i]) } }
            AlarmChoice.VOLUME_BUTTONS -> ChoiceSheet(
                buttonsTitle, AlarmChoices.volumeButtons.map { res.getString(buttonsLabel(it)) },
                AlarmChoices.volumeButtons.indexOf(settings.volumeButtons), close,
            ) { i -> onChange { it.copy(volumeButtons = AlarmChoices.volumeButtons[i]) } }
            AlarmChoice.WEEK_START -> ChoiceSheet(
                weekTitle, AlarmChoices.weekStart.map { dayName(it, locale) },
                AlarmChoices.weekStart.indexOf(settings.weekStart), close,
            ) { i -> onChange { it.copy(weekStart = AlarmChoices.weekStart[i]) } }
            null -> Unit
        }
    }
}

/** A row showing its current [value], which a tap changes. */
private fun SettingsScope.choiceRow(title: String, value: String, tag: String, onClick: () -> Unit) {
    row(icon = {}, title = title, description = value, onClick = onClick, modifierTag = tag, descriptionTag = "$tag-value")
}

@Composable
private fun ChoiceSheet(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    SheetScaffold(title = title, onDismiss = onDismiss) {
        options.forEachIndexed { i, option ->
            SheetCard(
                icon = null,
                title = option,
                onClick = {
                    onPick(i)
                    onDismiss()
                },
                modifier = Modifier.testTag("choice-$i").semantics {
                    this.selected = i == selected
                    role = Role.RadioButton
                },
                trailing = if (i == selected) ({ Box(Modifier.size(20.dp).checkGlyph(Tokens.text, 2.dp)) }) else null,
            )
        }
    }
}

/** The alarm stream's slider, read again on each return to the page since the volume keys may have moved it. */
@Composable
private fun VolumeSlider(volume: AlarmVolume, label: String) {
    val min = volume.min
    val max = volume.max.coerceAtLeast(min + 1)
    var level by remember { mutableIntStateOf(volume.get() ?: max) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) volume.get()?.let { level = it } }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    Box(Modifier.width(140.dp)) {
        // The slider starts at zero, the stream at its own minimum.
        StepSlider(level - min, max - min, 1, label, "setting-volume") {
            volume.set(min + it)
            level = min + it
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
