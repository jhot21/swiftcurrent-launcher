package me.jhot.swiftcurrent.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.ui.design.IconPack
import me.jhot.swiftcurrent.ui.design.Palette
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h2400dp-xxhdpi", sdk = [34])
class AppearanceSettingsTest {
    @get:Rule
    val compose = createComposeRule()

    private val picked = mutableListOf<String>()

    private fun show(theme: String = "swiftcurrent", dot: String = "theme", background: String = "black") = compose.setContent {
        AppearanceSettings(
            theme, dot, Palette.Swiftcurrent, onTheme = { picked += "theme:$it" }, onDot = { picked += "dot:$it" },
            background = background, onBackground = { picked += "bg:$it" },
        )
    }

    @Test
    fun a_tap_reports_the_theme_or_dot_color() {
        show()
        compose.onNodeWithTag("theme-amber").performClick()
        compose.onNodeWithTag("dot-coral").performClick()
        assertEquals(listOf("theme:amber", "dot:coral"), picked)
    }

    @Test
    fun the_status_bar_switch_reports_what_was_asked() {
        compose.setContent {
            AppearanceSettings("swiftcurrent", "theme", Palette.Swiftcurrent, onTheme = {}, onDot = {}, onHideStatusBar = { picked += "hide:$it" })
        }
        compose.onNodeWithTag("hide-status-bar").performClick()
        assertEquals(listOf("hide:true"), picked)
    }

    @Test
    fun the_darkness_sliders_show_only_with_the_wallpaper() {
        show()
        compose.onNodeWithTag("bg-navy").performClick()
        compose.onNodeWithTag("bg-wallpaper").performScrollTo().performClick()
        assertEquals(listOf("bg:navy", "bg:wallpaper"), picked)
        compose.onNodeWithTag("dim").assertDoesNotExist()
    }

    @Test
    fun the_wallpaper_offers_both_darknesses() {
        show(background = "wallpaper")
        compose.onNodeWithTag("dim").assertExists()
        compose.onNodeWithTag("page-dim").assertExists()
        compose.onNodeWithTag("bg-change").assertExists()
    }

    @Test
    fun installed_packs_are_offered_and_only_the_chosen_one_can_be_tinted() {
        var chosen by mutableStateOf("")
        compose.setContent {
            AppearanceSettings(
                "swiftcurrent", "theme", Palette.Swiftcurrent, onTheme = {}, onDot = {},
                rowIcons = if (chosen.isEmpty()) "dot" else "pack", iconPacks = listOf(IconPack("p.one", "One")),
                iconPack = chosen, onIconPack = { chosen = it },
            )
        }
        compose.onNodeWithTag("tint-pack").assertDoesNotExist()
        compose.onNodeWithTag("pack-p.one").performScrollTo().performClick()
        compose.onNodeWithTag("pack-chosen-p.one", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("tint-pack").assertExists()
        compose.onNodeWithTag("icons-chosen-dot", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun the_choice_in_use_is_marked_and_an_unknown_one_reads_as_the_default() {
        show(theme = "neon", dot = "plaid")
        compose.onNodeWithTag("theme-chosen-swiftcurrent", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("theme-chosen-amber", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("dot-theme").assertIsSelected()
    }
}
