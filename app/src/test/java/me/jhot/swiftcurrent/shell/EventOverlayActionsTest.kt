package me.jhot.swiftcurrent.shell

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.EventLink
import me.jhot.swiftcurrent.agenda.EventMenuActions
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import me.jhot.swiftcurrent.agenda.LocationIntentSpec
import me.jhot.swiftcurrent.agenda.send.EventDetails
import me.jhot.swiftcurrent.agenda.send.EventSendAction
import me.jhot.swiftcurrent.agenda.send.SendContent
import me.jhot.swiftcurrent.agenda.send.ShareAction
import me.jhot.swiftcurrent.agenda.send.TaskAction
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.SILENT
import me.jhot.swiftcurrent.clock.events.EventAlarms
import me.jhot.swiftcurrent.clock.events.EventTiming
import me.jhot.swiftcurrent.clock.events.FollowCalendar
import me.jhot.swiftcurrent.clock.events.eventLink
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.search.LaunchGate
import me.jhot.swiftcurrent.search.LaunchOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
@OptIn(ExperimentalCoroutinesApi::class)
class EventOverlayActionsTest {
    private val deps = FakeDependencies(LauncherData(), emptyList())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val started = mutableListOf<Intent>()
    private val notices = mutableListOf<String>()

    private fun launcher() = Launcher(
        deps,
        LaunchGate(CoroutineScope(Dispatchers.Unconfined), { Dispatchers.Unconfined }, { "could not launch" }, {}),
        { emptyList() },
        { false },
        { "could not launch" },
    )

    private fun actions(
        scope: CoroutineScope = this.scope,
        alarms: EventAlarms? = deps.eventAlarms,
        description: (Long) -> String? = { null },
        startActivity: (Intent) -> LaunchOutcome = { started += it; LaunchOutcome.Launched },
    ) = EventOverlayActions(
        scope = scope,
        io = { Dispatchers.Unconfined },
        alarms = alarms,
        launcher = launcher(),
        description = description,
        startActivity = startActivity,
        onNotice = { notices += it },
        afterSave = { saved++ },
    )

    private var saved = 0

    private fun event(title: String = "Standup", id: Long = 7, start: Instant = Instant.parse("2026-12-12T18:00:00Z")) =
        AgendaEvent(title, start, start.plusSeconds(3600), false, null, 0, 1, eventId = id)

    private fun alarm(
        key: OccurrenceKey = event().key,
        enabled: Boolean = true,
        dropped: Boolean = false,
    ) = Alarm(
        0,
        Rule.EventOffset(10, FollowCalendar.link(event()).copy(key = key)),
        "Standup",
        enabled = enabled,
        dropped = dropped,
    )

    private suspend fun join(scope: CoroutineScope = this.scope) {
        scope.coroutineContext[Job]!!.children.toList().joinAll()
    }

    private fun stored(): List<Alarm> = runBlocking { deps.eventAlarms.all.first() }

    @Test
    fun the_menu_lists_installed_send_apps_then_links_then_share() {
        val link = EventMenuActions.links("https://meet.example.com/room", null).single()

        val menu = actions().menu("https://meet.example.com/room", null, setOf("org.tasks"))

        assertEquals(
            listOf(EventMenuEntry.Send(TaskAction), EventMenuEntry.Link(link), EventMenuEntry.Send(ShareAction)),
            menu,
        )
    }

    @Test
    fun share_is_there_with_nothing_installed() {
        assertEquals(
            listOf(EventMenuEntry.Send(ShareAction)),
            actions().menu(null, null, emptySet()),
        )
    }

    @Test
    fun only_a_live_alarm_of_the_occurrence_counts() {
        val key = event().key
        val subject = actions()

        assertTrue(subject.hasAlarm(listOf(alarm()), key))
        assertFalse(subject.hasAlarm(listOf(alarm(dropped = true)), key))
        assertFalse(subject.hasAlarm(listOf(alarm(enabled = false)), key))
        assertFalse(subject.hasAlarm(listOf(alarm(OccurrenceKey(99, null))), key))
    }

    @Test
    fun a_send_reads_the_description_at_launch_time() = runBlocking {
        var latest: String? = null
        var reads = 0
        val action = RecordingAction()
        val subject = actions(
            description = { id ->
                assertEquals(7L, id)
                reads++
                latest
            },
        )

        subject.menu(null, "as the sheet was drawn", emptySet())
        assertEquals(0, reads)

        latest = "read at launch"
        subject.send(action, event(), "Standup", ZoneId.of("UTC"), Locale.US)
        join()

        assertEquals(listOf("read at launch"), action.details.map { it.description })
    }

