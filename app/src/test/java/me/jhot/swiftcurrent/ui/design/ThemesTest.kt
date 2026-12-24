package me.jhot.swiftcurrent.ui.design

import androidx.compose.ui.graphics.Color
import me.jhot.swiftcurrent.core.Backup
import me.jhot.swiftcurrent.core.ImportResult
import me.jhot.swiftcurrent.core.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ThemesTest {
    private val you = Palette.Swiftcurrent.copy(text = Color.Red, dot = Color.Green)
    private fun palette(theme: String, dot: String = DotColor.THEME) = Themes.palette(theme, dot) { you }

    @Test
    fun aNewInstallHasTheOwnersLook() {
        assertEquals(Palette.Swiftcurrent, palette(Settings().theme, Settings().dot))
    }

    /** A backup from a newer version, or one edited by hand. */
    @Test
    fun unknownIdsFallBackToTheDefault() {
        assertEquals(Palette.Swiftcurrent, palette("neon", "plaid"))
    }

    @Test
    fun aDotColorChangesOnlyTheDot() {
        val changed = palette("swiftcurrent", "coral")
        assertEquals(Color(0xFFFF6B6B), changed.dot)
        assertEquals(Palette.Swiftcurrent, changed.copy(dot = Palette.Swiftcurrent.dot))
    }

    @Test
    fun materialYouComesFromTheSupplierAndTakesADotColorToo() {
        assertEquals(you, palette("you"))
        assertEquals(Color(0xFFFF6B6B), palette("you", "coral").dot)
    }

    @Test
    fun everyThemeHasItsOwnLook() {
        val all = Themes.IDS.map { palette(it) }
        assertEquals(all.size, all.toSet().size)
        assertNotEquals(0, all.size)
    }

    @Test
    fun aBlobWithTheOldDotColorStillLoads() {
        val result = Backup.import("""{"version":1,"settings":{"dotColor":4291414473,"theme":"amber"}}""")
        assertEquals("amber", (result as ImportResult.Ok).data.settings.theme)
    }
}
