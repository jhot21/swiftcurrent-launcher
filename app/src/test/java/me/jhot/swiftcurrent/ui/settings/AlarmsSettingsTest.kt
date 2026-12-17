package me.jhot.swiftcurrent.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.clock.AlarmVolume
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.VolumeButtons
import me.jhot.swiftcurrent.shell.FakeAlarmSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class AlarmsSettingsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var settings by mutableStateOf(Settings())
    private val system = FakeAlarmSystem()

    private fun show(volume: AlarmVolume? = system.volume) {
        compose.setContent { AlarmsSettings(settings, volume) { change -> settings = change(settings) } }
    }

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
    private fun value(tag: String) = node("$tag-value")

    private fun choose(row: String, index: Int) {
        node(row).performClick()
        node("choice-$index").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(!exists("choice-$index"))
    }

    private fun level() = node("setting-volume").fetchSemanticsNode()
        .config[SemanticsProperties.ProgressBarRangeInfo].current

    @Test
    fun showsTheDefaults() {
        show()
        assertTrue(exists("settings-alarms"))
        value("setting-silence").assertTextEquals("5 minutes")
        value("setting-snooze").assertTextEquals("10 minutes")
        value("setting-crescendo").assertTextEquals("30 seconds")
        value("setting-volume-buttons").assertTextEquals("Control volume")
        value("setting-week-start").assertTextEquals("Sunday")
    }

    @Test
    fun eachChoice_isApplied_andShown() {
        show()
        choose("setting-silence", 3)
        choose("setting-snooze", 0)
        choose("setting-crescendo", 0)
        choose("setting-volume-buttons", 2)
        choose("setting-week-start", 2)
        assertEquals(Settings(Duration.ofMinutes(15), Duration.ofMinutes(1), Duration.ZERO, VolumeButtons.STOP, DayOfWeek.MONDAY), settings)
        value("setting-silence").assertTextEquals("15 minutes")
        value("setting-snooze").assertTextEquals("1 minute")
        value("setting-crescendo").assertTextEquals("Never")
        value("setting-volume-buttons").assertTextEquals("Dismiss")
        value("setting-week-start").assertTextEquals("Monday")
    }

    @Test
    fun choices_areRadioButtons_withTheCurrentOneSelected() {
        show()
        node("setting-silence").performClick()
        AlarmChoices.silenceAfter.indices.forEach { i ->
            node("choice-$i")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, i == 1))
        }
    }

    @Test
    fun dismissingASheet_changesNothing() {
        show()
        node("setting-silence").performClick()
        assertTrue(exists("choice-0"))
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertTrue(!exists("choice-0"))
        assertEquals(Settings(), settings)
    }

    @Test
    fun volumeSlider_setsTheAlarmStream() {
        show()
        // The slider counts from the stream's own minimum, 1.
        node("setting-volume").performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        compose.waitForIdle()
        assertEquals(6, system.level)
        assertEquals(5f, level())
    }

    @Test
    fun volume_isReadAgainOnResume() {
        show()
        assertEquals(3f, level())
        system.level = 7
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertEquals(6f, level())
    }

    @Test
    fun noVolume_noSlider() {
        show(volume = null)
        assertTrue(exists("setting-week-start"))
        assertTrue(!exists("setting-volume"))
    }
}
