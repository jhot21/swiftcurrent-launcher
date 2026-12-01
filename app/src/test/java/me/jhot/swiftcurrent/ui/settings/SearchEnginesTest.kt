package me.jhot.swiftcurrent.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import me.jhot.swiftcurrent.WatchdogTimeout
import me.jhot.swiftcurrent.core.CustomEngine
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
class SearchEnginesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val timeout = WatchdogTimeout(seconds = 60)

    private val github = CustomEngine("1", "GitHub", "!gh", searchUrl = "https://github.com/search?q=%s")

    private var engines by mutableStateOf(emptyList<CustomEngine>())
    private var disabled by mutableStateOf(emptySet<String>())

    private val page: @androidx.compose.runtime.Composable () -> Unit = {
        SearchEnginesPage(
            engines = engines,
            disabled = disabled,
            onEnabled = { bang, on -> disabled = if (on) disabled - bang else disabled + bang },
            onSave = { saved -> engines = if (engines.any { it.id == saved.id }) engines.map { if (it.id == saved.id) saved else it } else engines + saved },
            onDelete = { id -> engines = engines.filterNot { it.id == id } },
        )
    }

    private fun show(vararg stored: CustomEngine) {
        engines = stored.toList()
        compose.setContent(page)
        compose.waitForIdle()
    }

    private fun node(tag: String) = compose.onNodeWithTag(tag)
    private fun tap(tag: String) {
        node(tag).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun fill(tag: String, text: String) {
        node(tag).performScrollTo().performTextReplacement(text)
        compose.waitForIdle()
    }

    @Test
    fun built_ins_have_a_switch_and_nothing_to_delete() {
        show()
        tap("toggle-engine-!k")
        assertEquals(setOf("!k"), disabled)
        tap("toggle-engine-!k")
        assertEquals(emptySet<String>(), disabled)
        compose.onNodeWithText("Kagi").performClick()
        node("engine-delete").assertDoesNotExist()
        node("engine-name").assertDoesNotExist()
    }

    @Test
    fun adding_saves_what_was_typed_trimmed() {
        show()
        tap("engine-add")
        fill("engine-name", "  GitHub ")
        fill("engine-bang", " !gh ")
        fill("engine-aliases", "!git  !hub ")
        fill("engine-search-url", " https://github.com/search?q=%s ")
        tap("engine-save")
        val saved = engines.single()
        assertEquals(github.copy(id = saved.id, aliases = listOf("!git", "!hub")), saved)
        assertTrue(saved.id.isNotBlank())
        node("engine-name").assertDoesNotExist()
    }

    @Test
    fun editing_keeps_the_engines_place() {
        val second = github.copy(id = "2", label = "Other", bang = "!o")
        show(github, second)
        tap("engine-1")
        node("engine-name").assertTextContains("GitHub")
        fill("engine-name", "Hub")
        tap("engine-save")
        assertEquals(listOf(github.copy(label = "Hub"), second), engines)
    }

    @Test
    fun each_problem_is_said_and_nothing_is_stored() {
        show()
        tap("engine-add")
        fill("engine-bang", "!k")
        fill("engine-search-url", "http://example.com")
        fill("engine-suggest-url", "nope")
        tap("engine-save")
        says("engine-name-error", "Enter a name")
        says("engine-taken-error", "!k is already used")
        says("engine-search-url-error", "Use an https:// address containing %s")
        says("engine-suggest-url-error", "Use an https:// address containing %s")
        assertEquals(emptyList<CustomEngine>(), engines)
        fill("engine-bang", "gh")
        says("engine-bang-error", "A bang starts with ! and has no spaces")
    }

    @Test
    fun every_field_keeps_its_name_once_filled() {
        show(github.copy(aliases = listOf("!git"), suggestUrl = "https://github.com/suggest?q=%s"))
        tap("engine-1")
        says("engine-name-label", "Name")
        says("engine-bang-label", "Bang")
        says("engine-aliases-label", "Other bangs (optional)")
        says("engine-search-url-label", "Search address")
        says("engine-suggest-url-label", "Suggestions address (optional)")
    }

    // Unmerged: the sheet swallows taps with a clickable, which would otherwise take these lines into its own node.
    private fun says(tag: String, text: String) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextEquals(text)
    }

    // Short, as the room above a keyboard is: the top of the form is out of sight from its end.
    @Config(qualifiers = "w411dp-h420dp-xxhdpi")
    @Test
    fun a_save_that_fails_from_the_end_of_the_form_brings_the_first_problem_into_view() {
        show()
        tap("engine-add")
        fill("engine-bang", "!x")
        fill("engine-search-url", "https://example.com/?q=%s")
        tap("engine-save")
        compose.onNodeWithTag("engine-name-error", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun deleting_asks_first() {
        show(github)
        tap("engine-1")
        tap("engine-delete")
        compose.onNodeWithText("Delete GitHub?").assertIsDisplayed()
        tap("engine-delete-no")
        assertEquals(listOf(github), engines)
        tap("engine-delete")
        tap("engine-delete-yes")
        assertEquals(emptyList<CustomEngine>(), engines)
    }

    @Test
    fun a_half_typed_engine_survives_recreation_unsaved() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent(page)
        tap("engine-add")
        node("engine-name").performTextInput("Half")
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        node("engine-name").assertTextContains("Half")
        assertEquals(emptyList<CustomEngine>(), engines)
    }

    @Test
    fun settings_search_engines() {
        disabled = setOf("!ddg")
        show(github, github.copy(id = "2", label = "A very long engine name that cannot fit on one line of the list", bang = "!long"))
        compose.onNodeWithTag("settings-search-engines").captureRoboImage("src/test/snapshots/settings_search_engines.png")
    }

    @Test
    fun engine_editor() {
        show(github)
        tap("engine-1")
        node("settings-search-engines").captureRoboImage("src/test/snapshots/engine_editor.png")
    }
}
