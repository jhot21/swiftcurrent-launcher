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
import me.jhot.swiftcurrent.alarms.AlarmRule
import me.jhot.swiftcurrent.alarms.AlarmState
import me.jhot.swiftcurrent.alarms.EventAlarm
import me.jhot.swiftcurrent.alarms.EventAlarms
import me.jhot.swiftcurrent.alarms.OccurrenceKey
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
    )

    private fun event(title: String = "Standup", id: Long = 7, start: Instant = Instant.parse("2026-12-12T18:00:00Z")) =
        AgendaEvent(title, start, start.plusSeconds(3600), false, null, 0, 1, eventId = id)

    private fun alarm(
        state: AlarmState,
        key: OccurrenceKey = event().key,
        at: Instant = Instant.parse("2026-12-12T17:50:00Z"),
    ) = EventAlarm(0, key, 1, "Standup", at.plusSeconds(600), AlarmRule.BeforeStart(10), at, "label", state)

    private suspend fun join(scope: CoroutineScope = this.scope) {
        scope.coroutineContext[Job]!!.children.toList().joinAll()
    }

    private fun stored(): List<EventAlarm> = runBlocking { deps.eventAlarms.all.first() }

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
    fun only_a_waiting_or_in_clock_row_counts_as_an_alarm() {
        val key = event().key
        val subject = actions()

        assertTrue(subject.hasAlarm(listOf(alarm(AlarmState.WAITING)), key))
        assertTrue(subject.hasAlarm(listOf(alarm(AlarmState.IN_CLOCK)), key))
        assertFalse(subject.hasAlarm(listOf(alarm(AlarmState.REMOVE)), key))
        assertFalse(subject.hasAlarm(listOf(alarm(AlarmState.DROPPED)), key))
        assertFalse(subject.hasAlarm(listOf(alarm(AlarmState.WAITING, OccurrenceKey(99, null))), key))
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

        subject.create(event(start = Instant.parse("2026-12-04T11:00:00Z")), AlarmRule.BeforeStart(10), "no clock", "past")
        join()
        assertEquals(listOf("past"), notices)

        subject.create(event(start = Instant.parse("2026-12-12T18:00:00Z")), AlarmRule.BeforeStart(10), "no clock", "past")
        join()
        assertEquals(listOf("past"), notices)
        assertEquals(1, stored().size)
    }

    @Test
    fun create_says_when_no_clock_took_it() = runBlocking {
        deps.nowMillis = Instant.parse("2026-12-04T12:00:00Z").toEpochMilli()
        deps.fakeAlarmPlatform.takesAlarms = false
        val subject = actions()

        subject.create(event(start = Instant.parse("2026-12-04T12:10:00Z")), AlarmRule.BeforeStart(5), "no clock", "past")
        join()

        assertEquals(listOf("no clock"), notices)
        assertTrue(stored().isEmpty())
    }

    @Test
    fun remove_for_drops_the_occurrences_alarm() = runBlocking {
        val subject = actions()
        deps.eventAlarms.create(event(), AlarmRule.BeforeStart(10))
        assertEquals(1, stored().size)

        subject.removeFor(event().key)
        join()

        assertTrue(stored().isEmpty())
    }

    @Test
    fun remove_drops_one_row() = runBlocking {
        val subject = actions()
        val one = event("One", id = 1)
        val two = event("Two", id = 2)
        deps.eventAlarms.create(one, AlarmRule.BeforeStart(10))
        deps.eventAlarms.create(two, AlarmRule.BeforeStart(10))
        val id = stored().first { it.key == one.key }.id

        subject.remove(id)
        join()

        assertEquals(listOf(two.key), stored().map { it.key })
    }

    @Test
    fun without_alarm_logic_nothing_happens() = runBlocking {
        val subject = actions(alarms = null)

        subject.create(event(), AlarmRule.BeforeStart(10), "no clock", "past")
        subject.removeFor(event().key)
        subject.remove(1)
        join()

        assertTrue(notices.isEmpty())
        assertTrue(stored().isEmpty())
    }

    @Test
    fun a_scope_cancelled_before_dispatch_drops_the_request() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val child = CoroutineScope(SupervisorJob() + dispatcher)
        val subject = actions(scope = child)

        subject.create(event(), AlarmRule.BeforeStart(10), "no clock", "past")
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
