package me.jhot.swiftcurrent.search.sources

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.search.Kind
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.search.LazyIndex
import me.jhot.swiftcurrent.search.Ranking
import me.jhot.swiftcurrent.shortcuts.ShortcutAccess
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import me.jhot.swiftcurrent.shortcuts.ShortcutFilter
import me.jhot.swiftcurrent.shortcuts.ShortcutProvider
import me.jhot.swiftcurrent.shortcuts.ShortcutSnapshot
import me.jhot.swiftcurrent.shortcuts.readShortcuts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val TASKER = "net.dinglisch.android.taskerm"

private fun tasker(id: String, label: String) =
    ShortcutEntry(key = "$TASKER/$id", appLabel = "Tasker", packageName = TASKER, id = id, label = label)

private class FakeProvider(
    var access: ShortcutAccess = ShortcutAccess.Granted,
    var entries: List<ShortcutEntry> = listOf(
        tasker("Tasker0", "ExitNightMode"),
        tasker("Tasker1", "CreateAlarm"),
        tasker("Tasker2", "Bedtime"),
    ),
    var outcome: LaunchOutcome = LaunchOutcome.Launched,
) : ShortcutProvider {
    val launched = mutableListOf<String>()
    var entryReads = 0
    override fun access() = access
    override fun entries(): List<ShortcutEntry> {
        entryReads++
        return entries
    }
    override fun launch(key: String): LaunchOutcome {
        launched += key
        return outcome
    }
    val unpinned = mutableListOf<String>()
    override fun unpin(key: String): LaunchOutcome { unpinned += key; return outcome }
    override val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
}

private fun indexOf(provider: ShortcutProvider) = LazyIndex({ readShortcuts(provider) }, { 0L })

private fun source(provider: ShortcutProvider, filter: ShortcutFilter = ShortcutFilter.All, index: LazyIndex<ShortcutSnapshot> = indexOf(provider), blocked: () -> Set<String> = { emptySet() }) =
    ShortcutSource(index::get, provider::launch, filter, blocked)

class ShortcutSourceTest {
    private fun ranked(provider: ShortcutProvider, query: String) =
        Ranking.order(query, runBlocking { source(provider).search(query) })

    @Test
    fun bed_finds_Tasker_Bedtime_labeled_App_colon_name() {
        val results = ranked(FakeProvider(), "bed")
        assertEquals(listOf("Tasker: Bedtime"), results.map { it.label })
        assertEquals(Kind.Shortcut, results.single().kind)
        assertEquals("Shortcuts", results.single().sourceName)
        // The app name alone also reaches the shortcuts, including with the task name after it.
        assertEquals(3, ranked(FakeProvider(), "tasker").size)
        assertEquals(listOf("Tasker: Bedtime"), ranked(FakeProvider(), "tasker bed").map { it.label })
    }

    @Test
    fun a_row_is_kept_between_keystrokes_with_its_folded_label() {
        val source = source(FakeProvider())
        val first = runBlocking { source.search("bed") }.single()
        val second = runBlocking { source.search("bedt") }.single()
        assertTrue("same row, folded once", first === second)
    }

    @Test
    fun selecting_it_calls_launch_with_its_key() {
        val provider = FakeProvider()
        val result = ranked(provider, "bed").single()
        assertEquals(LaunchOutcome.Launched, result.primary.perform())
        assertEquals(listOf("$TASKER/Tasker2"), provider.launched)
    }

    @Test
    fun launch_failure_surfaces_Failed_message() {
        val provider = FakeProvider(outcome = LaunchOutcome.Failed("Shortcut is gone"))
        assertEquals(LaunchOutcome.Failed("Shortcut is gone"), ranked(provider, "bed").single().primary.perform())
    }

    @Test
    fun blank_labels_never_become_results() {
        val provider = FakeProvider(entries = listOf(tasker("a", "  "), tasker("b", ""), tasker("Tasker2", "Bedtime")))
        assertEquals(listOf("Tasker: Bedtime"), runBlocking { source(provider).search("t") }.map { it.label })
    }

    @Test
    fun not_default_home_returns_no_shortcuts() {
        val provider = FakeProvider(access = ShortcutAccess.NotDefaultHome)
        assertTrue(runBlocking { source(provider).search("bed") }.isEmpty())
    }

    @Test
    fun the_index_is_read_once_and_searching_reads_the_cache() {
        val provider = FakeProvider()
        val source = source(provider)
        runBlocking { source.search("b"); source.search("be"); source.search("bed") }
        assertEquals(1, provider.entryReads)
    }

    @Test
    fun a_new_snapshot_is_searched_and_an_unchanged_one_keeps_its_rows() = runBlocking {
        val provider = FakeProvider(entries = emptyList())
        val index = indexOf(provider)
        val source = source(provider, index = index)
        assertTrue(source.search("bed").isEmpty())
        provider.entries = listOf(tasker("Tasker2", "Bedtime"))
        // Until somebody says something changed, the snapshot is what search sees.
        assertTrue(source.search("bed").isEmpty())
        index.invalidate()
        val row = source.search("bed").single()
        assertTrue(row === source.search("bed").single())
        provider.entries = emptyList()
        index.invalidate()
        assertTrue(source.search("bed").isEmpty())
    }

    @Test
    fun a_blocked_shortcuts_app_is_absent_even_after_the_memo_is_warm() {
        var blocked = emptySet<String>()
        val source = source(FakeProvider(), blocked = { blocked })
        assertEquals(listOf("Tasker: Bedtime"), runBlocking { source.search("bed") }.map { it.label })
        blocked = setOf(TASKER)
        assertTrue(runBlocking { source.search("bed") }.isEmpty())
        assertTrue(runBlocking { source.resolve(setOf("shortcut:$TASKER/Tasker2")) }.isEmpty())
    }

    @Test
    fun resolve_returns_only_known_ids() {
        val provider = FakeProvider()
        val source = source(provider, filter = ShortcutFilter { it != "$TASKER/Tasker1" })
        val rows = runBlocking {
            source.resolve(setOf("shortcut:$TASKER/Tasker2", "shortcut:$TASKER/Removed", "shortcut:$TASKER/Tasker1", "app:$TASKER/.Main"))
        }
        // A removed shortcut, one switched off and another source's id are absent.
        assertEquals(listOf("shortcut:$TASKER/Tasker2"), rows.map { it.id })
        assertEquals("Tasker: Bedtime", rows.single().label)
        assertEquals(Kind.Shortcut, rows.single().kind)
        assertEquals(LaunchOutcome.Launched, rows.single().primary.perform())
        assertEquals(listOf("$TASKER/Tasker2"), provider.launched)
    }

    @Test
    fun resolve_reads_a_cold_index_instead_of_returning_nothing() {
        // The first open after a process start resolves recents before any refresh finished.
        val provider = FakeProvider()
        val source = source(provider)
        assertEquals(listOf("Tasker: Bedtime"), runBlocking { source.resolve(setOf("shortcut:$TASKER/Tasker2")) }.map { it.label })
        runBlocking { source.resolve(setOf("shortcut:$TASKER/Tasker0")); source.search("bed") }
        assertEquals(1, provider.entryReads)
    }
}
