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
import me.jhot.swiftcurrent.core.UserShortcut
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
        shown!!.load(app, "a/.Main")
        assertEquals(1, loads)
    }

    @Test
    fun a_row_with_no_icon_keeps_the_dot() {
        for (source in listOf(RowIconSource.None, RowIconSource { _, _, _ -> error("broken app") })) {
            assertEquals(null, icons(RowIconStyle.Apps, source).load(app, "a/.Main").icon)
        }
        shown = icons(RowIconStyle.Apps, RowIconSource.None)
        show()
        compose.onNodeWithTag("row-icon", useUnmergedTree = true).assertDoesNotExist()
    }

    /** A source that notes which hand-picked or built-in icons it was asked for. */
    private val asked = mutableListOf<String>()
    private val picking = object : RowIconSource {
        override fun load(target: Target, choice: IconChoice, sizePx: Int) = RowIcon(ImageBitmap(8, 8), false).also { loads++ }

        override fun custom(choice: String, tintPack: Boolean, sizePx: Int): RowIcon? {
            asked += choice
            return if (choice.endsWith("gone")) null else RowIcon(ImageBitmap(8, 8), true)
        }
    }

    @Test
    fun a_folder_gets_the_folder_glyph_with_icons_and_the_dot_without() {
        shown = icons(RowIconStyle.Dot, picking)
        show(Target.Folder)
        compose.onNodeWithTag("row-icon", useUnmergedTree = true).assertDoesNotExist()
        shown = icons(RowIconStyle.Apps, picking)
        compose.waitForIdle()
        compose.onNodeWithTag("row-icon", useUnmergedTree = true).assertExists()
        assertEquals(listOf("builtin:folder"), asked)
        assertEquals(0, loads)
    }

    @Test
    fun a_picked_icon_shows_even_with_dots() {
        shown = RowIcons(IconChoice(RowIconStyle.Dot), picking, 8, Dispatchers.Unconfined, mapOf("a/.Main" to "builtin:star"))
        show()
        compose.waitForIdle()
        compose.onNodeWithTag("row-icon", useUnmergedTree = true).assertExists()
        assertEquals(listOf("builtin:star"), asked)
    }

    /** A pack that was uninstalled: the row goes back to what the style draws. */
    @Test
    fun a_picked_icon_that_is_gone_falls_back_to_the_style() {
        val icons = RowIcons(IconChoice(RowIconStyle.Apps), picking, 8, Dispatchers.Unconfined, mapOf("a/.Main" to "pack:p:gone"))
        assertEquals(false, icons.load(app, "a/.Main").icon?.tint)
        assertEquals(1, loads)
    }

    /** Shortcut icons cannot be read until this is the home app; that answer must not stick. */
    @Test
    fun a_failed_load_is_asked_again() {
        var fail = true
        val icons = icons(RowIconStyle.Apps, { _, _, _ -> if (fail) throw SecurityException() else RowIcon(ImageBitmap(8, 8), false) })
        assertEquals(null, icons.load(app, "a/.Main").icon)
        fail = false
        assertEquals(false, icons.load(app, "a/.Main").icon?.tint)
    }

    @Test
    fun a_shortcut_the_owner_made_is_drawn_from_its_stored_picture() {
        val source = object : RowIconSource {
            override fun load(target: Target, choice: IconChoice, sizePx: Int): RowIcon? = error("not the system's")

            override fun picture(bytes: ByteArray, sizePx: Int) = RowIcon(ImageBitmap(8, 8), false).also { loads++ }
        }
        val own = listOf(UserShortcut("7", "a", "Link", "intent:", byteArrayOf(1)))
        val icons = RowIcons(IconChoice(RowIconStyle.Apps), source, 8, Dispatchers.Unconfined, own = own)
        assertEquals(false, icons.load(Target.Shortcut("user/7"), "shortcut:user/7").icon?.tint)
        assertEquals(1, loads)
    }

    @Test
    fun an_unknown_stored_style_is_the_dot() = assertEquals(RowIconStyle.Dot, RowIconStyle.of("sparkles"))
}
