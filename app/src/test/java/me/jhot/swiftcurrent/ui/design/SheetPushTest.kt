package me.jhot.swiftcurrent.ui.design

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import org.junit.Assert.assertEquals
import org.junit.Test

class SheetPushTest {
    private fun push(windowHeight: Float = 900f) = SheetPush(gapPx = 8f, minRoomPx = 400f).apply {
        placeBlock(top = 300f, bottom = 400f, statusTop = 50f, windowHeight = windowHeight)
    }

    private fun SheetPush.sheet(key: Any, top: Float) = report(key, top) { 0f }

    @Test fun withNoSheetTheBlockRestsAndTheCeilingSitsBelowThePushedUpBlock() {
        val push = push()
        assertEquals(0f, push.shiftPx, 0f)
        assertEquals(158f, push.ceilingPx, 0f)
    }

    @Test fun theBlockMovesOnlyAsFarAsTheSheetNeeds() {
        val push = push()
        push.sheet("a", 500f)
        assertEquals(0f, push.shiftPx, 0f)
        push.sheet("a", 350f)
        assertEquals(58f, push.shiftPx, 0f)
        push.sheet("a", 0f)
        assertEquals("never above the status bar", 250f, push.shiftPx, 0f)
    }

    @Test fun theHighestSheetWinsAndClosingItSettlesToTheOther() {
        val push = push()
        push.sheet("under", 350f)
        push.sheet("over", 200f)
        assertEquals(208f, push.shiftPx, 0f)
        push.remove("over")
        assertEquals(58f, push.shiftPx, 0f)
    }

    @Test fun aBlockThatChangesHeightWithASheetOpenIsMeasuredAgain() {
        val push = push()
        push.sheet("a", 350f)
        push.placeBlock(top = 250f, bottom = 400f, statusTop = 50f, windowHeight = 900f)
        assertEquals(58f, push.shiftPx, 0f)
        assertEquals(208f, push.ceilingPx, 0f)
    }

    @Test fun offWhenTheRoomUnderThePushedUpBlockIsBelowTheMinimum() {
        assertEquals(158f, push(windowHeight = 558f).ceilingPx, 0f)
        val small = push(windowHeight = 557f)
        small.sheet("a", 200f)
        assertEquals(0f, small.shiftPx, 0f)
        assertEquals(0f, small.ceilingPx, 0f)
    }

    @Test fun aBlockAboveTheStatusBarDoesNotThrow() {
        val push = push()
        push.placeBlock(top = 40f, bottom = 140f, statusTop = 50f, windowHeight = 900f)
        push.sheet("a", 100f)
        assertEquals(0f, push.shiftPx, 0f)
    }

    @Test fun disabledIsTheSameAsOff() {
        val push = push()
        push.sheet("a", 200f)
        push.enabled = false
        assertEquals(0f, push.shiftPx, 0f)
        assertEquals(0f, push.ceilingPx, 0f)
    }

    @Test fun aDragMovesTheBlockWithoutANewReport() {
        val push = push()
        var drag by mutableFloatStateOf(0f)
        push.report("a", 200f) { drag }
        assertEquals(208f, push.shiftPx, 0f)
        drag = 100f
        assertEquals(108f, push.shiftPx, 0f)
    }
}
