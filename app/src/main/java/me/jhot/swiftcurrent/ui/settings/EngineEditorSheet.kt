package me.jhot.swiftcurrent.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.core.CustomEngine
import me.jhot.swiftcurrent.search.Engines
import me.jhot.swiftcurrent.search.Problem
import me.jhot.swiftcurrent.shell.Browser
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.SheetScaffold
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.editor.Field
import java.util.UUID

private const val MAX_FIELD = 2_000

/** Adds an engine, or edits [stored]. Nothing is saved until Save, and only once nothing is wrong with it. */
@Composable
internal fun EngineEditorSheet(
    stored: CustomEngine?,
    others: List<CustomEngine>,
    browsers: List<Browser>?,
    onSave: (CustomEngine) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(stored?.label.orEmpty()) }
    var bang by rememberSaveable { mutableStateOf(stored?.bang.orEmpty()) }
    var aliases by rememberSaveable { mutableStateOf(stored?.aliases.orEmpty().joinToString(" ")) }
    var searchUrl by rememberSaveable { mutableStateOf(stored?.searchUrl.orEmpty()) }
    var suggestUrl by rememberSaveable { mutableStateOf(stored?.suggestUrl.orEmpty()) }
    var browser by rememberSaveable { mutableStateOf(stored?.browser) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    // The id is made once, so that what is checked and what is saved are the same engine.
    val id = rememberSaveable { stored?.id ?: UUID.randomUUID().toString() }
    // Nothing is called wrong before the owner has tried to save.
    var tried by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }

    val draft = CustomEngine(
        id = id,
        label = name.trim(),
        bang = bang.trim(),
        aliases = aliases.split(' ').filter { it.isNotBlank() },
        searchUrl = searchUrl.trim(),
        suggestUrl = suggestUrl.trim().ifEmpty { null },
        browser = browser,
    )
    val problems = if (tried) Engines.problems(draft, others) else emptySet()
    // With the keyboard up the form is scrolled, and what is wrong may be out of sight: a save that fails shows it.
    var failures by remember { mutableIntStateOf(0) }
    val firstWrong = remember { BringIntoViewRequester() }
    LaunchedEffect(failures) {
        if (failures == 0) return@LaunchedEffect
        // The line has to be laid out before it can be scrolled to.
        withFrameNanos {}
        firstWrong.bringIntoView()
    }
    fun save() {
        if (Engines.problems(draft, others).isEmpty()) {
            onSave(draft)
        } else {
            tried = true
            failures++
        }
    }
    // The topmost line in the form, which is the one to scroll to.
    val first = listOf<(Problem) -> Boolean>(
        { it is Problem.Name },
        { it is Problem.BangShape },
        { it is Problem.BangTaken },
        { it is Problem.SearchUrl },
        { it is Problem.SuggestUrl },
    ).firstNotNullOfOrNull { matches -> problems.firstOrNull(matches) }
    fun shown(problem: Problem) = if (problem == first) Modifier.bringIntoViewRequester(firstWrong) else Modifier
    fun clean(text: String) = text.filterNot { it.isISOControl() }.take(MAX_FIELD)

    if (confirming && stored != null) {
        SheetScaffold(title = stringResource(R.string.engine_delete_confirm, stored.label), onDismiss = { confirming = false }) {
            SheetCard(icon = null, title = stringResource(R.string.engine_delete), modifier = Modifier.testTag("engine-delete-yes"), onClick = onDelete)
            SheetCard(icon = null, title = stringResource(R.string.engine_delete_keep), modifier = Modifier.testTag("engine-delete-no"), onClick = { confirming = false })
        }
        return
    }

    if (choosing) {
        BrowserPickerSheet(browsers, browser, onPick = { browser = it; choosing = false }, onDismiss = { choosing = false })
        return
    }

    SheetScaffold(title = stored?.label ?: stringResource(R.string.engines_add), onDismiss = onDismiss) {
        EngineField(R.string.engine_name, name, { name = clean(it) }, "engine-name", KeyboardType.Text)
        if (Problem.Name in problems) Wrong(stringResource(R.string.engine_error_name), "engine-name-error", shown(Problem.Name))
        EngineField(R.string.engine_bang, bang, { bang = clean(it) }, "engine-bang", KeyboardType.Uri)
        EngineField(R.string.engine_aliases, aliases, { aliases = clean(it) }, "engine-aliases", KeyboardType.Uri)
        if (Problem.BangShape in problems) Wrong(stringResource(R.string.engine_error_bang), "engine-bang-error", shown(Problem.BangShape))
        problems.filterIsInstance<Problem.BangTaken>().forEach { Wrong(stringResource(R.string.engine_error_taken, it.bang), "engine-taken-error", shown(it)) }
        EngineField(R.string.engine_search_url, searchUrl, { searchUrl = clean(it) }, "engine-search-url", KeyboardType.Uri)
        Note(stringResource(R.string.engine_search_url_note))
        if (Problem.SearchUrl in problems) Wrong(stringResource(R.string.engine_error_url), "engine-search-url-error", shown(Problem.SearchUrl))
        EngineField(R.string.engine_suggest_url, suggestUrl, { suggestUrl = clean(it) }, "engine-suggest-url", KeyboardType.Uri, ImeAction.Done, ::save)
        Note(stringResource(R.string.engine_suggest_url_note))
        if (Problem.SuggestUrl in problems) Wrong(stringResource(R.string.engine_error_url), "engine-suggest-url-error", shown(Problem.SuggestUrl))
        SheetCard(
            icon = null,
            title = stringResource(R.string.engine_open_in),
            description = browserName(browsers, browser),
            modifier = Modifier.testTag("engine-open-in"),
            onClick = { choosing = true },
        )
        Box(
            Modifier.fillMaxWidth().testTag("engine-save")
                .background(Tokens.text, Tokens.pillShape)
                .clickable(role = Role.Button, onClick = ::save)
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) { AppText(stringResource(R.string.engine_save), AppType.body, color = Tokens.onFill) }
        if (stored != null) {
            SheetCard(icon = null, title = stringResource(R.string.engine_delete), modifier = Modifier.testTag("engine-delete"), onClick = { confirming = true })
        }
    }
}

@Composable
private fun EngineField(
    labelId: Int,
    value: String,
    onChange: (String) -> Unit,
    tag: String,
    keyboardType: KeyboardType,
    ime: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
) {
    val label = stringResource(labelId)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // A stored engine opens with every field filled, so the name stays above the field, not in it.
        // Hidden from screen readers: the field is already called this.
        AppText(label, AppType.label, Modifier.testTag("$tag-label").padding(start = 4.dp).semantics { hideFromAccessibility() }, color = Tokens.dimText)
        Field(value = value, onChange = onChange, hint = "", label = label, tag = tag, keyboardType = keyboardType, ime = ime, onDone = onDone)
    }
}

@Composable
private fun Note(text: String) = AppText(text, AppType.label, Modifier.padding(start = 4.dp), color = Tokens.dimText)

@Composable
private fun Wrong(text: String, tag: String, modifier: Modifier) = AppText(
    // Polite: said when it appears, without cutting off what the reader is already saying.
    text, AppType.label, modifier.testTag(tag).padding(start = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Tokens.error,
)
