package me.jhot.swiftcurrent.agenda

import me.jhot.swiftcurrent.core.HiddenEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.ZoneId

class AgendaHidingTest {
    private val utc = ZoneId.of("UTC")

    @Suppress("LongParameterList")
    private fun row(
        eventId: Long,
        beginMs: Long = 1_000_000,
        allDay: Boolean = false,
        zone: ZoneId = utc,
        originalId: Long? = null,
        originalInstanceMs: Long? = null,
        rrule: String? = null,
        uid: String? = null,
        syncId: String? = null,
        originalSyncId: String? = null,
    ) = AgendaMapper.fromRow(
        eventId = eventId, title = "t", beginMs = beginMs, endMs = beginMs + 3_600_000, allDay = allDay, location = null,
        color = 0, calendarId = 1, zone = zone, originalId = originalId, originalInstanceMs = originalInstanceMs,
        rrule = rrule, uid = uid, syncId = syncId, originalSyncId = originalSyncId,
    )

    @Test
    fun uidWinsOverSyncIds() {
        assertEquals("u:uid-a", row(7, uid = "uid-a", syncId = "s", originalSyncId = "orig").hideId)
    }

    @Test
    fun originalSyncIdWinsOverSyncId() {
        assertEquals("s:orig", row(7, syncId = "s", originalSyncId = "orig").hideId)
        assertEquals("s:s", row(7, syncId = "s").hideId)
    }

    @Test
    fun noIdsFallBackToRowId() {
        assertEquals("r:7", row(7).hideId)
    }

    @Test
    fun blankStringsCountAsMissing() {
        assertEquals("s:orig", row(7, uid = " ", syncId = "", originalSyncId = "orig").hideId)
        assertEquals("r:7", row(7, uid = "", syncId = " ", originalSyncId = "").hideId)
    }

    @Test
    fun hidingTheSeriesDropsEveryRowSharingTheId() {
        val base = row(1, beginMs = 1_000, rrule = "FREQ=DAILY", uid = "uid-a")
        val edited = row(2, beginMs = 5_000, originalId = 1, originalInstanceMs = 2_000, uid = "uid-a")
        val other = row(3, rrule = "FREQ=DAILY", uid = "uid-b")
        val kept = AgendaHiding.apply(listOf(base, edited, other), setOf(AgendaHiding.series(base)))
        assertEquals(listOf(other), kept)
    }

    @Test
    fun hidingAnOccurrenceKeepsTheOthers() {
        val a = row(1, beginMs = 1_000, rrule = "FREQ=DAILY", uid = "uid-a")
        val b = row(1, beginMs = 2_000, rrule = "FREQ=DAILY", uid = "uid-a")
        val hidden = setOf(AgendaHiding.occurrence(a)!!)
        assertEquals(listOf(b), AgendaHiding.apply(listOf(a, b), hidden))
    }

    @Test
    fun twoRowsWithoutIdsHideIndependently() {
        val a = row(7)
        val b = row(8)
        assertEquals(listOf(b), AgendaHiding.apply(listOf(a, b), setOf(AgendaHiding.series(a))))
    }

    @Test
    fun aMovedOccurrenceIsStillDropped() {
        val original = row(1, beginMs = 1_000, rrule = "FREQ=DAILY", uid = "uid-a")
        val hidden = setOf(AgendaHiding.occurrence(original)!!)
        val moved = row(2, beginMs = 9_000, originalId = 1, originalInstanceMs = 1_000, uid = "uid-a")
        assertEquals(emptyList<AgendaEvent>(), AgendaHiding.apply(listOf(moved), hidden))
    }

    @Test
    fun aOneOffHasNoOccurrence() {
        val one = row(5, uid = "uid-a")
        assertNull(AgendaHiding.occurrence(one))
        assertEquals(HiddenEvent("u:uid-a", null), AgendaHiding.series(one))
    }

    @Test
    fun emptyHiddenReturnsTheSameList() {
        val events = listOf(row(1))
        assertSame(events, AgendaHiding.apply(events, emptySet()))
    }

    @Test
    fun churnedRowIdStillMatchesByUid() {
        val old = row(1, rrule = "FREQ=DAILY", uid = "uid-a")
        val replacement = row(99, rrule = "FREQ=DAILY", uid = "uid-a")
        assertEquals(emptyList<AgendaEvent>(), AgendaHiding.apply(listOf(replacement), setOf(AgendaHiding.series(old))))
    }

    @Test
    fun churnedRowIdStillMatchesBySyncId() {
        val old = row(1, rrule = "FREQ=DAILY", syncId = "X")
        val replacement = row(99, rrule = "FREQ=DAILY", syncId = "X")
        assertEquals(emptyList<AgendaEvent>(), AgendaHiding.apply(listOf(replacement), setOf(AgendaHiding.series(old))))
    }

    @Test
    fun icsSeriesAndEditedInstanceShareOneId() {
        val base = row(1, rrule = "FREQ=DAILY", uid = "uid-a")
        val edited = row(2, originalId = 1, originalInstanceMs = 2_000, uid = "uid-a", originalSyncId = "uid-a")
        assertEquals(base.hideId, edited.hideId)
        assertEquals(emptyList<AgendaEvent>(), AgendaHiding.apply(listOf(base, edited), setOf(AgendaHiding.series(base))))
    }

    @Test
    fun googleSeriesAndEditedInstanceShareOneId() {
        val base = row(1, rrule = "FREQ=DAILY", syncId = "X")
        val edited = row(2, originalId = 1, originalInstanceMs = 2_000, syncId = "X_20260101", originalSyncId = "X")
        assertEquals("s:X", base.hideId)
        assertEquals(base.hideId, edited.hideId)
        assertEquals(emptyList<AgendaEvent>(), AgendaHiding.apply(listOf(base, edited), setOf(AgendaHiding.series(base))))
    }

    @Test
    fun allDayOccurrenceUsesRawProviderBegin() {
        val raw = 1_800_000_000_000L - 1_800_000_000_000L % 86_400_000L // a UTC midnight
        val e = row(1, beginMs = raw, allDay = true, zone = ZoneId.of("America/Los_Angeles"), rrule = "FREQ=WEEKLY", uid = "uid-a")
        assertEquals(raw, AgendaHiding.occurrence(e)!!.instanceMs)
    }
}
