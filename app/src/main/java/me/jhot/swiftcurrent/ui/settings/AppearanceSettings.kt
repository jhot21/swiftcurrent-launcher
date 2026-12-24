package me.jhot.swiftcurrent.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.DotColor
import me.jhot.swiftcurrent.ui.design.DotRow
import me.jhot.swiftcurrent.ui.design.Palette
import me.jhot.swiftcurrent.ui.design.SettingsPage
import me.jhot.swiftcurrent.ui.design.Themes
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.checkGlyph

/**
 * The color theme and the dot color. The sample at the top is drawn in the colors in use, so a tap shows at once.
 * [materialYou] is the palette that theme would give now, for its swatch.
 */
@Composable
fun AppearanceSettings(
    theme: String,
    dot: String,
    materialYou: Palette,
    onTheme: (String) -> Unit,
    onDot: (String) -> Unit,
) {
    val names = mapOf(
        Themes.SWIFTCURRENT to stringResource(R.string.theme_swiftcurrent),
        Themes.MATERIAL_YOU to stringResource(R.string.theme_you),
        "warm" to stringResource(R.string.theme_warm),
        "amber" to stringResource(R.string.theme_amber),
        "green" to stringResource(R.string.theme_green),
        "blue" to stringResource(R.string.theme_blue),
    )
    val dotNames = mapOf(
        DotColor.THEME to stringResource(R.string.dot_theme),
        DotColor.Coral.id to stringResource(R.string.dot_coral),
        DotColor.Orange.id to stringResource(R.string.dot_orange),
        DotColor.Yellow.id to stringResource(R.string.dot_yellow),
        DotColor.Green.id to stringResource(R.string.dot_green),
        DotColor.Blue.id to stringResource(R.string.dot_blue),
        DotColor.Purple.id to stringResource(R.string.dot_purple),
    )
    val youDesc = stringResource(R.string.theme_you_desc)
    val themeSection = stringResource(R.string.appearance_theme_section)
    val dotSection = stringResource(R.string.appearance_dot_section)
    // Ids this version does not know read as the defaults, so the page marks what is really in use.
    val shownTheme = if (theme in Themes.IDS) theme else Themes.SWIFTCURRENT
    val shownDot = if (DotColor.entries.any { it.id == dot }) dot else DotColor.THEME
    Box(Modifier.fillMaxSize().testTag("settings-appearance")) {
        SettingsPage(title = stringResource(R.string.settings_appearance)) {
            custom { Sample() }
            section(themeSection)
            Themes.IDS.forEach { id ->
                val colors = Themes.palette(id, DotColor.THEME) { materialYou }
                row(
                    icon = { Swatch(colors.dot, colors.text) },
                    title = names.getValue(id),
                    description = if (id == Themes.MATERIAL_YOU) youDesc else null,
                    onClick = { onTheme(id) },
                    modifierTag = "theme-$id",
                    trailing = if (id == shownTheme) {
                        { Box(Modifier.size(20.dp).testTag("theme-chosen-$id").checkGlyph(Tokens.text, 2.dp)) }
                    } else {
                        null
                    },
                )
            }
            section(dotSection)
            custom {
                val own = Themes.palette(shownTheme, DotColor.THEME) { materialYou }.dot
                Dots(listOf(DotColor.THEME to own) + DotColor.entries.map { it.id to it.color }, shownDot, dotNames, onDot)
            }
        }
    }
}

/** A few lines as Home draws them. */
@Composable
private fun Sample() {
    Column(
        Modifier.padding(horizontal = Tokens.pageGutter).fillMaxWidth()
            .testTag("appearance-sample")
            .background(Tokens.background, Tokens.cardShape)
            .padding(20.dp),
    ) {
        AppText(stringResource(R.string.appearance_sample_date), AppType.body)
        AppText(stringResource(R.string.appearance_sample_event), AppType.body, color = Tokens.dimText)
        DotRow(stringResource(R.string.appearance_sample_first), Modifier.height(44.dp).padding(top = 8.dp))
        DotRow(stringResource(R.string.appearance_sample_second), Modifier.height(36.dp))
    }
}

@Composable
private fun Swatch(fill: Color, ring: Color) {
    Box(Modifier.size(28.dp).border(2.dp, ring, CircleShape).padding(7.dp).background(fill, CircleShape))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Dots(colors: List<Pair<String, Color>>, selected: String, names: Map<String, String>, onDot: (String) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = Tokens.pageGutter, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        colors.forEach { (id, color) ->
            val name = names.getValue(id)
            Box(
                Modifier.size(48.dp).testTag("dot-$id")
                    .semantics { contentDescription = name }
                    .selectable(selected = id == selected, role = Role.RadioButton) { onDot(id) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(36.dp).then(if (id == selected) Modifier.border(2.dp, Tokens.text, CircleShape) else Modifier)
                        .padding(6.dp).background(color, CircleShape),
                )
            }
        }
    }
}
