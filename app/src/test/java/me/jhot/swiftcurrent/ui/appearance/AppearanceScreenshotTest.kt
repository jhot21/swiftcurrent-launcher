package me.jhot.swiftcurrent.ui.appearance

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.Dispatchers
import me.jhot.swiftcurrent.catalog.AppInfo
import me.jhot.swiftcurrent.catalog.Section
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.icons.AndroidRowIcons
import me.jhot.swiftcurrent.ui.applist.AppListScreen
import me.jhot.swiftcurrent.ui.applist.LIST_SLIDE_MS
import me.jhot.swiftcurrent.ui.design.Backgrounds
import me.jhot.swiftcurrent.ui.design.IconChoice
import me.jhot.swiftcurrent.ui.design.LocalRowIcons
import me.jhot.swiftcurrent.ui.design.Palette
import me.jhot.swiftcurrent.ui.design.RowIconStyle
import me.jhot.swiftcurrent.ui.design.RowIcons
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.Wallpaper
import me.jhot.swiftcurrent.ui.home.HomeGestureHost
import me.jhot.swiftcurrent.ui.home.HomeRow
import me.jhot.swiftcurrent.ui.home.HomeScreen
import me.jhot.swiftcurrent.ui.home.HomeUiState
import me.jhot.swiftcurrent.ui.settings.HomeSpacingPage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The looks the other baselines do not draw: a picture behind, dark text, and icons in place of dots. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class AppearanceScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        Tokens.palette = Palette.Swiftcurrent
        Tokens.wallpaper = null
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("src/test/snapshots/appearance_$name.png")

    private val names = listOf("Media", "Maps", "Messages", "Browser")
    private val favorites = names.map { favorite(it, Target.App("pkg.$it/.Main"), it) } + favorite("tools", Target.Folder, "Tools")

    private fun favorite(id: String, target: Target, label: String) = HomeRow(Entry(id, target), label, missing = false)
    private val home = HomeUiState(
        clock = "7:20", date = "Sun, Nov 8", nextEvent = "Team meeting · today", favorites = favorites, anyStored = true,
    )
    private val sections = listOf("Browser", "Maps", "Weather").map { n -> Section(n.first(), (1..3).map { AppInfo("pkg.$n$it/.Main", "$n $it", "pkg.$n$it") }) }

    private fun look(background: String, darkText: Boolean) {
        Tokens.palette = Backgrounds.apply(Palette.Swiftcurrent, background, darkText)
        Tokens.wallpaper = Backgrounds.wallpaper(background, if (darkText) Backgrounds.VEIL_DEFAULT else Backgrounds.DIM_DEFAULT, 70)
    }

    /** Stands in for the wallpaper, bright and dark enough in turn to show what the dimming does. */
    @Composable
    private fun OverPicture(content: @Composable () -> Unit) {
        val picture = Brush.linearGradient(listOf(Color(0xFFE8C36A), Color(0xFF3C7A89), Color(0xFF2B1D3F)))
        Box(Modifier.fillMaxSize().background(picture)) { content() }
    }

    private fun showHome(icons: RowIcons? = null) = compose.setContent {
        OverPicture { CompositionLocalProvider(LocalRowIcons provides icons) { HomeGestureHost({}, {}, {}, {}) { HomeScreen(home, {}, {}, {}) } } }
    }

    private fun showList(onClose: () -> Unit = {}) = compose.setContent {
        OverPicture { AppListScreen(sections, {}, {}, {}, {}, onClose) }
    }

    @Test
    fun home_over_the_wallpaper() {
        look(Backgrounds.WALLPAPER, darkText = false)
        showHome()
        shot("home_wallpaper")
    }

    @Test
    fun home_dark_text_over_the_wallpaper() {
        look(Backgrounds.WALLPAPER, darkText = true)
        showHome()
        shot("home_wallpaper_dark_text")
    }

    @Test
    fun home_dark_text_on_paper() {
        look(Backgrounds.BLACK, darkText = true)
        showHome()
        shot("home_paper")
    }

    @Test
    fun home_with_icons_and_a_folder() {
        // The folder's picture is the app's own; installed apps' icons are not to be had here, so they keep dots.
        val source = AndroidRowIcons(ApplicationProvider.getApplicationContext())
        showHome(RowIcons(IconChoice(RowIconStyle.Apps), source, 84, Dispatchers.Unconfined, mapOf("pkg.Maps/.Main" to "builtin:star")))
        compose.waitForIdle()
        shot("home_icons")
    }

    /** The preview is Home outside its gesture host, and is dimmed like Home all the same. */
    @Test
    fun spacing_preview_over_the_wallpaper() {
        look(Backgrounds.WALLPAPER, darkText = false)
        compose.setContent { OverPicture { HomeSpacingPage(home, 0, {}) } }
        shot("spacing_wallpaper")
    }

    @Test
    fun appList_over_the_wallpaper() {
        look(Backgrounds.WALLPAPER, darkText = false)
        showList()
        shot("appList_wallpaper")
    }

    /** Half way closed, the dimming has faded where it is, over the whole screen, and only the list has moved. */
    @Test
    fun appList_over_the_wallpaper_half_closed() {
        look(Backgrounds.WALLPAPER, darkText = false)
        showList()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(LIST_SLIDE_MS / 2L)
        shot("appList_wallpaper_half_closed")
    }
}
