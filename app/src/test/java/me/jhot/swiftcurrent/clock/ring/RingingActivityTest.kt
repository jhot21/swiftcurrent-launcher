package me.jhot.swiftcurrent.clock.ring

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.Look
import me.jhot.swiftcurrent.StoredLook
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.VolumeButtons
import me.jhot.swiftcurrent.clock.engine.AndroidScheduler
import me.jhot.swiftcurrent.clock.engine.ClockGraph
import me.jhot.swiftcurrent.clock.engine.FakeScheduler
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import me.jhot.swiftcurrent.ui.design.Backgrounds
import me.jhot.swiftcurrent.ui.design.Palette
import me.jhot.swiftcurrent.ui.design.Tokens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

private object QuietKlaxon : Klaxon {
    override fun start(sounds: List<Uri>, vibrate: Boolean, crescendo: Duration, onSilent: () -> Unit) = Unit
    override fun stop() = Unit
}

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class RingingActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var db: ClockDatabase
    private lateinit var graph: ClockGraph
    private val gym = Token(1, 0, Instant.parse("2026-12-08T14:30:00Z"))
    private val work = Token(2, 0, Instant.parse("2026-12-08T14:31:00Z"))

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(context, ClockDatabase::class.java).allowMainThreadQueries().build()
        graph = ClockGraph(context, RoomAlarmStore(db), FakeScheduler(), klaxon = QuietKlaxon, defaultSound = { null }, unlocked = { true })
        ClockGraph.install(graph)
    }

    @After
    fun close() {
        RingingActivity.startService = { c, t -> RingingService.start(c, t, openScreen = false) }
        ClockGraph.install(null)
        db.close()
    }

    private fun launch(token: Token = gym): ActivityScenario<RingingActivity> =
        ActivityScenario.launch(RingingActivity.intent(context, token, start = false).setFlags(0))

    private fun sentActions(): List<String?> = generateSequence { shadowOf(context).nextStartedService }.map { it.action }.toList()

    private fun awaitText(text: String) = compose.waitUntil(5_000) { compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun finishing(scenario: ActivityScenario<RingingActivity>): Boolean =
        scenario.state == Lifecycle.State.DESTROYED || runCatching {
            var finishing = false
            scenario.onActivity { finishing = it.isFinishing }
            finishing
        }.getOrDefault(true)

    @Test
    fun theRingIsDrawnInTheChosenColors() {
        StoredLook.write(context, Look(theme = "swiftcurrent", dot = "theme", background = "navy", darkText = false))
        graph.ringer.show(Ringing(gym, "Gym"))
        try {
            launch()
            assertEquals(Backgrounds.COLORS.getValue("navy"), Tokens.background)
        } finally {
            Tokens.palette = Palette.Swiftcurrent
        }
    }

    /** The screen fades in from nothing, so the window is what shows first. */
    @Test
    fun theWindowUnderTheRingIsTheRingsOwnColor() {
        StoredLook.write(context, Look.DEFAULT.copy(background = "wallpaper", darkText = true))
        graph.ringer.show(Ringing(gym, "Gym"))
        try {
            launch().onActivity {
                val shown = it.window.decorView.background as android.graphics.drawable.ColorDrawable
                assertEquals(Tokens.surface.toArgb(), shown.color)
            }
        } finally {
            Tokens.palette = Palette.Swiftcurrent
        }
    }

    @Test
    fun showsTheRing_andANewerAlarmTakingOver() {
        graph.ringer.show(Ringing(gym, "Gym"))
        launch()
        // TalkBack reads the name and time as one; the texts themselves are in the unmerged tree.
        compose.onNodeWithContentDescription("Gym, ", substring = true).assertExists()
        compose.onNodeWithText("Gym", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Snooze").assertExists()
        compose.onNodeWithText("Stop").assertExists()
        compose.onNodeWithTag("ring-time", useUnmergedTree = true).assertExists()
        assertTrue(graph.ringer.screenShown)

        graph.ringer.show(Ringing(work, null))
        awaitText("Alarm")
        compose.onNodeWithText("Gym", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun stop_sendsStop_saysAlarmOff_thenLeavesOnceTheRingEnded() {
        graph.ringer.show(Ringing(gym, "Gym"))
        val scenario = launch()
        compose.onNodeWithText("Stop").performClick()
        compose.waitForIdle()

        assertEquals(listOf(RingingService.ACTION_STOP), sentActions())
        compose.onNodeWithText("Alarm off").assertExists()
        graph.ringer.show(null)
        compose.waitUntil(5_000) { finishing(scenario) }
    }

    @Test
    fun ringEndedElsewhere_leaves() {
        graph.ringer.show(Ringing(gym, "Gym"))
        val scenario = launch()
        compose.waitForIdle()

        graph.ringer.show(null)
        // Idle is the signal: it runs the collector, recomposes, and advances the test clock through the fade, after
        // which the screen has left. (A 5 s real-time wait timed out once in the slower gate image.)
        compose.waitForIdle()
        assertTrue(finishing(scenario))
        assertTrue(sentActions().isEmpty())
    }

    @Test
    fun volumeKeys_followTheSetting() {
        graph.ringer.show(Ringing(gym, "Gym"))
        val scenario = launch()
        compose.waitForIdle()
        fun press(): Boolean {
            var consumed = false
            scenario.onActivity { consumed = it.onKeyDown(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN)) }
            return consumed
        }

        assertFalse(press())
        assertTrue(sentActions().isEmpty())

        runBlocking { graph.store.saveSettings(Settings(volumeButtons = VolumeButtons.NOTHING)) }
        compose.waitUntil(5_000) { press() }
        assertTrue(sentActions().isEmpty())

        runBlocking { graph.store.saveSettings(Settings(volumeButtons = VolumeButtons.SNOOZE)) }
        compose.waitUntil(5_000) { press() && sentActions().isNotEmpty() }
        assertNull(shadowOf(context).nextStartedService)
    }

    // Recreated after its process died, nothing rings yet: it waits for the sticky service rather than vanishing.
    @Test
    fun restoredWithNothingRinging_waitsForTheRingToResume() {
        graph.ringer.show(Ringing(gym, "Gym"))
        val scenario = launch()
        compose.waitForIdle()
        graph.ringer.show(null)
        // What a new process sees: nothing ringing, the activity recreated from its saved state.
        scenario.recreate()
        shadowOf(android.os.Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        assertFalse(finishing(scenario))

        graph.ringer.show(Ringing(gym, "Gym"))
        awaitText("Gym")
        shadowOf(android.os.Looper.getMainLooper()).idleFor(15, TimeUnit.SECONDS)
        assertFalse(finishing(scenario))
    }

    @Test
    fun openedForARingThatIsOver_leavesAtOnce() {
        val scenario = launch()
        compose.waitUntil(5_000) { finishing(scenario) }
    }

    @Test
    fun intent_carriesTheToken() {
        assertEquals(gym, AndroidScheduler.token(RingingActivity.intent(context, gym, start = false).data))
        assertTrue(RingingActivity.intent(context, gym, start = false).flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    // Review 11a: a Stop that did not end the ring (it still sounds) brings the ring back after "Alarm off".
    @Test
    fun stopThatDidNotEndTheRing_showsTheRingAgain() {
        graph.ringer.show(Ringing(gym, "Gym"))
        val scenario = launch()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("ring-stop").performClick()
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithText("Alarm off").assertExists()

        // Past the 1 s hold and the fade: the ring is still current, so the screen shows it again with its buttons.
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithText("Alarm off").assertDoesNotExist()
        compose.onNodeWithText("Gym", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("ring-stop").assertIsEnabled()
        assertFalse(finishing(scenario))
    }

    // Review 11a: a snooze the engine could not write keeps ringing; the buttons come back after a few seconds.
    @Test
    fun snoozeThatKeptRinging_enablesTheButtonsAgain() {
        graph.ringer.show(Ringing(gym, "Gym"))
        launch()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("ring-snooze").performClick()
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithTag("ring-snooze").assertIsNotEnabled()
        compose.onNodeWithTag("ring-stop").assertIsNotEnabled()
        assertEquals(listOf(RingingService.ACTION_SNOOZE), sentActions())

        compose.mainClock.advanceTimeBy(3_100)
        compose.onNodeWithTag("ring-snooze").assertIsEnabled()
        compose.onNodeWithTag("ring-stop").assertIsEnabled()
    }

    // Review 11a: refused even from the foreground, the screen does not stay blank, and does not reopen itself.
    @Test
    fun startRefused_finishes() {
        var asked = 0
        RingingActivity.startService = { _, _ -> asked++; false }
        val scenario = ActivityScenario.launch<RingingActivity>(RingingActivity.intent(context, gym, start = true).setFlags(0))
        compose.waitUntil(5_000) { finishing(scenario) }
        assertEquals(1, asked)
        assertNull(shadowOf(context).nextStartedActivity)
    }

    private fun key(scenario: ActivityScenario<RingingActivity>, repeat: Int): Boolean {
        var consumed = false
        val event = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, repeat)
        scenario.onActivity { consumed = it.onKeyDown(KeyEvent.KEYCODE_VOLUME_UP, event) }
        return consumed
    }

    // Review 11a: a held volume key acts once (repeats are consumed, not sent again); "Dismiss" sends Stop.
    @Test
    fun heldVolumeKey_actsOnce_dismissSendsStop() {
        runBlocking { graph.store.saveSettings(Settings(volumeButtons = VolumeButtons.STOP)) }
        graph.ringer.show(Ringing(gym, "Gym"))
        val scenario = launch()
        compose.waitUntil(5_000) {
            var stop = false
            scenario.onActivity { stop = it.volumeButtonsForTest() == VolumeButtons.STOP }
            stop
        }

        // A repeat on its own (the key held since before the screen came up) is consumed and does nothing.
        assertTrue(key(scenario, repeat = 1))
        assertTrue(sentActions().isEmpty())
        assertTrue(key(scenario, repeat = 0))
        assertTrue(key(scenario, repeat = 1))
        assertEquals(listOf(RingingService.ACTION_STOP), sentActions())
    }
}