    @Test
    fun a_link_tries_each_spec_until_one_launches() = runBlocking {
        val first = LocationIntentSpec("android.intent.action.VIEW", "geo:0,0?q=room")
        val second = LocationIntentSpec("android.intent.action.VIEW", "https://maps.example.com/room")
        val subject = actions(startActivity = { intent ->
            started += intent
            if (intent.dataString == first.uri) LaunchOutcome.Failed("no maps") else LaunchOutcome.Launched
        })

        subject.open(EventLink(EventLink.Kind.MAPS, listOf(first, second)))
        join()

        assertEquals(listOf(first.uri, second.uri), started.map { it.dataString })
    }

    @Test
    fun create_gives_a_notice_for_a_past_time_and_none_when_saved() = runBlocking {
        deps.nowMillis = Instant.parse("2026-12-04T12:00:00Z").toEpochMilli()
        val subject = actions()

        subject.save(event(start = Instant.parse("2026-12-04T11:00:00Z")), EventTiming.BeforeStart(10), "past")
        join()
        assertEquals(listOf("past"), notices)
        assertEquals(0, deps.alarmReconciles.get())
        // Nothing made, so the notification permission is not asked for.
        assertEquals(0, saved)

        val later = event(start = Instant.parse("2026-12-12T18:00:00Z"))
        subject.save(later, EventTiming.BeforeStart(10), "past")
        join()
        assertEquals(listOf("past"), notices)
        // Labelled by the event's title alone, and set by the alarm process, never here.
        assertEquals(listOf(Alarm(stored().single().id, Rule.EventOffset(10, FollowCalendar.link(later)), "Standup", true)), stored())
        assertEquals(1, deps.alarmReconciles.get())
        // Made: the notification permission is asked for, as after a save in the list.
        assertEquals(1, saved)
    }

    @Test
    fun a_picked_time_is_kept_as_its_instant() = runBlocking {
        deps.nowMillis = Instant.parse("2026-12-04T12:00:00Z").toEpochMilli()
        val at = Instant.parse("2026-12-12T07:30:00Z")

        actions().save(event(), EventTiming.At(at), "past")
        join()

        assertEquals(Rule.EventFixed(at, FollowCalendar.link(event())), stored().single().rule)
    }

    private fun atNoon() {
        deps.nowMillis = Instant.parse("2026-12-04T12:00:00Z").toEpochMilli()
    }

    private fun save(timing: EventTiming, editing: Long? = null, subject: EventOverlayActions = actions()) = runBlocking {
        subject.save(event(), timing, "past", editing)
        join()
    }

    private fun offsets(): List<Int> = stored().map { (it.rule as Rule.EventOffset).minutes }.sorted()

    /** Stores [alarm] as one the alarm process is ringing or has snoozed, and returns its id. */
    private fun inPhase(phase: Phase, alarm: Alarm, legacy: Long = 1): Long = runBlocking {
        val now = Instant.ofEpochMilli(deps.nowMillis)
        deps.alarmStore.importAlarm(legacy, alarm, Occurrence(0, 0, now, phase, now))
    }

    @Test
    fun a_second_time_adds_an_alarm() {
        atNoon()

        save(EventTiming.BeforeStart(60))
        save(EventTiming.BeforeStart(15))

        assertEquals(listOf(15, 60), offsets())
    }

    @Test
    fun editing_changes_only_that_alarm_and_keeps_its_name_sound_and_vibration() {
        atNoon()
        val edited = runBlocking { deps.alarmStore.save(alarm().copy(label = "Leave", vibrate = false, ringtone = SILENT)) }
        save(EventTiming.BeforeStart(60))

        save(EventTiming.BeforeStart(30), editing = edited)

        assertEquals(listOf(30, 60), offsets())
        val changed = stored().single { (it.rule as Rule.EventOffset).minutes == 30 }
        assertEquals(Triple("Leave", false, SILENT), Triple(changed.label, changed.vibrate, changed.ringtone))
        assertTrue(changed.enabled)
    }

    @Test
    fun editing_an_alarm_that_is_gone_saves_a_new_one() {
        atNoon()

        save(EventTiming.BeforeStart(30), editing = 999)

        assertEquals(listOf(30), offsets())
    }

    @Test
    fun editing_a_ringing_or_snoozed_alarm_adds_one_and_leaves_that_one() {
        atNoon()
        for (phase in listOf(Phase.RINGING, Phase.SNOOZED)) {
            runBlocking { stored().forEach { deps.alarmStore.delete(it.id) } }
            val id = inPhase(phase, alarm().copy(label = "Leave", vibrate = false), legacy = phase.ordinal + 1L)

            save(EventTiming.BeforeStart(30), editing = id)

            assertEquals(phase.name, listOf(10, 30), offsets())
            assertEquals(listOf("Leave", "Leave"), stored().map { it.label })
            assertEquals(listOf(false, false), stored().map { it.vibrate })
            assertTrue(stored().any { it.id == id })
        }
    }

