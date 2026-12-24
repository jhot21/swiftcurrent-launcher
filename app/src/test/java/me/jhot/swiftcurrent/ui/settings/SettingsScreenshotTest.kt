package me.jhot.swiftcurrent.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import me.jhot.swiftcurrent.search.IndexStatus
import me.jhot.swiftcurrent.search.SearchIndex
import me.jhot.swiftcurrent.search.SearchIndexStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Baselines for the settings front page and some topic pages. Re-record only when the design is meant to change.
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class SettingsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun screenshots_match_for_root_and_one_subpage() {
        var page by mutableIntStateOf(0)
        compose.setContent {
            if (page == 0) SettingsRoot(SettingsNav())
            else HomeSettings(calendarGranted = true, onFavorites = {}, onCalendars = {}, onGrantCalendar = {})
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/settings_root.png")
        page = 1
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/snapshots/settings_home.png")
    }

    @Test
    fun appearance_page() {
        compose.setContent {
            AppearanceSettings("swiftcurrent", "theme", me.jhot.swiftcurrent.ui.design.Palette.Swiftcurrent, onTheme = {}, onDot = {})
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/settings_appearance.png")
    }

    @Test
    fun home_weather_section_states() {
        var state by mutableIntStateOf(0)
        compose.setContent {
            when (state) {
                0 -> weatherHome(enabled = false)
                1 -> weatherHome(enabled = true, minutes = 60)
                2 -> weatherHome(enabled = true, status = WeatherStatus.PermissionDenied)
                else -> weatherHome(enabled = true, status = WeatherStatus.PermissionBlocked)
            }
        }
        listOf("off", "on", "denied", "blocked").forEachIndexed { i, name ->
            state = i
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("src/test/snapshots/settings_home_weather_$name.png")
        }
    }

    @androidx.compose.runtime.Composable
    private fun weatherHome(enabled: Boolean, status: WeatherStatus = WeatherStatus.Ok, minutes: Int = 30) = HomeSettings(
        calendarGranted = true, onFavorites = {}, onCalendars = {}, onGrantCalendar = {},
        weatherEnabled = enabled, weatherStatus = status, weatherRefreshMinutes = minutes,
    )

    @Test
    fun search_and_advanced_pages() {
        var page by mutableIntStateOf(0)
        compose.setContent {
            if (page == 0) {
                SearchSettings(
                    shortcutsWork = true, onShortcuts = {}, onOpenHomeSettings = {},
                    appsFirst = true, contactsFirst = false, learnFromPicks = true,
                    onAppsFirst = {}, onContactsFirst = {}, onLearnFromPicks = {}, onClearHistory = {},
                )
            } else {
                AdvancedSettings(hasUnreadable = false, onBackUp = {}, onRestore = {}, onRecover = {}, onSetup = {}, onExportSearchHistory = {})
            }
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/settings_search.png")
        page = 1
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/snapshots/settings_advanced.png")
    }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi", sdk = [34])
    fun search_page_with_its_index_section() {
        compose.setContent {
            SearchSettings(
                shortcutsWork = true, onShortcuts = {}, onOpenHomeSettings = {},
                appsFirst = true, contactsFirst = false, learnFromPicks = true,
                onAppsFirst = {}, onContactsFirst = {}, onLearnFromPicks = {}, onClearHistory = {},
                indexes = listOf(
                    SearchIndexStatus(SearchIndex.Apps, IndexStatus.Ready(182, null, stale = false)),
                    SearchIndexStatus(SearchIndex.Shortcuts, IndexStatus.Ready(64, 7 * 60_000L, stale = false)),
                    SearchIndexStatus(SearchIndex.Contacts, IndexStatus.Ready(1204, 60_000L, stale = true)),
                    SearchIndexStatus(SearchIndex.Events, IndexStatus.NoAccess),
                ),
                nowMs = 10 * 60_000L,
            )
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/settings_search_index.png")
    }

    @Test
    fun setup_page() {
        compose.setContent {
            SetupPage(
                steps = listOf(
                    SetupStep(StepKind.DefaultLauncher, true),
                    SetupStep(StepKind.Contacts, false),
                    SetupStep(StepKind.Calendar, false),
                    SetupStep(StepKind.Accessibility, false),
                ),
                blocked = emptySet(),
                onAction = {},
                onFinish = {},
            )
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/setup_page.png")
    }
}
