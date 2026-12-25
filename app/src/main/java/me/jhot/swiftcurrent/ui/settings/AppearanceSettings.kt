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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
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
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Backgrounds
import me.jhot.swiftcurrent.ui.design.DotColor
import me.jhot.swiftcurrent.ui.design.DotRow
import me.jhot.swiftcurrent.ui.design.IconPack
import me.jhot.swiftcurrent.ui.design.Palette
import me.jhot.swiftcurrent.ui.design.RowIconStyle
import me.jhot.swiftcurrent.ui.design.SettingsPage
import me.jhot.swiftcurrent.ui.design.StepSlider
import me.jhot.swiftcurrent.ui.design.Themes
import me.jhot.swiftcurrent.ui.design.Toggle
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.checkGlyph

/**
 * The color theme, the dot color and the background. The sample at the top is drawn in the colors in use, so a tap shows at once.
 * [materialYou] is the palette that theme would give now, for its swatch.
 */
@Composable
fun AppearanceSettings(
    theme: String,
    dot: String,
    materialYou: Palette,
    onTheme: (String) -> Unit,
    onDot: (String) -> Unit,
    background: String = Backgrounds.BLACK,
    dim: Int = Backgrounds.DIM_DEFAULT,
    pageDim: Int = Backgrounds.PAGE_DIM_DEFAULT,
    onBackground: (String) -> Unit = {},
    onDim: (Int) -> Unit = {},
    onPageDim: (Int) -> Unit = {},
    onChangeWallpaper: () -> Unit = {},
    darkText: Boolean = false,
    veil: Int = Backgrounds.VEIL_DEFAULT,
    onDarkText: (Boolean) -> Unit = {},
    onVeil: (Int) -> Unit = {},
    rowIcons: String = RowIconStyle.Dot.id,
    onRowIcons: (String) -> Unit = {},
    /** Installed apps to draw the sample with, so it shows their icons; without any it has stand-in names. */
    sampleApps: List<Pair<String, Target>> = emptyList(),
    iconPacks: List<IconPack> = emptyList(),
    iconPack: String = "",
    tintIconPack: Boolean = false,
    onIconPack: (String) -> Unit = {},
    onTintIconPack: (Boolean) -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    hideStatusBar: Boolean = false,
    onHideStatusBar: (Boolean) -> Unit = {},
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
    val solidNames = mapOf(
        Backgrounds.BLACK to stringResource(if (darkText) R.string.background_paper else R.string.background_black),
        "slate" to stringResource(R.string.background_slate),
        "navy" to stringResource(R.string.background_navy),
        "forest" to stringResource(R.string.background_forest),
        "plum" to stringResource(R.string.background_plum),
        "wine" to stringResource(R.string.background_wine),
    )
    val backgroundSection = stringResource(R.string.appearance_background_section)
    val wallpaperTitle = stringResource(R.string.background_wallpaper)
    val wallpaperDesc = stringResource(R.string.background_wallpaper_desc)
    val changeTitle = stringResource(R.string.background_change_wallpaper)
    val homeDim = if (darkText) stringResource(R.string.background_veil, veil) else stringResource(R.string.background_dim, dim)
    val listDim = stringResource(if (darkText) R.string.background_page_veil else R.string.background_page_dim, pageDim)
    val darkTitle = stringResource(R.string.appearance_dark_text)
    val darkDesc = stringResource(R.string.appearance_dark_text_desc)
    val statusTitle = stringResource(R.string.appearance_hide_status_bar)
    val statusDesc = stringResource(R.string.appearance_hide_status_bar_desc)
    val shownBackground = when {
        background == Backgrounds.WALLPAPER || background in Backgrounds.COLORS -> background
        else -> Backgrounds.BLACK
    }
    val iconSection = stringResource(R.string.appearance_icons_section)
    val iconStyles = listOf(
        Triple(RowIconStyle.Dot, stringResource(R.string.icons_dot), null),
        Triple(RowIconStyle.None, stringResource(R.string.icons_none), null),
        Triple(RowIconStyle.Apps, stringResource(R.string.icons_apps), null),
        Triple(RowIconStyle.Themed, stringResource(R.string.icons_themed), stringResource(R.string.icons_themed_desc)),
    )
    val tintTitle = stringResource(R.string.icons_tint)
    val tintDesc = stringResource(R.string.icons_tint_desc)
    val packDesc = stringResource(R.string.icons_pack_desc)
    val shownStyle = RowIconStyle.of(rowIcons)
    val shownPack = iconPack.takeIf { shownStyle == RowIconStyle.Pack }
    val youDesc = stringResource(R.string.theme_you_desc)
    val themeSection = stringResource(R.string.appearance_theme_section)
    val dotSection = stringResource(R.string.appearance_dot_section)
    // Ids this version does not know read as the defaults, so the page marks what is really in use.
    val shownTheme = if (theme in Themes.IDS) theme else Themes.SWIFTCURRENT
    val shownDot = if (DotColor.entries.any { it.id == dot }) dot else DotColor.THEME
    Box(Modifier.fillMaxSize().testTag("settings-appearance")) {
        SettingsPage(title = stringResource(R.string.settings_appearance), state = listState) {
            custom { Sample(sampleApps) }
            section(themeSection)
            Themes.IDS.forEach { id ->
                val colors = Themes.palette(id, DotColor.THEME) { materialYou }
                    .let { if (darkText) Backgrounds.apply(it, Backgrounds.BLACK, darkText = true) else it }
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
            row(
                icon = {},
                title = darkTitle,
                description = darkDesc,
                onClick = { onDarkText(!darkText) },
                modifierTag = "dark-text",
                trailing = { Toggle(darkText, darkTitle, "toggle-dark-text", onDarkText) },
            )
            row(
                icon = {},
                title = statusTitle,
                description = statusDesc,
                onClick = { onHideStatusBar(!hideStatusBar) },
                modifierTag = "hide-status-bar",
                trailing = { Toggle(hideStatusBar, statusTitle, "toggle-hide-status-bar", onHideStatusBar) },
            )
            section(dotSection)
            custom {
                // Each swatch is the dot that choice would draw, darkened under dark text like the dot itself.
                val colors = (listOf(DotColor.THEME) + DotColor.entries.map { it.id }).map { id ->
                    val palette = Themes.palette(shownTheme, id) { materialYou }
                    id to Backgrounds.apply(palette, Backgrounds.BLACK, darkText).dot
                }
                Dots("dot", colors, shownDot, dotNames, onDot)
            }
            section(iconSection)
            iconStyles.forEach { (style, title, description) ->
                row(
                    icon = {},
                    title = title,
                    description = description,
                    onClick = { onRowIcons(style.id) },
                    modifierTag = "icons-${style.id}",
                    trailing = if (style == shownStyle) {
                        { Box(Modifier.size(20.dp).testTag("icons-chosen-${style.id}").checkGlyph(Tokens.text, 2.dp)) }
                    } else {
                        null
                    },
                )
            }
            iconPacks.forEach { pack ->
                row(
                    icon = {},
                    title = pack.label,
                    description = packDesc,
                    onClick = { onIconPack(pack.packageName) },
                    modifierTag = "pack-${pack.packageName}",
                    trailing = if (pack.packageName == shownPack) {
                        { Box(Modifier.size(20.dp).testTag("pack-chosen-${pack.packageName}").checkGlyph(Tokens.text, 2.dp)) }
                    } else {
                        null
                    },
                )
            }
            if (iconPacks.any { it.packageName == shownPack }) {
                row(
                    icon = {},
                    title = tintTitle,
                    description = tintDesc,
                    onClick = { onTintIconPack(!tintIconPack) },
                    modifierTag = "tint-pack",
                    trailing = { Toggle(tintIconPack, tintTitle, "toggle-tint-pack", onTintIconPack) },
                )
            }
            section(backgroundSection)
            custom {
                val solids = if (darkText) {
                    Backgrounds.PALE.toList()
                } else {
                    listOf(Backgrounds.BLACK to Color.Black) + Backgrounds.COLORS.toList()
                }
                Dots("bg", solids, shownBackground, solidNames, onBackground)
            }
            val onWallpaper = shownBackground == Backgrounds.WALLPAPER
            row(
                icon = {},
                title = wallpaperTitle,
                description = wallpaperDesc,
                onClick = { onBackground(Backgrounds.WALLPAPER) },
                modifierTag = "bg-wallpaper",
                trailing = if (onWallpaper) {
                    { Box(Modifier.size(20.dp).testTag("bg-chosen-wallpaper").checkGlyph(Tokens.text, 2.dp)) }
                } else {
                    null
                },
            )
            if (onWallpaper) {
                custom {
                    if (darkText) {
                        Darkness(homeDim, veil, Backgrounds.DIM_MAX, "dim", onVeil)
                    } else {
                        Darkness(homeDim, dim, Backgrounds.DIM_MAX, "dim", onDim)
                    }
                }
                custom { Darkness(listDim, pageDim, 100, "page-dim", onPageDim) }
                row(icon = {}, title = changeTitle, onClick = onChangeWallpaper, modifierTag = "bg-change")
            }
        }
    }
}

/** A few lines as Home draws them. */
@Composable
private fun Sample(apps: List<Pair<String, Target>>) {
    Column(
        Modifier.padding(horizontal = Tokens.pageGutter).fillMaxWidth()
            .testTag("appearance-sample")
            .background(Tokens.background, Tokens.cardShape)
            .padding(20.dp),
    ) {
        AppText(stringResource(R.string.appearance_sample_date), AppType.body)
        AppText(stringResource(R.string.appearance_sample_event), AppType.body, color = Tokens.dimText)
        val first = apps.getOrNull(0)
        val second = apps.getOrNull(1)
        DotRow(first?.first ?: stringResource(R.string.appearance_sample_first), Modifier.height(44.dp).padding(top = 8.dp), target = first?.second)
        DotRow(second?.first ?: stringResource(R.string.appearance_sample_second), Modifier.height(36.dp), target = second?.second)
    }
}

@Composable
private fun Swatch(fill: Color, ring: Color) {
    Box(Modifier.size(28.dp).border(2.dp, ring, CircleShape).padding(7.dp).background(fill, CircleShape))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Dots(kind: String, colors: List<Pair<String, Color>>, selected: String, names: Map<String, String>, onPick: (String) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = Tokens.pageGutter, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        colors.forEach { (id, color) ->
            val name = names.getValue(id)
            Box(
                Modifier.size(48.dp).testTag("$kind-$id")
                    .semantics { contentDescription = name }
                    .selectable(selected = id == selected, role = Role.RadioButton) { onPick(id) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(36.dp).then(if (id == selected) Modifier.border(2.dp, Tokens.text, CircleShape) else Modifier)
                        .padding(6.dp).background(color, CircleShape)
                        .then(if (kind == "bg") Modifier.border(1.dp, Tokens.dimText, CircleShape) else Modifier),
                )
            }
        }
    }
}

@Composable
private fun Darkness(label: String, value: Int, max: Int, tag: String, onValue: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Tokens.pageGutter, vertical = 8.dp)) {
        AppText(label, AppType.body)
        StepSlider(value = value, max = max, step = Backgrounds.STEP, label = label, tag = tag, onValue = onValue)
    }
}