    @Test
    fun saving_the_time_a_ringing_alarm_has_does_not_delete_it() {
        atNoon()
        val id = inPhase(Phase.RINGING, alarm())

        save(EventTiming.BeforeStart(10))

        assertTrue(stored().any { it.id == id })
    }

    @Test
    fun editing_finds_the_alarm_by_id_after_its_occurrence_was_rekeyed() {
        atNoon()
        val id = runBlocking { deps.alarmStore.save(alarm(key = OccurrenceKey(99, 5))) }

        save(EventTiming.BeforeStart(30), editing = id)

        assertEquals(listOf(30), offsets())
    }

    @Test
    fun a_ring_time_the_event_already_has_leaves_one_alarm() {
        atNoon()
        save(EventTiming.BeforeStart(15))
        save(EventTiming.BeforeStart(15))
        assertEquals(listOf(15), offsets())

        save(EventTiming.BeforeStart(60))
        val sixty = stored().single { (it.rule as Rule.EventOffset).minutes == 60 }.id
        save(EventTiming.BeforeStart(15), editing = sixty)

        assertEquals(listOf(15), offsets())
    }

    @Test
    fun saving_the_time_of_a_switched_off_alarm_turns_it_on() {
        atNoon()
        runBlocking { deps.alarmStore.save(alarm(enabled = false)) }

        save(EventTiming.BeforeStart(10))

        assertTrue(stored().single().enabled)
    }

    @Test
    fun a_dropped_alarm_stays_when_another_is_added() {
        atNoon()
        runBlocking { deps.alarmStore.save(alarm(dropped = true)) }

        save(EventTiming.BeforeStart(30))

        assertEquals(listOf(10, 30), offsets())
    }

    @Test
    fun a_past_time_saves_nothing_and_keeps_the_edited_alarm() {
        atNoon()
        val id = runBlocking { deps.alarmStore.save(alarm()) }
        val before = stored()

        save(EventTiming.At(Instant.parse("2026-12-04T11:00:00Z")), editing = id)

        assertEquals(listOf("past"), notices)
        assertEquals(before, stored())
    }

    @Test
    fun remove_drops_only_that_alarm() = runBlocking {
        atNoon()
        save(EventTiming.BeforeStart(10))
        save(EventTiming.BeforeStart(60))
        val asked = deps.alarmReconciles.get()

        actions().remove(stored().single { (it.rule as Rule.EventOffset).minutes == 10 }.id)
        join()

        assertEquals(listOf(60), offsets())
        assertEquals(asked + 1, deps.alarmReconciles.get())
    }

    @Test
    fun remove_for_drops_the_occurrences_alarm() = runBlocking {
        val subject = actions()
        deps.eventAlarms.save(event(), EventTiming.BeforeStart(10))
        deps.eventAlarms.save(event("Two", id = 2), EventTiming.BeforeStart(10))
        assertEquals(2, stored().size)
        val asked = deps.alarmReconciles.get()

        subject.removeFor(event().key)
        join()

        assertEquals(listOf(OccurrenceKey(2, null)), stored().map { it.rule.eventLink!!.key })
        assertEquals(asked + 1, deps.alarmReconciles.get())
    }

    @Test
    fun without_alarm_logic_nothing_happens() = runBlocking {
        val subject = actions(alarms = null)

        subject.save(event(), EventTiming.BeforeStart(10), "past")
        subject.removeFor(event().key)
        join()

        assertTrue(notices.isEmpty())
        assertTrue(stored().isEmpty())
    }

    @Test
    fun a_scope_cancelled_before_dispatch_drops_the_request() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val child = CoroutineScope(SupervisorJob() + dispatcher)
        val subject = actions(scope = child)

        subject.save(event(), EventTiming.BeforeStart(10), "past")
        child.cancel()
        advanceUntilIdle()

        assertTrue(notices.isEmpty())
        assertTrue(stored().isEmpty())
    }

    /** An action that keeps the details it was sent, so a test can see what the launch read. */
    private class RecordingAction : EventSendAction {
        val details = mutableListOf<EventDetails>()
        override val id = "recording"
        override val packageName: String? = null
        override val label = 0
        override val icon = EventMenuIcon.LINK

        override fun content(details: EventDetails): SendContent {
            this.details += details
            return SendContent("subject", "text")
        }
    }
}
