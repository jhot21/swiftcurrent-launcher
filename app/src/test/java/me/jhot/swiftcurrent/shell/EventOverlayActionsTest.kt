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
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Rule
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

        subject.create(event(start = Instant.parse("2026-12-04T11:00:00Z")), EventTiming.BeforeStart(10), "past")
        join()
        assertEquals(listOf("past"), notices)
        assertEquals(0, deps.alarmReconciles.get())
        // Nothing made, so the notification permission is not asked for.
        assertEquals(0, saved)

        val later = event(start = Instant.parse("2026-12-12T18:00:00Z"))
        subject.create(later, EventTiming.BeforeStart(10), "past")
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

        actions().create(event(), EventTiming.At(at), "past")
        join()

        assertEquals(Rule.EventFixed(at, FollowCalendar.link(event())), stored().single().rule)
    }

    @Test
    fun create_replaces_the_occurrences_alarm_dropped_or_not() = runBlocking {
        deps.nowMillis = Instant.parse("2026-12-04T12:00:00Z").toEpochMilli()
        deps.alarmStore.save(alarm(dropped = true))
        deps.alarmStore.save(alarm())
        val other = event("Other", id = 8)
        deps.eventAlarms.create(other, EventTiming.BeforeStart(10))

        actions().create(event(), EventTiming.BeforeStart(30), "past")
        join()

        assertEquals(
            setOf(other.key to 10, event().key to 30),
            stored().map { it.rule.eventLink!!.key to (it.rule as Rule.EventOffset).minutes }.toSet(),
        )
    }

    @Test
    fun remove_for_drops_the_occurrences_alarm() = runBlocking {
        val subject = actions()
        deps.eventAlarms.create(event(), EventTiming.BeforeStart(10))
        deps.eventAlarms.create(event("Two", id = 2), EventTiming.BeforeStart(10))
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

        subject.create(event(), EventTiming.BeforeStart(10), "past")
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

        subject.create(event(), EventTiming.BeforeStart(10), "past")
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
