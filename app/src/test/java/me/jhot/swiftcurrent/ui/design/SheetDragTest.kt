package me.jhot.swiftcurrent.ui.design

import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetDragTest {
    // A sheet dragged away keeps its offset; one that stays composed (the alarm editor) must come back at rest, or
    // it opens below the screen under a scrim that swallows every tap.
    @Test
    fun reset_bringsADraggedSheetBackToRest() {
        val drag = SheetDrag(TestScope(), 1f) {}
        drag.height = 800f
        drag.state.dispatchRawDelta(800f)
        assertEquals(800f, drag.offset, 0f)
        drag.reset()
        assertEquals(0f, drag.offset, 0f)
        assertEquals(1f, drag.scrimAlpha, 0f)
    }

    private fun page(armed: () -> Unit = {}) = SheetDrag(TestScope(), 1000f, 100f, armed) {}.apply { height = 800f }

    @Test
    fun aFixedDistance_decidesInsteadOfTheHeightFraction() {
        val d = page()
        d.dragBy(99f)
        assertFalse(d.closes(0f))
        d.dragBy(2f)
        assertTrue(d.closes(0f))
    }

    @Test
    fun aDownwardFlick_closesAShortDrag_unlessNotAllowed() {
        val d = page()
        d.dragBy(20f)
        assertTrue(d.closes(1500f))
        assertFalse(d.closes(1500f, flickAllowed = false))
    }

    @Test
    fun anUpwardFlick_cancelsEvenPastTheDistance() {
        val d = page()
        d.dragBy(300f)
        assertFalse(d.closes(-1500f))
    }

    @Test
    fun atRest_nothingCloses() {
        assertFalse(page().closes(5000f))
    }

    @Test
    fun crossingTheDistance_armsOncePerGesture() {
        var ticks = 0
        val d = page { ticks++ }
        d.dragBy(150f)
        d.dragBy(-100f)
        d.dragBy(100f)
        assertEquals(1, ticks)
        d.cancel()
        d.dragBy(-500f)
        d.dragBy(150f)
        assertEquals(2, ticks)
    }

    @Test
    fun aFlickClosingShortOfTheDistance_ticksAsItCloses() {
        var ticks = 0
        val d = page { ticks++ }
        d.dragBy(20f)
        assertEquals(0, ticks)
        d.release(1500f)
        assertEquals(1, ticks)
    }

    @Test
    fun aCloseThatAlreadyTicked_doesNotTickAgainOnRelease() {
        var ticks = 0
        val d = page { ticks++ }
        d.dragBy(200f)
        d.release(1500f)
        assertEquals(1, ticks)
    }

    @Test
    fun onceClosing_nothingElseMovesIt() {
        val d = page()
        d.dragBy(200f)
        d.release(0f)
        assertEquals(0f, d.dragBy(50f), 0f)
        d.cancel()
        assertTrue(d.closing)
        assertFalse(d.lock())
    }

    @Test
    fun dragBy_reportsWhatItApplied() {
        val d = page()
        assertEquals(30f, d.dragBy(30f), 0f)
        assertEquals(-30f, d.dragBy(-50f), 0f)
    }
}
