package me.jhot.swiftcurrent.ui.design

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.Popup
import me.jhot.swiftcurrent.core.PopupRow
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.ui.home.PopupHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class SheetPushSheetsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val density get() = compose.activity.resources.displayMetrics.density

    /** A 100 dp block 50 dp under a 300 dp status area: the ceiling is 408 dp and the block can rise 50 dp. */
    private fun push() = SheetPush(gapPx = 8 * density, minRoomPx = MIN_SHEET_ROOM_DP * density).apply {
        placeBlock(top = 350 * density, bottom = 450 * density, statusTop = 300 * density, windowHeight = 891 * density)
    }

    private fun show(push: SheetPush, content: @Composable () -> Unit) =
        compose.setContent { CompositionLocalProvider(LocalSheetPush provides push, content = content) }

    @Composable
    private fun LongSheet() = LazySheetScaffold("Title", onDismiss = {}) {
        items(40) { AppText("Row $it", AppType.body, Modifier.height(48.dp)) }
    }

    private fun top(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot().top.value

    @Test fun a_long_sheet_stops_under_the_pushed_up_block() {
        val push = push()
        show(push) { LongSheet() }
        assertEquals(408f, top("sheet-surface"), 1f)
        assertEquals("fully pushed", 50f * density, push.shiftPx, 2f)
    }

    @Test fun with_the_feature_off_the_sheet_keeps_its_own_cap() {
        val push = push().apply { enabled = false }
        show(push) { LongSheet() }
        assertEquals(251f, top("sheet-surface"), 1f)
        assertEquals(0f, push.shiftPx, 0f)
    }

    @Test fun a_full_popup_stops_under_the_block_and_still_scrolls() {
        val push = push()
        val host = Entry(
            "h", Target.App("pkg.h/.Main"), customLabel = "Host",
            popup = Popup((1..40).map { PopupRow.Item(Entry("i$it", Target.App("pkg.i$it/.Main"), customLabel = "Item $it")) }),
        )
        show(push) { PopupHost(host, onDismiss = {}) }
        assertEquals(408f, top("popup-sheet"), 1f)
        assertEquals(50f * density, push.shiftPx, 2f)
        compose.onNodeWithTag("popup-line-39", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun the_block_follows_a_held_drag_and_a_closed_sheet_lets_go() {
        val push = push()
        var open by mutableStateOf(true)
        show(push) { if (open) LongSheet() }
        val rest = top("sheet-surface")
        val before = push.shiftPx
        val handle = compose.onNodeWithTag("sheet-handle", useUnmergedTree = true)
        handle.performTouchInput {
            down(center)
            moveBy(Offset(0f, 30 * density), delayMillis = 1_000)
        }
        compose.waitForIdle()
        val moved = (top("sheet-surface") - rest) * density
        assertTrue("sheet should have moved: $moved", moved > 0f)
        assertEquals(before - moved, push.shiftPx, 2f)
        handle.performTouchInput { advanceEventTime(500); up() }
        open = false
        compose.waitForIdle()
        assertEquals(0f, push.shiftPx, 0f)
    }
}
