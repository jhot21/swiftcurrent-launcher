package me.jhot.swiftcurrent.ui.design

import androidx.compose.ui.graphics.Color
import me.jhot.swiftcurrent.clock.ui.AlarmLook
import me.jhot.swiftcurrent.clock.ui.RingLook
import me.jhot.swiftcurrent.clock.ui.pickerColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class PaletteTest {
    @After
    fun restore() {
        Tokens.palette = Palette.Swiftcurrent
    }

    /** The owner's look: it is the default, and a preset that must never drift. */
    @Test
    fun swiftcurrentPaletteIsTheOriginalLook() {
        assertEquals(
            Palette(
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
            ),
            Palette.Swiftcurrent,
        )
        assertEquals(Palette.Swiftcurrent, Tokens.palette)
    }

    /** A color copied once when its object loads would keep the old palette after a switch. */
    @Test
    fun everyColorFollowsThePalette() {
        // Read everything once first, so the objects are loaded under the default palette.
        AlarmLook.background
        RingLook.text
        fun c(n: Int) = Color(0xFF100000 + n)
        val p = Palette(c(1), c(2), c(3), c(4), c(5), c(6), c(7), c(8), c(9), c(10), c(11))
        Tokens.palette = p

        assertEquals(
            listOf(c(1), c(2), c(3), c(4), c(5), c(6), c(7), c(8), c(9), c(10), c(11)),
            listOf(
                Tokens.background, Tokens.surface, Tokens.sheet, Tokens.card, Tokens.chip, Tokens.popupRule,
                Tokens.text, Tokens.dimText, Tokens.dot, Tokens.error, Tokens.onFill,
            ),
        )
        with(AlarmLook) {
            assertEquals(
                listOf(p.background, p.chip, p.surface, p.text, p.dimText, p.dot, p.sheet, p.card, p.chip, p.dimText, p.dot, p.onFill, p.card),
                listOf(background, cardOn, cardOff, textOn, textOff, nameOn, sheet, row, pill, icon, accent, onAccent, snackbar),
            )
            assertEquals(p.dimText.copy(alpha = 0.7f), outline)
            assertEquals(p.dimText.copy(alpha = 0.7f), handle)
        }
        with(RingLook) {
            assertEquals(listOf(p.surface, p.text, p.dot, p.onFill, p.chip, p.dot), listOf(background, text, snooze, onSnooze, stop, onStop))
        }
        with(pickerColors()) {
            assertEquals(listOf(p.dot, p.card, p.background, p.text), listOf(primary, surface, background, onSurface))
        }
    }
}
