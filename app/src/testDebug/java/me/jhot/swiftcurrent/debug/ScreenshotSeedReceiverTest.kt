package me.jhot.swiftcurrent.debug

import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.CalendarAccess
import me.jhot.swiftcurrent.agenda.CalendarInfo
import me.jhot.swiftcurrent.agenda.CalendarRepository
import me.jhot.swiftcurrent.clock.events.EventAlarms
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import me.jhot.swiftcurrent.shell.FakeStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowBuild
import org.w3c.dom.Element
import java.io.File
import java.time.Instant
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
class ScreenshotSeedReceiverTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, ClockDatabase::class.java).allowMainThreadQueries().build()
    private val now = Instant.parse("2026-03-02T12:00:00Z")
    private val store = FakeStore()
    private val event = AgendaEvent("Design review", now.plusSeconds(7200), now.plusSeconds(9000), false, null, 0, 1, eventId = 5)
    private val calendar = object : CalendarRepository {
        override fun load(now: Instant, days: Int, enabled: Set<Long>?) = CalendarAccess.Granted(listOf(event))
        override fun calendars(): List<CalendarInfo> = emptyList()
    }
    private val alarms = EventAlarms(RoomAlarmStore(db), {}, { now }, "Event")
    private val seeder = ScreenshotSeeder(store, calendar, alarms) { now }

    @After
    fun close() = db.close()

    /** The debug APK is published and installed on phones: without this, any app could overwrite a setup. */
    @Test
    fun receiver_requires_a_permission_only_the_shell_holds() {
        val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File("src/debug/AndroidManifest.xml")).documentElement
        val receivers = manifest.getElementsByTagName("receiver")
        val receiver = (0 until receivers.length).map { receivers.item(it) as Element }.single()
        val ns = "http://schemas.android.com/apk/res/android"
        assertEquals("me.jhot.swiftcurrent.debug.ScreenshotSeedReceiver", receiver.getAttributeNS(ns, "name"))
        assertEquals("android.permission.DUMP", receiver.getAttributeNS(ns, "permission"))
    }

    @Test
    fun refuses_on_anything_but_an_emulator() {
        ShadowBuild.setHardware("tensor")
        // Returns before it reaches the app's dependencies or goAsync, which a direct call has no result for.
        ScreenshotSeedReceiver().onReceive(context, Intent(ScreenshotSeedReceiver.SEED_LAYOUT))
        assertFalse(ScreenshotSeedReceiver.allowed("tensor"))
        assertTrue(ScreenshotSeedReceiver.allowed("ranchu"))
    }

    @Test
    fun the_committed_layout_restores_the_favorites_in_order() = runTest {
        assertTrue(seeder.layout(File("../scripts/screenshots/layout.json").readText()))
        val data = store.data
        val names = data.favorites.map { it.id }
        assertEquals(listOf("media", "maps", "messages", "browser", "homeassistant", "memos", "camera"), names)
        assertEquals(6, data.folders.single().popup?.rows?.size)
        assertTrue(data.settings.weatherEnabled)
    }

    @Test
    fun a_damaged_layout_changes_nothing() = runTest {
        assertFalse(seeder.layout("{"))
        assertTrue(store.data.favorites.isEmpty())
    }

    @Test
    fun seeds_an_alarm_for_the_named_event() = runTest {
        assertTrue(seeder.alarm("Design review"))
        assertEquals(1, alarms.all.first().size)
    }

    @Test
    fun an_unknown_event_gets_no_alarm() = runTest {
        assertFalse(seeder.alarm("Nothing"))
        assertTrue(alarms.all.first().isEmpty())
    }
}
