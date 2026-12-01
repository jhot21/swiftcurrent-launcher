package me.jhot.swiftcurrent.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.core.CustomEngine
import me.jhot.swiftcurrent.search.Scopes
import me.jhot.swiftcurrent.shell.Browser
import me.jhot.swiftcurrent.ui.design.SettingsPage
import me.jhot.swiftcurrent.ui.design.Toggle
import me.jhot.swiftcurrent.ui.search.labelOf

/** Which engine the editor is open on; this stands for one not yet made. */
private const val NEW = ""

/** The web search engines: the built-in ones, which can be switched off, and the owner's, which can be edited. */
@Composable
fun SearchEnginesPage(
    engines: List<CustomEngine>,
    /** Bangs of the built-ins switched off. */
    disabled: Set<String>,
    onEnabled: (bang: String, on: Boolean) -> Unit,
    onSave: (CustomEngine) -> Unit,
    onDelete: (id: String) -> Unit,
    /** Null until they have been listed. */
    browsers: List<Browser>? = emptyList(),
    /** Browsers chosen for the built-ins, by bang. */
    builtInBrowsers: Map<String, String> = emptyMap(),
    onBrowser: (bang: String, pkg: String?) -> Unit = { _, _ -> },
) {
    // Saved, so a rotation keeps the sheet; a screen lock re-creates everything and so drops it.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    // The built-in whose browser is being picked.
    var picking by rememberSaveable { mutableStateOf<String?>(null) }

    @Composable
    fun opensIn(bang: String, chosen: String?) = browserName(browsers, chosen)?.let { stringResource(R.string.engines_row, bang, it) } ?: bang
    val builtIns = Scopes.web.map { Triple(it.bang, stringResource(labelOf(it)), opensIn(it.bang, builtInBrowsers[it.bang])) }
    val own = engines.map { it to opensIn(it.bang, it.browser) }
    val add = stringResource(R.string.engines_add)
    Box(Modifier.fillMaxSize().testTag("settings-search-engines")) {
        SettingsPage(title = stringResource(R.string.settings_engines)) {
            builtIns.forEach { (bang, name, description) ->
                row(
                    icon = {}, title = name, description = description, onClick = { picking = bang }, modifierTag = "engine-$bang",
                    opensMore = true,
                    trailing = { Toggle(bang !in disabled, name, "toggle-engine-$bang") { on -> onEnabled(bang, on) } },
                )
            }
            own.forEach { (engine, description) ->
                row(icon = {}, title = engine.label, description = description, onClick = { editing = engine.id }, modifierTag = "engine-${engine.id}")
            }
            row(icon = {}, title = add, onClick = { editing = NEW }, modifierTag = "engine-add")
        }
        picking?.let { bang ->
            BrowserPickerSheet(
                browsers = browsers,
                chosen = builtInBrowsers[bang],
                onPick = { picking = null; onBrowser(bang, it) },
                onDismiss = { picking = null },
            )
        }
        editing?.let { id ->
            val stored = engines.firstOrNull { it.id == id }
            if (id == NEW || stored != null) {
                EngineEditorSheet(
                    stored = stored,
                    others = engines,
                    browsers = browsers,
                    onSave = { editing = null; onSave(it) },
                    onDelete = { editing = null; onDelete(id) },
                    onDismiss = { editing = null },
                )
            }
        }
    }
}
