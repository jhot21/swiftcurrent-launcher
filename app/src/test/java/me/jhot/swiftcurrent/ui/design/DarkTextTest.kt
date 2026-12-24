package me.jhot.swiftcurrent.ui.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class DarkTextTest {
    @After
    fun restore() {
        Tokens.palette = Palette.Swiftcurrent
        Tokens.wallpaper = null
    }

    private fun contrast(a: Color, b: Color): Float {
        val (x, y) = a.luminance() to b.luminance()
        return (max(x, y) + 0.05f) / (min(x, y) + 0.05f)
    }

    /** Every theme on every background: text reads, and dots and filled buttons can be told apart. */
    @Test
    fun everyThemeReadsOnEveryPaleBackground() {
        val themes = Themes.IDS.filter { it != Themes.MATERIAL_YOU }
        val dots = DotColor.entries.map { it.id } + DotColor.THEME
        for (theme in themes) for (dot in dots) for (id in Backgrounds.PALE.keys) {
            val p = Backgrounds.apply(Themes.palette(theme, dot) { error("unused") }, id, darkText = true)
            val what = "$theme/$dot on $id"
            for (layer in listOf(p.background, p.surface, p.sheet, p.card)) {
                assertTrue("text, $what", contrast(p.text, layer) >= 7f)
                assertTrue("grey text, $what", contrast(p.dimText, layer) >= 3.5f)
            }
            assertTrue("dot, $what", contrast(p.dot, p.background) >= 1.8f)
            assertTrue("mark on a fill, $what", contrast(p.onFill, p.dot) >= 1.8f)
        }
    }

    @Test
    fun eachBackgroundHasAPalePartner() {
        assertEquals(listOf(Backgrounds.BLACK) + Backgrounds.COLORS.keys, Backgrounds.PALE.keys.toList())
    }

    @Test
    fun darkTextPutsAPaleVeilOverTheWallpaper() {
        Tokens.palette = Backgrounds.apply(Palette.Swiftcurrent, Backgrounds.WALLPAPER, darkText = true)
        Tokens.wallpaper = Wallpaper(0.55f, 0.7f)
        assertEquals(Color.White.copy(alpha = 0.55f), Tokens.homeFill)
    }
}
