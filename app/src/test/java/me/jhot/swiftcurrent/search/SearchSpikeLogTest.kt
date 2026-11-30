package me.jhot.swiftcurrent.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SearchSpikeLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var now = 0L
    private val lines = mutableListOf<String>()
    private var cold = emptySet<String>()
    private val recorder = SearchSpikeRecorder({ now }, { cold }, lines::add)

    private fun at(ms: Long) = apply { now = ms }

    @Test
    fun a_late_answer_is_timed_from_the_first_list_and_marked_cold() {
        cold = setOf("Contacts")
        recorder.queryStarted(3)
        at(100).recorder.shown(listOf("a"))
        at(480).recorder.lateAnswer("Contacts", wouldTakeTop = true, changedTop = false)
        assertEquals(listOf("late,3,380,Contacts,1,1,0"), lines)
    }

    @Test
    fun a_pick_records_its_time_row_and_whether_a_late_answer_had_moved_the_top() {
        recorder.queryStarted(2)
        at(100).recorder.shown(listOf("a", "b"))
        at(150).recorder.lateAnswer("Events", wouldTakeTop = true, changedTop = true)
        recorder.shown(listOf("c", "a", "b"))
        at(900).recorder.picked("a", Kind.App)
        assertEquals("pick,2,800,1,App,1", lines.last())
        // The query is over: the next keystroke is not a second ending for it.
        at(950).recorder.queryStarted(3)
        assertEquals(2, lines.size)
    }

    @Test
    fun the_next_keystroke_ends_a_query() {
        recorder.queryStarted(1)
        at(40).recorder.shown(listOf("a"))
        at(250).recorder.queryStarted(2)
        assertEquals(listOf("key,1,210"), lines)
    }

    @Test
    fun the_file_keeps_its_newest_lines_when_it_passes_the_cap() {
        val file = folder.newFile("search-timing.log")
        val log = CappedLog(file, maxBytes = 100)
        repeat(50) { log.append("line,$it") }
        val kept = file.readLines()
        assertEquals("line,49", kept.last())
        assertTrue(file.length() <= 100)
        assertTrue(kept.all { it.startsWith("line,") })
    }
}
