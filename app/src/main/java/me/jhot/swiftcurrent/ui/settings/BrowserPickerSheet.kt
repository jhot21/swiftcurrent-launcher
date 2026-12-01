package me.jhot.swiftcurrent.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.shell.Browser
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.SheetScaffold
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.checkGlyph
import me.jhot.swiftcurrent.ui.design.linkGlyph

private const val ICON_PX = 96

/**
 * The name of the browser [chosen]; one that is not on the phone reads as the default, which is what opens.
 * Null while the browsers are not listed yet and one is chosen: it cannot be named, and is not the default.
 */
@Composable
internal fun browserName(browsers: List<Browser>?, chosen: String?): String? = when {
    chosen == null -> stringResource(R.string.browser_default)
    browsers == null -> null
    else -> browsers.firstOrNull { it.packageName == chosen }?.label ?: stringResource(R.string.browser_default)
}

/** Which browser an engine's searches open in; null is the default one. */
@Composable
internal fun BrowserPickerSheet(browsers: List<Browser>?, chosen: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val marked = chosen?.takeIf { pkg -> browsers?.any { it.packageName == pkg } != false }
    SheetScaffold(title = stringResource(R.string.engine_open_in), onDismiss = onDismiss) {
        BrowserChoice(
            title = stringResource(R.string.browser_default),
            tag = "browser-default",
            selected = marked == null,
            onClick = { onPick(null) },
        ) { Box(Modifier.size(24.dp).linkGlyph(Tokens.text, 2.dp)) }
        browsers.orEmpty().forEach { browser ->
            BrowserChoice(
                title = browser.label,
                tag = "browser-${browser.packageName}",
                selected = marked == browser.packageName,
                onClick = { onPick(browser.packageName) },
            ) {
                // One browser's broken icon must not take the sheet down; its row just stays plain.
                val bitmap = remember(browser.icon) { runCatching { browser.icon?.toBitmap(ICON_PX, ICON_PX)?.asImageBitmap() }.getOrNull() }
                bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.size(32.dp)) }
            }
        }
    }
}

@Composable
private fun BrowserChoice(title: String, tag: String, selected: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    SheetCard(
        icon = icon,
        title = title,
        onClick = onClick,
        modifier = Modifier.testTag(tag).semantics { this.selected = selected },
        trailing = if (selected) ({ Box(Modifier.size(20.dp).checkGlyph(Tokens.text, 2.dp)) }) else null,
    )
}
