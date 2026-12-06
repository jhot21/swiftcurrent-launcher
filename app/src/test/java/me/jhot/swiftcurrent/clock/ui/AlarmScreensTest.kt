package me.jhot.swiftcurrent.clock.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.store.AlarmStore
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import me.jhot.swiftcurrent.shell.Overlay
import me.jhot.swiftcurrent.shell.overlays.AlarmsOverlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Rule as JUnitRule

/** The plain list and editor, driven through the overlay over a real store, so a tap is proven to write. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class AlarmScreensTest {
    @get:JUnitRule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneId.of("America/Denver")

    // 10:00 in Denver on Monday 2026-12-07.
    private val now = ZonedDateTime.of(2026, 12, 7, 10, 0, 0, 0, zone).toInstant()
    private val today = LocalDate.of(2026, 12, 7)
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), ClockDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val store = RoomAlarmStore(db)
    private var reconciles = 0
    private val presenter = AlarmsPresenter(store, { reconciles++ }, { now }, { zone })
    private val messages = mutableListOf<String>()
    private var dismissed = false

    // Not closed: the compose rule disposes the screen only after @After, so the list's flow and a save in flight would
    // still be reading a closed database, and their exceptions would surface in a later test.

    private fun save(alarm: Alarm) = runBlocking { store.save(alarm) }
    private fun stored() = runBlocking { store.readAll() }.map { it.first }

    /** The shell's overlay, as the editor leaves it. */
    private var shown: Overlay.Alarms? = null

    private fun show(
        overlay: Overlay.Alarms = Overlay.Alarms(),
        pickTime: PickTime = { _, _ -> },
        pickDate: PickDate = { _, _, _ -> },
        presenter: AlarmsPresenter = this.presenter,
    ) {
        shown = overlay
        compose.setContent {
            AlarmsOverlay(
                overlay = overlay,
                onEditorClosed = { shown = Overlay.Alarms() },
                presenter = presenter,
                scope = rememberCoroutineScope(),
                io = Dispatchers.IO,
                now = { now },
                zone = zone,
                onMessage = { messages += it },
                onDismiss = { dismissed = true },
                pickTime = pickTime,
                pickDate = pickDate,
                pickSound = { _, _ -> },
            )
        }
    }

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitForTag(tag: String) = compose.waitUntil(5_000) { exists(tag) }
    private fun waitForNoTag(tag: String) = compose.waitUntil(5_000) { !exists(tag) }

    private val time = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

    @Test
    fun card_showsDaysOrDate_name_time_andSwitch() {
        val gym = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY, WEDNESDAY, FRIDAY)), "Gym", enabled = true))
        val trip = save(Alarm(0, Rule.Once(LocalTime.of(9, 30), today.plusDays(8)), "", enabled = true))
        val off = save(Alarm(0, Rule.Once(LocalTime.of(6, 0), today.minusDays(1)), "Old", enabled = false))
        show()
        waitForTag("alarm-card-$gym")

        compose.onNodeWithTag("alarm-day-$gym", useUnmergedTree = true).assertTextEquals("Mon Wed Fri")
        compose.onNodeWithTag("alarm-name-$gym", useUnmergedTree = true).assertTextEquals("Gym")
        compose.onNodeWithTag("alarm-time-$gym", useUnmergedTree = true).assertTextEquals(time.format(LocalTime.of(7, 0)))
        compose.onNodeWithTag("alarm-switch-$gym").assertIsOn()
        compose.onNodeWithTag("alarm-day-$trip", useUnmergedTree = true).assertTextEquals("Scheduled for Tue, Dec 15")
        compose.onNodeWithTag("alarm-day-$off", useUnmergedTree = true).assertTextEquals("Not scheduled")
        compose.onNodeWithTag("alarm-switch-$off").assertIsOff()
    }

    @Test
    fun eventCard_showsTitleAndMinutesBefore() {
        val link = EventLink(OccurrenceKey(7, null), 1, "Standup", ZonedDateTime.of(2026, 12, 8, 9, 0, 0, 0, zone).toInstant())
        val id = save(Alarm(0, Rule.EventOffset(10, link), "Standup", enabled = true))
        show()
        waitForTag("alarm-card-$id")
        compose.onNodeWithTag("alarm-day-$id", useUnmergedTree = true).assertTextEquals("Standup, 10 min before")
        compose.onNodeWithTag("alarm-time-$id", useUnmergedTree = true).assertTextEquals(time.format(LocalTime.of(8, 50)))
    }

    @Test
    fun toggle_callsThePresenter_whichSavesAndReconciles() {
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), "", enabled = true))
        show()
        waitForTag("alarm-switch-$id")
        compose.onNodeWithTag("alarm-switch-$id").performClick()

        compose.waitUntil(5_000) { !stored().single().enabled }
        compose.waitUntil(5_000) { reconciles == 1 }
        compose.onNodeWithTag("alarm-switch-$id").assertIsOff()
    }

    @Test
    fun add_picksATime_andSavesAnEnabledOneOff() {
        var offered: LocalTime? = null
        show(pickTime = { initial, picked -> offered = initial; picked(LocalTime.of(6, 45)) })
        waitForTag("alarm-add")
        compose.onNodeWithTag("alarm-add").performClick()

        compose.waitUntil(5_000) { stored().isNotEmpty() }
        // The next whole hour, as Clock offers.
        assertEquals(LocalTime.of(11, 0), offered)
        assertEquals(Rule.Once(LocalTime.of(6, 45), today.plusDays(1)), stored().single().rule)
        assertTrue(stored().single().enabled)
    }

    @Test
    fun editor_save_writesTheChanges() {
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), "Gym", enabled = false))
        show()
        waitForTag("alarm-card-$id")
        compose.onNodeWithTag("alarm-card-$id").performClick()
        waitForTag("alarm-editor")

        compose.onNodeWithTag("alarm-day-FRIDAY").performClick()
        compose.onNodeWithTag("alarm-name").performTextClearance()
        compose.onNodeWithTag("alarm-name").performTextInput("Run")
        compose.onNodeWithTag("alarm-vibrate").performClick()
        compose.onNodeWithTag("alarm-editor-save").performClick()

        waitForNoTag("alarm-editor")
        val saved = stored().single()
        assertEquals(Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY, FRIDAY)), saved.rule)
        assertEquals("Run", saved.label)
        assertFalse(saved.vibrate)
        assertTrue(saved.enabled)
    }

    @Test
    fun editor_delete_removesTheAlarm() {
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), "Gym", enabled = true))
        show(Overlay.Alarms(editId = id))
        waitForTag("alarm-delete")
        compose.onNodeWithTag("alarm-delete").performClick()

        waitForNoTag("alarm-editor")
        compose.waitUntil(5_000) { stored().isEmpty() }
        compose.waitUntil(5_000) { messages == listOf("Alarm deleted") }
    }

    @Test
    fun editor_clearingAllDays_savesAOneOff() {
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), "", enabled = true))
        show(Overlay.Alarms(editId = id))
        waitForTag("alarm-pause")
        compose.onNodeWithTag("alarm-day-MONDAY").performClick()
        // A one-off has no pause.
        waitForNoTag("alarm-pause")
        compose.onNodeWithTag("alarm-editor-save").performClick()

        compose.waitUntil(5_000) { stored().single().rule is Rule.Once }
        assertEquals(Rule.Once(LocalTime.of(7, 0), today.plusDays(1)), stored().single().rule)
    }

    @Test
    fun editor_pastDate_isRefused() {
        show(Overlay.Alarms(draft = AlarmDraft(time = LocalTime.of(7, 0))), pickDate = { _, _, picked -> picked(today.minusDays(2)) })
        waitForTag("alarm-schedule")
        compose.onNodeWithTag("alarm-schedule").performClick()
        compose.onNodeWithTag("alarm-schedule-cancel").assertDoesNotExist()
    }

    // Another app's SET_ALARM without skip UI: the editor opens with its values, and nothing is saved until Save.
    @Test
    fun draftFromAnotherApp_savesNothingUntilSave() {
        show(Overlay.Alarms(draft = AlarmDraft(time = LocalTime.of(5, 30), label = "Flight")))
        waitForTag("alarm-editor")
        compose.onNodeWithTag("alarm-name").assert(hasText("Flight"))
        Thread.sleep(200)
        assertTrue(stored().isEmpty())
        compose.onNodeWithTag("alarm-editor-save").performClick()
        compose.waitUntil(5_000) { stored().isNotEmpty() }
        assertEquals("Flight", stored().single().label)
    }

    @Test
    fun back_closesTheEditor_thenTheList() {
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), "", enabled = true))
        show(Overlay.Alarms(editId = id))
        waitForTag("alarm-editor")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitForNoTag("alarm-editor")
        assertFalse(dismissed)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000) { dismissed }
    }

    // Review M4: a second tap while the first save is under way must not add a second alarm.
    @Test
    fun editor_doubleSaveTap_savesOnce() {
        // The first write is held until the second tap has landed, so the sheet is still there for it.
        val release = CompletableDeferred<Unit>()
        val held = object : AlarmStore by store {
            override suspend fun save(alarm: Alarm): Long {
                release.await()
                return store.save(alarm)
            }
        }
        show(
            Overlay.Alarms(draft = AlarmDraft(time = LocalTime.of(5, 30))),
            presenter = AlarmsPresenter(held, { reconciles++ }, { now }, { zone }),
        )
        waitForTag("alarm-editor-save")
        compose.onNodeWithTag("alarm-editor-save").performClick()
        compose.onNodeWithTag("alarm-editor-save").performClick()
        release.complete(Unit)

        waitForNoTag("alarm-editor")
        compose.waitUntil(5_000) { stored().isNotEmpty() }
        Thread.sleep(300)
        assertEquals(1, stored().size)
    }

    // Review M5: once saved, the shell's overlay no longer holds the draft, so a recreated activity cannot reopen it.
    @Test
    fun editor_saved_leavesThePlainListAsTheOverlay() {
        show(Overlay.Alarms(draft = AlarmDraft(time = LocalTime.of(5, 30))))
        waitForTag("alarm-editor-save")
        compose.onNodeWithTag("alarm-editor-save").performClick()
        waitForNoTag("alarm-editor")
        assertEquals(Overlay.Alarms(), shown)
    }

    @Test
    fun editor_dismissed_leavesThePlainListAsTheOverlay() {
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), "", enabled = true))
        show(Overlay.Alarms(editId = id))
        waitForTag("alarm-editor")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitForNoTag("alarm-editor")
        assertEquals(Overlay.Alarms(), shown)
    }
}
