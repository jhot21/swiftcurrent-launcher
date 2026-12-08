package me.jhot.swiftcurrent.ui.design

import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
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
}
