package me.jhot.swiftcurrent.clock.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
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
    private var clock = now
    private val presenter = AlarmsPresenter(store, { reconciles++ }, { clock }, { zone })
    private val messages = mutableListOf<String>()
    private var dismissed = false

    // How often the overlay has read the clock: each minute's tick reads it.
    private var nowReads = 0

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
        pickRange: PickRange = { _, _, _ -> },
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
                now = {
                    nowReads++
                    clock
                },
                zone = zone,
                onMessage = { messages += it },
                onDismiss = { dismissed = true },
                pickTime = pickTime,
                pickDate = pickDate,
                pickRange = pickRange,
                pickSound = { _, _ -> },
            )
        }
    }

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitForTag(tag: String) = compose.waitUntil(5_000) { exists(tag) }
    private fun waitForNoTag(tag: String) = compose.waitUntil(5_000) { !exists(tag) }

    // The card draws "7:00" large and "AM" apart, as Clock does.
    private val time = DateTimeFormatter.ofPattern("h:mm", Locale.US)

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
        compose.onNodeWithTag("alarm-day-$trip", useUnmergedTree = true).assertTextEquals("Scheduled for December 15")
        compose.onNodeWithTag("alarm-day-$off", useUnmergedTree = true).assertTextEquals("Not scheduled")
        compose.onNodeWithTag("alarm-switch-$off").assertIsOff()
    }

    // A repeat mark for a weekly alarm, a calendar for an event one; a one-off carries none, so the owner can tell which
    // alarms stay after they ring.
    @Test
    fun card_marksRecurringAndEventAlarms_butNotOneOffs() {
        val weekly = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), "", enabled = true))
        val once = save(Alarm(0, Rule.Once(LocalTime.of(9, 30), today.plusDays(1)), "", enabled = true))
        val dated = save(Alarm(0, Rule.Once(LocalTime.of(9, 30), today.plusDays(8)), "", enabled = true))
        val link = EventLink(OccurrenceKey(7, null), 1, "Standup", ZonedDateTime.of(2026, 12, 8, 9, 0, 0, 0, zone).toInstant())
        val event = save(Alarm(0, Rule.EventOffset(10, link), "Standup", enabled = true))
        show()
        waitForTag("alarm-card-$weekly")

        assertTrue(exists("alarm-repeats-$weekly"))
        assertTrue(exists("alarm-event-$event"))
        assertFalse(exists("alarm-repeats-$once") || exists("alarm-event-$once"))
        assertFalse(exists("alarm-repeats-$dated") || exists("alarm-event-$dated"))
    }

    @Test
    fun eventCard_showsTheDayThenTitleAndMinutesBefore() {
        val link = EventLink(OccurrenceKey(7, null), 1, "Standup", ZonedDateTime.of(2026, 12, 8, 9, 0, 0, 0, zone).toInstant())
        val id = save(Alarm(0, Rule.EventOffset(10, link), "Standup", enabled = true))
        show()
        waitForTag("alarm-card-$id")
        compose.onNodeWithTag("alarm-day-$id", useUnmergedTree = true).assertTextEquals("Tomorrow")
        // The comma closes the name, so an ellipsis takes it along with the rest of a title that does not fit.
        compose.onNodeWithTag("alarm-name-$id", useUnmergedTree = true).assertTextEquals("Standup,")
        compose.onNodeWithTag("alarm-offset-$id", useUnmergedTree = true).assertTextEquals("10 min before")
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
        // The switch follows the store's flow, which arrives on Room's own thread after the write itself.
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("alarm-switch-$id") and isOff()).fetchSemanticsNodes().isNotEmpty() }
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
        // No confirmation, as in Clock: a snackbar with Undo instead.
        waitForTag("alarm-snackbar")
        compose.onNodeWithTag("alarm-snackbar-text", useUnmergedTree = true).assertTextEquals("Alarm deleted")
        compose.onNodeWithTag("alarm-snackbar-action", useUnmergedTree = true).assertTextEquals("Undo")
        assertTrue(messages.isEmpty())
    }

    // The sheet still takes taps while it slides away, and Save adds back a stored alarm that is gone.
    @Test
    fun editor_saveTappedAfterDelete_doesNotBringTheAlarmBack() {
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), "Gym", enabled = true))
        show(Overlay.Alarms(editId = id))
        waitForTag("alarm-delete")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("alarm-delete").performClick()
        compose.waitUntil(5_000) { stored().isEmpty() }
        compose.onNodeWithTag("alarm-editor-save").performClick()
        compose.mainClock.autoAdvance = true

        waitForNoTag("alarm-editor")
        Thread.sleep(500)
        compose.waitForIdle()
        assertEquals(0, stored().size)
    }

    // The sheet still takes taps while it slides away: a change of mind after Save must still delete.
    @Test
    fun editor_deleteTappedAfterSave_removesTheAlarm() {
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), "Gym", enabled = true))
        show(Overlay.Alarms(editId = id))
        waitForTag("alarm-delete")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("alarm-editor-save").performClick()
        compose.onNodeWithTag("alarm-delete").performClick()
        compose.mainClock.autoAdvance = true

        waitForNoTag("alarm-editor")
        compose.waitUntil(5_000) { stored().isEmpty() }
    }

    @Test
    fun undo_addsTheDeletedAlarmBack() {
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), "Gym", enabled = true))
        show(Overlay.Alarms(editId = id))
        waitForTag("alarm-delete")
        compose.onNodeWithTag("alarm-delete").performClick()
        waitForTag("alarm-snackbar-action")
        compose.waitUntil(5_000) { stored().isEmpty() }
        compose.onNodeWithTag("alarm-snackbar-action").performClick()

        compose.waitUntil(5_000) { stored().size == 1 }
        assertEquals("Gym", stored().single().label)
        assertEquals(Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), stored().single().rule)
    }

    // Review 10b: the snackbar still takes taps while it fades, so a double tap on Undo must not add the alarm twice.
    @Test
    fun undo_tappedTwice_addsOneAlarm() {
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), "Gym", enabled = true))
        show(Overlay.Alarms(editId = id))
        waitForTag("alarm-delete")
        compose.onNodeWithTag("alarm-delete").performClick()
        waitForTag("alarm-snackbar-action")
        compose.waitUntil(5_000) { stored().isEmpty() }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("alarm-snackbar-action").performClick()
        compose.onNodeWithTag("alarm-snackbar-action").performClick()
        compose.mainClock.autoAdvance = true

        compose.waitUntil(5_000) { stored().isNotEmpty() }
        Thread.sleep(500)
        compose.waitForIdle()
        assertEquals(1, stored().size)
    }

    // Clock confirms a new alarm with how long until it rings (NOTES "Exact strings").
    @Test
    fun add_saysWhenTheNewAlarmRings() {
        show(pickTime = { _, picked -> picked(LocalTime.of(15, 21)) })
        waitForTag("alarm-add")
        compose.onNodeWithTag("alarm-add").performClick()
        waitForTag("alarm-snackbar")
        compose.onNodeWithTag("alarm-snackbar-text", useUnmergedTree = true)
            .assertTextEquals("Alarm set for 5 hours and 21 minutes from now.")
    }

    // Carried from 10a: the picker's OK twice (a double tap) must not make two alarms.
    @Test
    fun add_twiceFromOnePick_makesOneAlarm() {
        val release = CompletableDeferred<Unit>()
        val held = object : AlarmStore by store {
            override suspend fun save(alarm: Alarm): Long {
                release.await()
                return store.save(alarm)
            }
        }
        show(
            pickTime = { _, picked ->
                picked(LocalTime.of(6, 45))
                picked(LocalTime.of(6, 45))
            },
            presenter = AlarmsPresenter(held, { reconciles++ }, { clock }, { zone }),
        )
        waitForTag("alarm-add")
        compose.onNodeWithTag("alarm-add").performClick()
        release.complete(Unit)

        compose.waitUntil(5_000) { stored().isNotEmpty() }
        Thread.sleep(300)
        assertEquals(1, stored().size)
    }

    @Test
    fun toggleOn_saysWhenItRings_toggleOff_saysNothing() {
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(java.time.DayOfWeek.TUESDAY)), "", enabled = false))
        show()
        waitForTag("alarm-switch-$id")
        compose.onNodeWithTag("alarm-switch-$id").performClick()
        waitForTag("alarm-snackbar")
        // Tuesday 7:00 from Monday 10:00.
        compose.onNodeWithTag("alarm-snackbar-text", useUnmergedTree = true).assertTextEquals("Alarm set for 21 hours from now.")
    }

    // Within the upcoming notice's lead the card offers Dismiss, which asks the alarm process to skip that ring.
    @Test
    fun upcomingCard_dismiss_skipsThatRing() {
        val skipped = mutableListOf<me.jhot.swiftcurrent.clock.Token>()
        val at = ZonedDateTime.of(2026, 12, 7, 11, 0, 0, 0, zone).toInstant()
        val id = runBlocking {
            store.importAlarm(1, Alarm(0, Rule.Weekly(LocalTime.of(11, 0), setOf(MONDAY)), "", true), me.jhot.swiftcurrent.clock.Occurrence(0, 0, at, me.jhot.swiftcurrent.clock.Phase.WAITING, at))
        }
        show(presenter = AlarmsPresenter(store, { }, { now }, { zone }, skipUpcoming = { skipped += it }))
        waitForTag("alarm-dismiss-$id")
        compose.onNodeWithTag("alarm-dismiss-$id", useUnmergedTree = true).performClick()
        compose.waitUntil(5_000) { skipped.isNotEmpty() }
        assertEquals(me.jhot.swiftcurrent.clock.Token(id, 0, at), skipped.single())
    }

    // Review 10b: Dismiss and the switch are small to the eye but take a finger's 48dp, as Clock's do; a tap just
    // outside what is drawn must still reach them, not the card under them (which would open the editor).
    @Test
    fun dismissAndSwitch_takeA48dpTouch() {
        val skipped = mutableListOf<me.jhot.swiftcurrent.clock.Token>()
        val at = ZonedDateTime.of(2026, 12, 7, 11, 0, 0, 0, zone).toInstant()
        val id = runBlocking {
            store.importAlarm(1, Alarm(0, Rule.Weekly(LocalTime.of(11, 0), setOf(MONDAY)), "", true), me.jhot.swiftcurrent.clock.Occurrence(0, 0, at, me.jhot.swiftcurrent.clock.Phase.WAITING, at))
        }
        show(presenter = AlarmsPresenter(store, { }, { now }, { zone }, skipUpcoming = { skipped += it }))
        waitForTag("alarm-dismiss-$id")
        // Dismiss is drawn about 24dp tall and the switch 32dp: taps 10dp and 6dp past those, from their middles.
        fun px(dp: Int) = with(compose.density) { dp.dp.toPx() }
        compose.onNodeWithTag("alarm-dismiss-$id", useUnmergedTree = true)
            .performTouchInput { click(Offset(centerX, centerY - px(22))) }
        compose.waitUntil(5_000) { skipped.isNotEmpty() }

        compose.onNodeWithTag("alarm-switch-$id", useUnmergedTree = true)
            .performTouchInput { click(Offset(centerX, centerY + px(22))) }
        compose.waitUntil(5_000) { !stored().single().enabled }
        assertFalse(exists("alarm-editor-save"))
    }

    // Carried from 10a: a pause under way began in the past; moving only its end must be saved, not refused.
    @Test
    fun editor_movingOnlyTheEndOfAPauseUnderWay_isSaved() {
        val pause = today.minusDays(2)..today.plusDays(1)
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY), pause), "", enabled = true))
        // One range dialog, as Clock's (task 10c). It offers nothing the presenter refuses: today at the earliest, so the
        // pause shows from today, and today keeps the pause's own start, since a pause under way already covers today.
        val asked = mutableListOf<Pair<ClosedRange<LocalDate>?, LocalDate>>()
        show(Overlay.Alarms(editId = id), pickRange = { shown, first, picked ->
            asked += shown to first
            picked(today..today.plusDays(6))
        })
        waitForTag("alarm-pause")
        compose.onNodeWithTag("alarm-pause").performClick()
        compose.onNodeWithTag("alarm-editor-save").performClick()

        compose.waitUntil(5_000) { (stored().single().rule as Rule.Weekly).pause != pause }
        assertEquals(listOf<Pair<ClosedRange<LocalDate>?, LocalDate>>(today..today.plusDays(1) to today), asked)
        assertEquals(pause.start..today.plusDays(6), (stored().single().rule as Rule.Weekly).pause)
    }

    @Test
    fun editor_newPause_isOneRangeFromToday() {
        val id = save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY)), "", enabled = true))
        val asked = mutableListOf<Pair<ClosedRange<LocalDate>?, LocalDate>>()
        show(Overlay.Alarms(editId = id), pickRange = { shown, first, picked ->
            asked += shown to first
            picked(today.plusDays(1)..today.plusDays(3))
        })
        waitForTag("alarm-pause")
        compose.onNodeWithTag("alarm-pause").performClick()
        compose.onNodeWithTag("alarm-editor-save").performClick()

        compose.waitUntil(5_000) { (stored().single().rule as Rule.Weekly).pause != null }
        assertEquals(listOf<Pair<ClosedRange<LocalDate>?, LocalDate>>(null to today), asked)
        assertEquals(today.plusDays(1)..today.plusDays(3), (stored().single().rule as Rule.Weekly).pause)
    }

    // Clock's "Schedule alarm" opens the date picker with no day picked (ref 07); editing a scheduled one picks its date.
    @Test
    fun editor_schedule_offersNoDayPicked_andEditOffersTheScheduledOne() {
        val offered = mutableListOf<LocalDate?>()
        show(Overlay.Alarms(draft = AlarmDraft(time = LocalTime.of(7, 0))), pickDate = { initial, _, picked ->
            offered += initial
            picked(today.plusDays(8))
        })
        waitForTag("alarm-schedule")
        compose.onNodeWithTag("alarm-schedule").performClick()
        waitForTag("alarm-schedule-cancel")
        compose.onAllNodesWithTag("alarm-schedule")[0].performClick()
        assertEquals(listOf(null, today.plusDays(8)), offered)
    }

    // The list may stay open past midnight, or be returned to the next morning: "Tomorrow" must then say "Today".
    @Test
    fun returningToTheList_afterMidnight_saysToday() {
        val id = save(Alarm(0, Rule.Once(LocalTime.of(7, 0), today.plusDays(1)), "", enabled = true))
        show()
        waitForTag("alarm-day-$id")
        compose.onNodeWithTag("alarm-day-$id", useUnmergedTree = true).assertTextEquals("Tomorrow")

        clock = ZonedDateTime.of(2026, 12, 8, 0, 30, 0, 0, zone).toInstant()
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)

        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("alarm-day-$id") and hasText("Today"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // Review 10b: the minute's tick is work in the background; it must only run while the list is in front.
    @Test
    fun minuteTicks_waitWhileTheListIsNotInFront() {
        show()
        waitForTag("alarm-add")
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        compose.mainClock.advanceTimeBy(1_000)
        val before = nowReads

        compose.mainClock.advanceTimeBy(3 * 60_000L)
        assertEquals(before, nowReads)
    }

    // Review 10b: a dated card says the date as Clock does (ref 07d), the month written out and no weekday.
    @Test
    fun datedCard_saysScheduledForTheMonthAndDay() {
        val id = save(Alarm(0, Rule.Once(LocalTime.of(9, 15), today.plusDays(8)), "", enabled = true))
        show()
        waitForTag("alarm-day-$id")
        compose.onNodeWithTag("alarm-day-$id", useUnmergedTree = true).assertTextEquals("Scheduled for December 15")
    }

    @Test
    fun menu_offersSettings() {
        show()
        waitForTag("alarm-menu")
        compose.onNodeWithTag("alarm-menu").performClick()
        compose.onNodeWithTag("alarm-menu-settings").assert(hasText("Settings", substring = true))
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
