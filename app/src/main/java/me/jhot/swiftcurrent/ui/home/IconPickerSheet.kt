package me.jhot.swiftcurrent.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.core.IconChoices
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.IconPack
import me.jhot.swiftcurrent.ui.design.LazySheetScaffold
import me.jhot.swiftcurrent.ui.design.RowIcon
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.editor.Field

private const val PER_ROW = 5

/**
 * Picks an icon for one app, shortcut or folder: a glyph that comes with the launcher or one out of an installed pack.
 * [onPick] gets null for "back to the default", which is offered once something has been picked. [names] and [load]
 * block, and run on [io]; only the rows in view are loaded, as a pack holds thousands.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IconPickerSheet(
    title: String,
    picked: Boolean,
    builtins: List<String>,
    packs: List<IconPack>,
    names: (pack: String) -> List<String>,
    load: (choice: String) -> RowIcon?,
    io: CoroutineDispatcher,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    // Empty for the built-in ones.
    var source by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val all by produceState(emptyList<String>(), source) {
        value = emptyList()
        if (source.isNotEmpty()) value = withContext(io) { runCatching { names(source) }.getOrDefault(emptyList()) }
    }
    val wanted = query.trim().replace(' ', '_')
    val choices = if (source.isEmpty()) {
        builtins.map { it to IconChoices.builtin(it) }
    } else {
        all.filter { wanted.isEmpty() || it.contains(wanted, ignoreCase = true) }.map { it to IconChoices.pack(source, it) }
    }
    val reset = stringResource(R.string.icon_picker_reset)
    val builtinLabel = stringResource(R.string.icon_picker_builtin)
    val search = stringResource(R.string.icon_picker_search)
    LazySheetScaffold(title = title, onDismiss = onDismiss) {
        if (picked) {
            item { SheetCard(icon = null, title = reset, onClick = { onPick(null) }, modifier = Modifier.testTag("icon-reset")) }
        }
        if (packs.isNotEmpty()) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf(IconPack("", builtinLabel)) + packs).forEach { pack ->
                        val on = pack.packageName == source
                        AppText(
                            pack.label, AppType.body,
                            Modifier.testTag("icon-source-${pack.packageName}")
                                .selectable(selected = on, role = Role.Tab) {
                                    source = pack.packageName
                                    query = ""
                                }
                                .background(if (on) Tokens.dot else Tokens.card, Tokens.pillShape)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            color = if (on) Tokens.onFill else Tokens.text,
                        )
                    }
                }
            }
        }
        if (source.isNotEmpty()) {
            item {
                Field(
                    query, { query = it }, hint = search, label = search, tag = "icon-search",
                    keyboardType = KeyboardType.Text, ime = ImeAction.Done, onDone = {},
                )
            }
        }
        items(choices.chunked(PER_ROW), key = { it.first().second }) { line ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                line.forEach { (name, choice) -> Choice(name, choice, load, io) { onPick(choice) } }
                repeat(PER_ROW - line.size) { Box(Modifier.size(56.dp)) }
            }
        }
    }
}

@Composable
private fun Choice(name: String, choice: String, load: (String) -> RowIcon?, io: CoroutineDispatcher, onClick: () -> Unit) {
    val icon by produceState<RowIcon?>(null, choice) { value = withContext(io) { runCatching { load(choice) }.getOrNull() } }
    Box(
        Modifier.size(56.dp).testTag("icon-$choice").semantics { contentDescription = name.replace('_', ' ') }
            // A pack can name pictures it does not hold, and picking one would change nothing.
            .then(if (icon != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        icon?.let { Image(it.bitmap, null, Modifier.size(36.dp), colorFilter = if (it.tint) ColorFilter.tint(Tokens.text) else null) }
    }
}
