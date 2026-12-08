package me.jhot.swiftcurrent.clock.ui

import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.clock.Dnd
import me.jhot.swiftcurrent.clock.HealthState
import me.jhot.swiftcurrent.clock.Problem
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.VolumeButtons
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import me.jhot.swiftcurrent.shell.FakeAlarmSystem
import me.jhot.swiftcurrent.shell.FakePermissions
import me.jhot.swiftcurrent.shell.NotificationAsk
import me.jhot.swiftcurrent.shell.Overlay
import me.jhot.swiftcurrent.shell.overlays.AlarmsOverlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Rule as JUnitRule

/** The list's warning card, the notification permission asks, and the alarm settings page, over a real store. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class AlarmHealthScreensTest {
    @get:JUnitRule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneId.of("America/Denver")
    private val now = ZonedDateTime.of(2026, 12, 7, 10, 0, 0, 0, zone).toInstant()
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), ClockDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val store = RoomAlarmStore(db)
    private var reconciles = 0
    private val presenter = AlarmsPresenter(store, { reconciles++ }, { now }, { zone })
    private val system = FakeAlarmSystem()
    private val permissions = FakePermissions()
    private var granted = false
    private val opened = mutableListOf<Intent>()
    private val ask = NotificationAsk({ granted }, permissions, system) { opened += it }

    private fun show(pickTime: PickTime = { _, _ -> }) {
        compose.setContent {
            AlarmsOverlay(
                overlay = Overlay.Alarms(),
                presenter = presenter,
                scope = rememberCoroutineScope(),
                io = Dispatchers.IO,
                now = { now },
                zone = zone,
                onMessage = {},
                onDismiss = {},
                system = system,
                notifications = ask,
                openSettings = { opened += it },
                pickTime = pickTime,
                pickDate = { _, _, _ -> },
                pickRange = { _, _, _ -> },
                pickSound = { _, _ -> },
            )
        }
    }

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitForTag(tag: String) = compose.waitUntil(5_000) { exists(tag) }
    private fun tap(tag: String) {
        waitForTag(tag)
        compose.onNodeWithTag(tag, useUnmergedTree = true).performClick()
        compose.waitForIdle()
    }

    @Test
    fun healthy_noBanner() {
        granted = true
        show()
        waitForTag("alarm-add")
        compose.waitForIdle()
        assertTrue(!exists("health-banner"))
    }

    @Test
    fun banner_showsTheMostSevere_andTheRestBehindMore() {
        system.state = HealthState(notificationsAllowed = false, alarmVolumeZero = true, dnd = Dnd.TOTAL_SILENCE)
        show()
        waitForTag("health-banner")
        assertTrue(exists("health-DND_SILENCE"))
        assertTrue(!exists("health-VOLUME_ZERO"))
        compose.onNodeWithTag("health-more", useUnmergedTree = true).assertTextEquals("2 more")
        tap("health-more")
        assertTrue(exists("health-VOLUME_ZERO") && exists("health-NOTIFICATIONS"))
        compose.onNodeWithTag("health-more", useUnmergedTree = true).assertTextEquals("Show less")
    }

    /** Every warning's button but the two with their own path opens the page its problem names. */
    @Test
    fun eachButton_opensItsSettingsPage() {
        val states = mapOf(
            Problem.EXACT_ALARMS to HealthState(exactAlarmsAllowed = false),
            Problem.DND_SILENCE to HealthState(dnd = Dnd.TOTAL_SILENCE),
            Problem.DND_BLOCKS_ALARMS to HealthState(dnd = Dnd.ALARMS_BLOCKED),
            Problem.VOLUME_ZERO to HealthState(alarmVolumeZero = true),
            Problem.NOT_HOME_APP to HealthState(homeApp = false, fullScreenAllowed = false),
            Problem.RING_CHANNEL to HealthState(ringChannelLowered = true),
            Problem.FULL_SCREEN to HealthState(fullScreenAllowed = false),
        )
        assertEquals(Problem.entries.toSet() - Problem.NOTIFICATIONS - Problem.NOT_SCHEDULED, states.keys)
        // Spelled out, so a swap in the problem's own mapping fails here.
        val pages = mapOf(
            Problem.EXACT_ALARMS to "fix.EXACT_ALARMS",
            Problem.DND_SILENCE to "fix.DND",
            Problem.DND_BLOCKS_ALARMS to "fix.DND",
            Problem.VOLUME_ZERO to "fix.SOUND",
            Problem.NOT_HOME_APP to "fix.HOME_APP",
            Problem.RING_CHANNEL to "fix.RING_CHANNEL",
            Problem.FULL_SCREEN to "fix.FULL_SCREEN",
        )
        granted = true
        show()
        for ((problem, state) in states) {
            opened.clear()
            system.state = state
            // Read again on the return to the list, as after a visit to settings.
            compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            tap("health-fix-${problem.name}")
            assertEquals(problem.name, listOf(pages.getValue(problem)), opened.map { it.action })
        }
    }

    /**
     * Accessibility tools (and uiautomator) read the warning's words as their own nodes: nothing on the page merges
     * them into one, as a click on the whole page did.
     */
    @Test
    fun pages_keepTheirTextsApart() {
        system.state = HealthState(alarmVolumeZero = true)
        granted = true
        show()
        waitForTag("health-banner")
        fun texts(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)
        assertEquals(null, texts("alarms"))
        assertTrue(compose.onAllNodesWithTag("health-VOLUME_ZERO").fetchSemanticsNodes().size == 1)
        openSettings()
        assertEquals(null, texts("alarm-settings"))
    }

    @Test
    fun notScheduled_triesAgain() {
        system.state = HealthState(notScheduled = 1)
        granted = true
        show()
        val before = reconciles
        waitForTag("health-NOT_SCHEDULED")
        // The set works this time: the warning goes at once, not at the next minute's tick.
        system.state = HealthState()
        tap("health-fix-NOT_SCHEDULED")
        assertEquals(before + 1, reconciles)
        assertTrue(opened.isEmpty())
        compose.waitUntil(5_000) { !exists("health-banner") }
    }

    /**
     * The retry's own success: the engine moves the occurrence from not scheduled to waiting, which changes no card,
     * and the warning goes on that write, with no minute's tick.
     */
    @Test
    fun notScheduled_clearsWhenTheEngineWritesTheOccurrence() {
        val at = ZonedDateTime.of(2026, 12, 8, 7, 0, 0, 0, zone).toInstant()
        val alarm = me.jhot.swiftcurrent.clock.Alarm(0, me.jhot.swiftcurrent.clock.Rule.Once(LocalTime.of(7, 0), java.time.LocalDate.of(2026, 12, 8)), "", true)
        val id = runBlocking { store.importAlarm(1, alarm, null) }
        val stored = runBlocking { store.readAll() }.single()
        val notScheduled = me.jhot.swiftcurrent.clock.Occurrence(id, stored.first.revision, at, me.jhot.swiftcurrent.clock.Phase.NOT_SCHEDULED, at)
        runBlocking { store.apply(id, stored.first.revision to null, me.jhot.swiftcurrent.clock.Outcome(stored.first, notScheduled, emptyList())) }
        system.state = HealthState(notScheduled = 1)
        granted = true
        show()
        waitForTag("health-fix-NOT_SCHEDULED")
        compose.waitForIdle()
        val before = system.reads.get()
        tap("health-fix-NOT_SCHEDULED")
        // Read again at the tap, before the engine has set it: still not scheduled.
        compose.waitUntil(5_000) { system.reads.get() > before }
        compose.waitForIdle()
        assertTrue(exists("health-NOT_SCHEDULED"))
        val afterTap = system.reads.get()
        system.state = HealthState()
        runBlocking {
            store.apply(
                id,
                stored.first.revision to notScheduled,
                me.jhot.swiftcurrent.clock.Outcome(stored.first, notScheduled.copy(phase = me.jhot.swiftcurrent.clock.Phase.WAITING), emptyList()),
            )
        }
        compose.waitUntil(5_000) { !exists("health-banner") }
        assertTrue(system.reads.get() > afterTap)
    }

    /** Granted, with the app's notifications turned off in settings: no dialog can help, so the button says Settings. */
    @Test
    fun notifications_grantedButOff_buttonSaysSettings() {
        granted = true
        system.state = HealthState(notificationsAllowed = false)
        show()
        waitForTag("health-fix-NOTIFICATIONS")
        compose.onNodeWithTag("health-fix-NOTIFICATIONS", useUnmergedTree = true).assertTextEquals("Settings")
        tap("health-fix-NOTIFICATIONS")
        assertTrue(permissions.requests.isEmpty())
        assertEquals(listOf("fix.APP_NOTIFICATIONS"), opened.map { it.action })
    }

    @Test
    fun notifications_allow_asksTheSystem_thenTheAnswerIsReadBack() {
        system.state = HealthState(notificationsAllowed = false)
        show()
        waitForTag("health-fix-NOTIFICATIONS")
        compose.onNodeWithTag("health-fix-NOTIFICATIONS", useUnmergedTree = true).assertTextEquals("Allow")
        tap("health-fix-NOTIFICATIONS")
        assertEquals(listOf(NotificationAsk.PERMISSION), permissions.requests)
        assertTrue(opened.isEmpty())
        // Granted: the warning goes as soon as the answer comes, with no return to the screen.
        granted = true
        system.state = HealthState()
        ask.answered(true)
        compose.waitUntil(5_000) { !exists("health-banner") }
    }

    @Test
    fun notifications_dontAskAgain_buttonOpensSettings() {
        system.state = HealthState(notificationsAllowed = false)
        system.notificationsBlocked = true
        show()
        waitForTag("health-fix-NOTIFICATIONS")
        compose.onNodeWithTag("health-fix-NOTIFICATIONS", useUnmergedTree = true).assertTextEquals("Settings")
        tap("health-fix-NOTIFICATIONS")
        assertTrue(permissions.requests.isEmpty())
        assertEquals(listOf("fix.APP_NOTIFICATIONS"), opened.map { it.action })
    }

    @Test
    fun creatingAnAlarmWithoutPermission_asksForIt() {
        show(pickTime = { _, done -> done(LocalTime.of(7, 0)) })
        tap("alarm-add")
        compose.waitUntil(5_000) { runBlocking { store.readAll() }.isNotEmpty() }
        compose.waitUntil(5_000) { permissions.requests.isNotEmpty() }
        assertEquals(listOf(NotificationAsk.PERMISSION), permissions.requests)
    }

    @Test
    fun creatingAnAlarmWithPermission_asksNothing() {
        granted = true
        show(pickTime = { _, done -> done(LocalTime.of(7, 0)) })
        tap("alarm-add")
        compose.waitUntil(5_000) { runBlocking { store.readAll() }.isNotEmpty() }
        compose.waitForIdle()
        assertTrue(permissions.requests.isEmpty())
    }

    // The settings page.

    private fun openSettings() {
        tap("alarm-menu")
        tap("alarm-menu-settings")
        waitForTag("alarm-settings")
    }

    private fun value(tag: String) = compose.onNodeWithTag("$tag-value", useUnmergedTree = true)
    private fun stored() = runBlocking { store.settings.first() }

    private fun scrollTo(tag: String) {
        compose.onNodeWithTag("alarm-settings-list", useUnmergedTree = true).performScrollToNode(hasTestTag(tag))
    }

    @Test
    fun settings_showTheDefaults() {
        granted = true
        show()
        openSettings()
        value("setting-silence").assertTextEquals("5 minutes")
        value("setting-snooze").assertTextEquals("10 minutes")
        scrollTo("setting-week-start")
        value("setting-crescendo").assertTextEquals("30 seconds")
        value("setting-volume-buttons").assertTextEquals("Control volume")
        value("setting-week-start").assertTextEquals("Sunday")
    }

    @Test
    fun settings_eachChoice_isStored_andShown() {
        granted = true
        show()
        openSettings()
        fun choose(row: String, index: Int) {
            scrollTo(row)
            tap(row)
            compose.onNodeWithTag("choice-dialog").assertExists()
            compose.onNodeWithTag("choice-list").performScrollToNode(hasTestTag("choice-$index"))
            tap("choice-$index")
            compose.waitUntil(5_000) { !exists("choice-dialog") }
        }
        choose("setting-silence", 3)
        compose.waitUntil(5_000) { stored().silenceAfter == Duration.ofMinutes(15) }
        choose("setting-snooze", 0)
        compose.waitUntil(5_000) { stored().snooze == Duration.ofMinutes(1) }
        choose("setting-crescendo", 0)
        compose.waitUntil(5_000) { stored().crescendo == Duration.ZERO }
        choose("setting-volume-buttons", 2)
        compose.waitUntil(5_000) { stored().volumeButtons == VolumeButtons.STOP }
        choose("setting-week-start", 2)
        compose.waitUntil(5_000) { stored().weekStart == DayOfWeek.MONDAY }
        assertEquals(Settings(Duration.ofMinutes(15), Duration.ofMinutes(1), Duration.ZERO, VolumeButtons.STOP, DayOfWeek.MONDAY), stored())
        compose.waitForIdle()
        value("setting-silence").assertTextEquals("15 minutes")
        value("setting-snooze").assertTextEquals("1 minute")
        value("setting-crescendo").assertTextEquals("Never")
        value("setting-volume-buttons").assertTextEquals("Dismiss")
        value("setting-week-start").assertTextEquals("Monday")
    }

    @Test
    fun settings_cancel_changesNothing() {
        granted = true
        show()
        openSettings()
        tap("setting-silence")
        tap("choice-cancel")
        compose.waitUntil(5_000) { !exists("choice-dialog") }
        assertEquals(Settings(), stored())
    }

    @Test
    fun settings_volumeSlider_setsTheAlarmStream() {
        granted = true
        show()
        openSettings()
        compose.onNodeWithTag("setting-volume").performSemanticsAction(SemanticsActions.SetProgress) { it(6f) }
        assertEquals(6, system.level)
    }

    @Test
    fun settings_back_returnsToTheList() {
        granted = true
        show()
        openSettings()
        tap("alarm-settings-back")
        compose.waitUntil(5_000) { !exists("alarm-settings") }
        assertTrue(exists("alarm-add"))
    }
}
