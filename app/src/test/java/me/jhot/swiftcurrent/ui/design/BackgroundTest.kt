package me.jhot.swiftcurrent.ui.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundTest {
    private val base = Palette.Swiftcurrent

    @After
    fun restore() {
        Tokens.wallpaper = null
    }

    @Test
    fun blackAndUnknownIdsChangeNothing() {
        assertEquals(base, Backgrounds.apply(base, Backgrounds.BLACK))
        assertEquals(base, Backgrounds.apply(base, "tartan"))
    }

    @Test
    fun aColorBackgroundLiftsEverySurfaceAboveIt() {
        val p = Backgrounds.apply(base, "navy")
        assertEquals(Backgrounds.COLORS.getValue("navy"), p.background)
        val steps = listOf(p.background, p.surface, p.sheet, p.card, p.chip).map { it.luminance() }
        assertEquals(steps.sorted(), steps)
        assertEquals(steps.size, steps.toSet().size)
        assertEquals(base.text, p.text)
    }

    /** The default grey is lost over a picture. */
    @Test
    fun overAWallpaperTheGreyTextIsLighter() {
        val p = Backgrounds.apply(base, Backgrounds.WALLPAPER)
        assertTrue(p.dimText.luminance() > base.dimText.luminance())
        assertEquals(base.background, p.background)
    }

    @Test
    fun onlyTheWallpaperHasADarkness() {
        assertNull(Backgrounds.wallpaper(Backgrounds.BLACK, 40, 70))
        assertEquals(Wallpaper(0.4f, 0.7f), Backgrounds.wallpaper(Backgrounds.WALLPAPER, 40, 70))
        assertEquals(Wallpaper(0.8f, 1f), Backgrounds.wallpaper(Backgrounds.WALLPAPER, 500, 500))
        assertEquals(Wallpaper(0f, 0f), Backgrounds.wallpaper(Backgrounds.WALLPAPER, -1, -1))
    }

    @Test
    fun fillsAreSolidWithoutAWallpaper() {
        assertEquals(Tokens.background, Tokens.homeFill)
        assertEquals(Tokens.surface, Tokens.pageFill(Tokens.surface))
        Tokens.wallpaper = Wallpaper(0.4f, 0.7f)
        assertEquals(Color.Black.copy(alpha = 0.4f), Tokens.homeFill)
        assertEquals(Tokens.surface.copy(alpha = 0.7f), Tokens.pageFill(Tokens.surface))
    }
}
