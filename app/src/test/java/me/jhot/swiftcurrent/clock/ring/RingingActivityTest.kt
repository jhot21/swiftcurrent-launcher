package me.jhot.swiftcurrent.clock.ring

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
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
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.VolumeButtons
import me.jhot.swiftcurrent.clock.engine.AndroidScheduler
import me.jhot.swiftcurrent.clock.engine.ClockGraph
import me.jhot.swiftcurrent.clock.engine.FakeScheduler
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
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
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

private object QuietKlaxon : Klaxon {
    override fun start(sounds: List<Uri>, vibrate: Boolean, crescendo: Duration, onSilent: () -> Unit) = Unit
    override fun stop() = Unit
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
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
        compose.waitUntil(5_000) { finishing(scenario) }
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
}
