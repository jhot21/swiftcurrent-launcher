package me.jhot.swiftcurrent.ui.design

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import me.jhot.swiftcurrent.core.Target
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
// Legacy graphics cannot make the bitmap a source hands back.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RowIconsTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = Target.App("a/.Main")
    private var loads = 0
    private var shown by mutableStateOf<RowIcons?>(null)

    private fun icons(style: RowIconStyle, source: RowIconSource = RowIconSource { _, _, _ -> loads++; RowIcon(ImageBitmap(8, 8), false) }) =
        RowIcons(IconChoice(style), source, 8, Dispatchers.Unconfined)

    private fun show(target: Target? = app) = compose.setContent {
        CompositionLocalProvider(LocalRowIcons provides shown) { DotRow("Phone", target = target) }
    }

    private fun labelLeft() = compose.onNodeWithText("Phone").getUnclippedBoundsInRoot().left

    @Test
    fun an_icon_or_nothing_takes_the_dots_place_without_moving_the_label() {
        show()
        val withDot = labelLeft()
        compose.onNodeWithTag("row-icon").assertDoesNotExist()
        for (style in listOf(RowIconStyle.Apps, RowIconStyle.None)) {
            shown = icons(style)
            compose.waitForIdle()
            assertEquals(style.name, withDot, labelLeft())
        }
    }

    @Test
    fun an_icon_is_drawn_at_its_size_and_loaded_once() {
        shown = icons(RowIconStyle.Apps)
        show()
        compose.waitForIdle()
        val bounds = compose.onNodeWithTag("row-icon", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(28.dp.value, (bounds.right - bounds.left).value, 0.5f)
        shown!!.load(app)
        assertEquals(1, loads)
    }

    @Test
    fun a_row_with_no_icon_keeps_the_dot() {
        for (source in listOf(RowIconSource.None, RowIconSource { _, _, _ -> error("broken app") })) {
            assertEquals(null, icons(RowIconStyle.Apps, source).load(app).icon)
        }
        shown = icons(RowIconStyle.Apps, RowIconSource.None)
        show()
        compose.onNodeWithTag("row-icon", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun a_folder_is_never_asked_for() {
        shown = icons(RowIconStyle.Apps)
        show(Target.Folder)
        compose.waitForIdle()
        assertEquals(0, loads)
    }

    @Test
    fun an_unknown_stored_style_is_the_dot() = assertEquals(RowIconStyle.Dot, RowIconStyle.of("sparkles"))
}
