package me.jhot.swiftcurrent.ui.home

import android.Manifest
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.context.DefaultMeldModes
import me.jhot.swiftcurrent.context.WifiProblem
import me.jhot.swiftcurrent.core.Condition
import me.jhot.swiftcurrent.core.ConditionEval
import me.jhot.swiftcurrent.core.ContextState
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens

/** The kinds of condition a favorite can be given, each behind its own runtime permission. */
enum class ConditionKind(val permission: String, @StringRes val label: Int, val tag: String) {
    Bluetooth(Manifest.permission.BLUETOOTH_CONNECT, R.string.conditions_kind_bluetooth, "condition-add-bluetooth"),
    Meld(DefaultMeldModes.PERMISSION, R.string.conditions_kind_meld, "condition-add-meld"),
    Wifi(Manifest.permission.ACCESS_FINE_LOCATION, R.string.conditions_kind_wifi, "condition-add-wifi"),
}

// The only red in the launcher; it marks a condition that can never match.

/** Adds [c] unless the list already has one about the same thing with the same polarity. */
internal fun List<Condition>.adding(c: Condition): List<Condition> =
    if (any { it.whenTrue == c.whenTrue && it.sameSubjectAs(c) }) this else this + c

/** Puts [c] at [index] and drops any other that is now about the same thing with the same polarity. */
private fun List<Condition>.replacing(index: Int, c: Condition): List<Condition> =
    mapIndexedNotNull { i, old -> c.takeIf { i == index } ?: old.takeUnless { it.whenTrue == c.whenTrue && it.sameSubjectAs(c) } }

/** Staged conditions outlive an activity recreation like the name draft; they are not parcelable, so they go as JSON. */
internal val ConditionsSaver: Saver<List<Condition>?, String> = run {
    val serializer = ListSerializer(Condition.serializer())
    Saver(save = { list -> list?.let { Json.encodeToString(serializer, it) } }, restore = { Json.decodeFromString(serializer, it) })
}

/**
 * The "Show when..." part of the edit sheet: a card per condition with its polarity and a remove
 * button, then "Add condition". [adding] is whether the kind choice is open. Edits go to [onChange];
 * the sheet stages them until Save.
 */
@Composable
internal fun ConditionsSection(
    conditions: List<Condition>,
    context: ContextState,
    adding: Boolean,
    onChange: (List<Condition>) -> Unit,
    onAddingChange: (Boolean) -> Unit,
    onAdd: (ConditionKind) -> Unit,
    wifiProblem: WifiProblem?,
    onAllowLocation: () -> Unit,
    onOpenLocationSettings: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().testTag("conditions-section"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AppText(stringResource(R.string.conditions_title), AppType.label, Modifier.padding(start = 4.dp, top = 8.dp), color = Tokens.dimText)
        if (conditions.isEmpty()) {
            AppText(stringResource(R.string.conditions_always), AppType.label, Modifier.padding(start = 4.dp), color = Tokens.dimText)
        }
        // Keyed by position: cards neither animate nor hold state of their own, so a shift after a remove is harmless.
        conditions.forEachIndexed { i, c ->
            key(i) {
                ConditionCard(
                    index = i, condition = c, broken = ConditionEval.isBroken(c, context),
                    onPolarity = { v -> onChange(conditions.mapIndexed { k, old -> if (k == i) old.withPolarity(v) else old }) },
                    onRemove = { onChange(conditions.filterIndexed { k, _ -> k != i }) },
                ) {
                    if (c is Condition.Wifi) {
                        WifiCardExtras(
                            condition = c, now = context.wifi, nearby = context.nearby, problem = wifiProblem,
                            onChange = { new -> onChange(conditions.replacing(i, new)) },
                            onAllow = onAllowLocation, onOpenLocationSettings = onOpenLocationSettings,
                        )
                    }
                }
            }
        }
        if (conditions.isNotEmpty()) {
            AppText(stringResource(R.string.conditions_all_must_hold), AppType.label, Modifier.padding(start = 4.dp), color = Tokens.dimText)
        }
        Pill(stringResource(R.string.conditions_add), "condition-add", selected = adding) { onAddingChange(!adding) }
        if (adding) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ConditionKind.entries.forEach { kind -> Pill(stringResource(kind.label), kind.tag) { onAdd(kind) } }
            }
        }
    }
}

@Composable
private fun Pill(text: String, tag: String, selected: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.testTag(tag)
            .background(if (selected) Tokens.dot else Tokens.card, Tokens.pillShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) { AppText(text, AppType.body, color = if (selected) Tokens.onFill else Tokens.text) }
}

@Composable
private fun ConditionCard(
    index: Int,
    condition: Condition,
    broken: Boolean,
    onPolarity: (Boolean) -> Unit,
    onRemove: () -> Unit,
    /** What only one kind of condition shows, under the toggle. */
    extra: @Composable () -> Unit,
) {
    val text = condition.cardText()
    val removeLabel = stringResource(R.string.conditions_remove)
    Row(
        Modifier.fillMaxWidth().testTag("condition-$index")
            .background(Tokens.card, Tokens.cardShape)
            .then(if (broken) Modifier.border(1.5.dp, Tokens.error, Tokens.cardShape) else Modifier)
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppText(stringResource(R.string.conditions_card, text.kind, text.subject), AppType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val problem = text.brokenMessage
            if (broken && problem != null) {
                AppText(stringResource(problem), AppType.label, color = Tokens.error)
            }
            SegmentToggle(
                options = listOf(true to text.on, false to text.off), selected = condition.whenTrue,
                tag = { "condition-toggle-$index" }, onSelect = onPolarity,
            )
            extra()
        }
        // A Wi-Fi card grows rows with crosses of their own, so its cross stays up by the title.
        val top = if (condition is Condition.Wifi) Modifier.align(Alignment.Top) else Modifier
        RemoveButton(removeLabel, "condition-remove-$index", top, onRemove)
    }
}

/** A pill with one choice of a few filled in. [optionTag] names each choice for tests. */
@Composable
internal fun <T> SegmentToggle(
    options: List<Pair<T, String>>,
    selected: T,
    tag: () -> String,
    onSelect: (T) -> Unit,
    optionTag: (T) -> String? = { null },
) {
    Row(Modifier.testTag(tag()).background(Tokens.sheet, Tokens.pillShape).padding(3.dp).selectableGroup()) {
        for ((value, label) in options) {
            val chosen = value == selected
            Box(
                Modifier
                    .then(optionTag(value)?.let { Modifier.testTag(it) } ?: Modifier)
                    .background(if (chosen) Tokens.dot else Color.Transparent, Tokens.pillShape)
                    .selectable(selected = chosen, role = Role.RadioButton, onClick = { if (!chosen) onSelect(value) })
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) { AppText(label, AppType.label, color = if (chosen) Tokens.onFill else Tokens.dimText) }
        }
    }
}

/** The cross that removes a row. */
@Composable
internal fun RemoveButton(label: String, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.testTag(tag).size(48.dp)
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(14.dp)) {
            val w = 1.6.dp.toPx()
            drawLine(Tokens.dimText, Offset(w, w), Offset(size.width - w, size.height - w), w, StrokeCap.Round)
            drawLine(Tokens.dimText, Offset(size.width - w, w), Offset(w, size.height - w), w, StrokeCap.Round)
        }
    }
}
