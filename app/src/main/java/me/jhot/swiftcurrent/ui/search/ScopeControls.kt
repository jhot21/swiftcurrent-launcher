package me.jhot.swiftcurrent.ui.search

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.search.Scope
import me.jhot.swiftcurrent.search.Scopes
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens

/** What a scope is called: the owner's name for an engine of theirs, else the built-in's string. */
@Composable
internal fun nameOf(scope: Scope): String = (scope as? Scope.Web)?.name ?: stringResource(labelOf(scope))

@StringRes
internal fun labelOf(scope: Scope): Int = when (scope) {
    Scopes.Apps -> R.string.search_scope_apps
    Scopes.Shortcuts -> R.string.search_scope_shortcuts
    Scopes.Contacts -> R.string.search_scope_contacts
    Scopes.Events -> R.string.search_scope_events
    Scopes.Kagi -> R.string.search_scope_kagi
    Scopes.DuckDuckGo -> R.string.search_scope_duckduckgo
    // A scope added without a name here fails its test rather than borrowing another's.
    else -> error("no label for ${scope.bang}")
}

private const val CLEAR_MARK = "×"

/** The scope in force, inside the search bar: its name, and a cross that clears it. */
@Composable
internal fun ScopePill(label: String, onClick: () -> Unit, onClear: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.search_scope_pill, label)
    val clear = stringResource(R.string.search_scope_clear)
    Row(modifier.clip(Tokens.pillShape).background(Tokens.chip), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .weight(1f, fill = false)
                .testTag("scope-pill")
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description }
                .padding(start = 10.dp, top = 2.dp, bottom = 2.dp),
        ) {
            // The description above says it all, so the bare name is not read a second time.
            AppText(label, style = AppType.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clearAndSetSemantics {})
        }
        Box(
            Modifier
                .testTag("scope-clear")
                .clickable(role = Role.Button, onClick = onClear)
                .semantics { contentDescription = clear }
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            AppText(CLEAR_MARK, style = AppType.label, color = Tokens.dimText, modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

/** Every scope to choose from. Not focusable, so the keyboard stays up under it. */
@Composable
internal fun ScopeMenu(scopes: List<Scope>, barBottom: Int, onPick: (Scope) -> Unit, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val below = with(density) { MENU_DROP.roundToPx() }
    // The owner's engines can make the list longer than the room above the keyboard; it scrolls in what there is.
    val room = LocalWindowInfo.current.containerSize.height - WindowInsets.ime.getBottom(density) - barBottom
    val most = with(density) { room.toDp() - MENU_GAP }.coerceAtLeast(MENU_LEAST)
    Popup(offset = IntOffset(0, below), onDismissRequest = onDismiss, properties = PopupProperties(focusable = false, dismissOnClickOutside = false)) {
        Column(
            Modifier
                .testTag("scope-menu")
                .width(MENU_WIDTH)
                .heightIn(max = most)
                .clip(Tokens.cardShape)
                .background(Tokens.card)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
        ) {
            scopes.forEach { scope ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .testTag("scope-option-${scope.bang}")
                        .clickable(role = Role.Button) { onPick(scope) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppText(
                        nameOf(scope), style = AppType.body, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                    )
                    AppText(scope.bang, style = AppType.body, color = Tokens.dimText)
                }
            }
        }
    }
}

/** How far below the top of the bar's text the menu starts: past the bar itself. */
private val MENU_DROP = 44.dp
private val MENU_WIDTH = 220.dp
private val MENU_GAP = 16.dp
private val MENU_LEAST = 120.dp
