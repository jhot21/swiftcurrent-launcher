package me.jhot.swiftcurrent.ui.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/** One color per role. [Swiftcurrent] is the app's own look and the default. */
data class Palette(
    /** The bottom layer: Home, Search and the alarm list. */
    val background: Color,
    val surface: Color,
    val sheet: Color,
    val card: Color,
    /** A chip on [card]. The same value as [popupRule] on purpose: no lighter surface exists, and a chip is not a rule. */
    val chip: Color,
    val popupRule: Color,
    val text: Color,
    val dimText: Color,
    val dot: Color,
    /** Text and borders that say something is wrong with what the owner set up or typed. */
    val error: Color,
    /** Text and marks on a [dot] or [text] fill: Save, Done, a picked chip, a switch that is on. */
    val onFill: Color,
) {
    companion object {
        val Swiftcurrent = Palette(
            background = Color(0xFF000000),
            surface = Color(0xFF121212),
            sheet = Color(0xFF161616),
            card = Color(0xFF2C2C2C),
            chip = Color(0xFF3A3A3A),
            popupRule = Color(0xFF3A3A3A),
            text = Color(0xFFF2F2F2),
            dimText = Color(0xFF9A9A9A),
            dot = Color(0xFFC9C9C9),
            error = Color(0xFFE5534B),
            onFill = Color(0xFF000000),
        )
    }
}

object Tokens {
    /** The colors in use. Snapshot state, so what reads a color is drawn again when it changes. */
    var palette by mutableStateOf(Palette.Swiftcurrent)

    /** Set while the system wallpaper shows behind the launcher. */
    var wallpaper by mutableStateOf<Wallpaper?>(null)

    /** Whether the colors in use are dark text on pale surfaces. */
    val darkText: Boolean get() = text.luminance() < 0.5f

    /** What Home paints behind itself. */
    val homeFill: Color get() = wallpaper?.let { (if (darkText) Color.White else Color.Black).copy(alpha = it.home) } ?: background

    /** What the app list and search paint behind themselves, [color] being theirs without a wallpaper. */
    fun pageFill(color: Color): Color = wallpaper?.let { color.copy(alpha = it.page) } ?: color

    val background: Color get() = palette.background
    val surface: Color get() = palette.surface
    val sheet: Color get() = palette.sheet
    val card: Color get() = palette.card
    val chip: Color get() = palette.chip
    val text: Color get() = palette.text
    val dimText: Color get() = palette.dimText
    val dot: Color get() = palette.dot
    val error: Color get() = palette.error
    val onFill: Color get() = palette.onFill

    val sheetShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    val cardShape = RoundedCornerShape(16.dp)
    val pillShape = RoundedCornerShape(percent = 50)

    val pageGutter = 24.dp

    // Home and the app list, measured from Niagara's captures (1080px at 420dpi): text starts at 48dp, the dot at
    // 63dp and a row's label at 111dp. Settings and editors keep the narrower pageGutter.
    val homeGutter = 48.dp
    val rowDotInset = 15.dp
    val rowDotGap = 38.dp

    /** One line of Home or the app list, and the dot that leads every such row (and the editor's). */
    val rowHeight = 56.dp
    val rowIconSize = 28.dp
    val dotSize = 10.dp

    /** The "download again" mark beside an archived app, and its distance from the label on Home. */
    val archivedIconSize = 14.dp
    val archivedIconGap = 12.dp

    /** The app list leaves more room before the mark than Home does. */
    val listArchivedGap = 24.dp

    // The app list's floating search button.
    val searchButtonSize = 56.dp
    val searchButtonBottom = 24.dp
    val searchIconSize = 22.dp

    /** Space the editor list puts between rows; the drag handle needs it to know the row pitch. */
    val editorRowGap = 16.dp

    // Pop-up card (swipe right on an item): a floating card, not a sheet.
    val popupShape = cardShape
    val popupScrim = Color(0x66000000)
    val popupTopOffset = 96.dp
    val popupRule: Color get() = palette.popupRule
    val popupCardPadding = 12.dp
    val popupRowPaddingH = pageGutter
    val popupRowPaddingV = 12.dp
    val popupDotGap = 24.dp
}
