package me.jhot.swiftcurrent.ui.search

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.ui.design.SheetDrag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListPullTest {
    private val drag = SheetDrag(TestScope(), 1000f, 100f) {}.apply { height = 800f }
    private val pull = ListPull(drag)
    private val finger = NestedScrollSource.UserInput
    private val fling = NestedScrollSource.SideEffect

    private fun down(y: Float) = Offset(0f, y)

    private fun scrolled(y: Float) = pull.onPostScroll(down(y), Offset.Zero, finger)

    private fun leftOver(y: Float) = pull.onPostScroll(Offset.Zero, down(y), finger)

    private fun flick() = Velocity(0f, 1500f)

    @Test
    fun a_drag_the_list_scrolls_never_moves_the_page() {
        pull.onFingerDown()
        repeat(50) { scrolled(40f) }
        assertEquals(0f, drag.offset, 0f)
    }

    @Test
    fun leftover_at_the_top_moves_the_page_and_is_consumed() {
        pull.onFingerDown()
        assertEquals(down(40f), leftOver(40f))
        assertEquals(40f, drag.offset, 0f)
    }

    @Test
    fun dragging_up_returns_the_page_before_the_list_scrolls() {
        pull.onFingerDown()
        leftOver(40f)
        assertEquals(down(-40f), pull.onPreScroll(down(-60f), finger))
        assertEquals(0f, drag.offset, 0f)
        assertEquals(Offset.Zero, pull.onPreScroll(down(-60f), finger))
    }

    @Test
    fun a_fling_never_moves_the_page() {
        pull.onFingerDown()
        leftOver(40f)
        assertEquals(Offset.Zero, pull.onPreScroll(down(-30f), fling))
        assertEquals(Offset.Zero, pull.onPostScroll(Offset.Zero, down(30f), fling))
        assertEquals(40f, drag.offset, 0f)
    }

    @Test
    fun a_gesture_that_scrolled_the_list_cannot_close_by_flick() = runTest {
        pull.onFingerDown()
        scrolled(30f)
        leftOver(20f)
        pull.onPreFling(flick())
        assertFalse(drag.closing)

        pull.onFingerDown()
        leftOver(20f)
        pull.onPreFling(flick())
        assertTrue(drag.closing)
    }

    @Test
    fun release_with_the_page_down_takes_the_fling() = runTest {
        pull.onFingerDown()
        assertEquals(Velocity.Zero, pull.onPreFling(flick()))
        leftOver(20f)
        assertEquals(flick(), pull.onPreFling(flick()))
    }

    // TalkBack scrolls, Page Up/Down and the mouse wheel look like a finger but never fling.
    @Test
    fun scrolls_with_no_finger_down_do_nothing() = runTest {
        assertEquals(Offset.Zero, leftOver(40f))
        assertEquals(0f, drag.offset, 0f)
        scrolled(30f)
        pull.onFingerDown()
        leftOver(20f)
        pull.onPreFling(flick())
        assertTrue(drag.closing)
    }

    @Test
    fun one_event_part_scrolled_part_leftover() {
        pull.onFingerDown()
        pull.onPostScroll(down(60f), down(30f), finger)
        assertEquals(30f, drag.offset, 0f)
    }

    @Test
    fun after_scrolling_to_the_top_distance_still_closes() = runTest {
        pull.onFingerDown()
        scrolled(30f)
        leftOver(120f)
        pull.onPreFling(Velocity.Zero)
        assertTrue(drag.closing)
    }

    @Test
    fun a_cancelled_gesture_never_closes() = runTest {
        pull.onFingerDown()
        leftOver(200f)
        pull.onFingerUp(cancelled = true)
        pull.onPreFling(Velocity.Zero)
        assertFalse(drag.closing)
    }

    @Test
    fun while_closing_the_list_gets_nothing() = runTest {
        drag.lock()
        assertEquals(down(-30f), pull.onPreScroll(down(-30f), finger))
        assertEquals(down(30f), pull.onPreScroll(down(30f), fling))
        assertEquals(flick(), pull.onPreFling(flick()))
    }

    @Test
    fun alpha_is_half_at_the_close_distance_and_gone_at_the_bottom() {
        assertEquals(1f, pageAlpha(0f, 100f, 800f), 0f)
        assertEquals(0.5f, pageAlpha(100f, 100f, 800f), 0f)
        assertEquals(0.25f, pageAlpha(450f, 100f, 800f), 0f)
        assertEquals(0f, pageAlpha(800f, 100f, 800f), 0f)
        assertEquals(1f, pageAlpha(0f, 100f, 0f), 0f)
    }
}
