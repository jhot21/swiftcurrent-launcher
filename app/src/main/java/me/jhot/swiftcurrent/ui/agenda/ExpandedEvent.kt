package me.jhot.swiftcurrent.ui.agenda

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens

private const val DESCRIPTION_LINES = 4

/**
 * What an open agenda event shows under its row: the [description], a chip per action and the event's alarms. With no
 * alarm the chips start with one that makes it; with one or more, the list takes its place.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpandedEvent(
    description: String?,
    actions: List<EventMenuItem>,
    alarms: List<EventAlarmItem>,
    canAlarm: Boolean,
    onAddAlarm: () -> Unit,
    onEditAlarm: (Long) -> Unit,
    onRemoveAlarm: (Long) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!description.isNullOrBlank()) Description(description.trim())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canAlarm && alarms.isEmpty()) {
                Chip(
                    stringResource(R.string.event_alarm_chip), "event-alarm-add", Tokens.dot, Tokens.onFill,
                    onClick = onAddAlarm,
                ) { AlarmGlyph(Tokens.onFill) }
            }
            for (action in actions) {
                Chip(action.label, action.tag, Tokens.chip, Tokens.text, action.onClick) { ItemGlyph(action.icon) }
            }
        }
        if (alarms.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Tokens.popupRule))
            AppText(stringResource(R.string.event_alarms_title), AppType.label)
            for (alarm in alarms) AlarmRow(alarm, onEdit = { onEditAlarm(alarm.id) }, onRemove = { onRemoveAlarm(alarm.id) })
            AddAnother(onAddAlarm)
        }
    }
}

/** Cut to a few lines, since a meeting invite can run for pages; a tap shows the rest. */
@Composable
private fun Description(text: String) {
    var whole by remember(text) { mutableStateOf(false) }
    var cut by remember(text) { mutableStateOf(false) }
    val tap = stringResource(if (whole) R.string.event_description_less else R.string.event_description_all)
    AppText(
        text, AppType.label,
        Modifier.fillMaxWidth().testTag("event-description")
            // A node of its own either way, or a screen reader reads it as part of the whole sheet.
            .then(if (cut || whole) Modifier.clickable(onClickLabel = tap) { whole = !whole } else Modifier.semantics(mergeDescendants = true) {}),
        maxLines = if (whole) Int.MAX_VALUE else DESCRIPTION_LINES,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (!whole) cut = it.hasVisualOverflow },
    )
}

@Composable
private fun Chip(label: String, tag: String, fill: Color, ink: Color, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Row(
        Modifier.clip(Tokens.pillShape).background(fill).testTag(tag)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        icon()
        AppText(label, AppType.label, color = ink)
    }
}

/** One alarm: its time and how it was set, which a tap changes, and a cross that removes it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlarmRow(alarm: EventAlarmItem, onEdit: () -> Unit, onRemove: () -> Unit) {
    val set = alarm.minutesBefore?.let { stringResource(R.string.event_alarm_before, it) } ?: alarm.date
    val detail = when {
        alarm.dropped -> stringResource(R.string.alarm_dropped)
        alarm.off -> stringResource(R.string.agenda_detail, set, stringResource(R.string.event_alarm_off))
        else -> set
    }
    val ink = if (alarm.off || alarm.dropped) Tokens.dimText else Tokens.text
    Row(
        Modifier.fillMaxWidth().clip(Tokens.cardShape).background(Tokens.chip).testTag("event-alarm-row"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlowRow(
            Modifier.weight(1f).testTag("event-alarm-edit")
                // A dropped row has nothing to tap, and still has to be read by itself.
                .then(if (alarm.dropped) Modifier.semantics(mergeDescendants = true) {} else Modifier.clickable(role = Role.Button, onClick = onEdit))
                .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            AppText(alarm.time, AppType.toolbar, Modifier.align(Alignment.CenterVertically), color = ink)
            AppText(detail, AppType.label, Modifier.align(Alignment.CenterVertically), color = ink)
        }
        val remove = stringResource(R.string.event_alarm_remove, alarm.time)
        Box(
            Modifier.padding(end = 4.dp).size(48.dp).clip(Tokens.pillShape).testTag("event-alarm-remove")
                .clickable(role = Role.Button, onClick = onRemove)
                .semantics { contentDescription = remove },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(14.dp)) {
                val w = 1.6.dp.toPx()
                drawLine(Tokens.text, Offset.Zero, Offset(size.width, size.height), w)
                drawLine(Tokens.text, Offset(size.width, 0f), Offset(0f, size.height), w)
            }
        }
    }
}

@Composable
private fun AddAnother(onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(Tokens.cardShape).border(1.dp, Tokens.popupRule, Tokens.cardShape)
            .testTag("event-alarm-add-more")
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp),
        contentAlignment = Alignment.Center,
    ) { AppText(stringResource(R.string.event_alarm_add), AppType.label) }
}
