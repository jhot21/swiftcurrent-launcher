package me.jhot.swiftcurrent.shell

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.shortcuts.ShortcutAccess
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

/** What the shell publishes after a write: the write's own result, never a second read. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ShellDataTest {
    private suspend fun loaded(): Pair<FakeDependencies, ShellData> {
        val deps = FakeDependencies(LauncherData(), emptyList())
        val model = ShellData(deps, Dispatchers.Unconfined)
        model.run()
        return deps to model
    }

    @Test
    fun update_publishes_the_change() = runBlocking {
        val (_, model) = loaded()

        model.update { it.copy(hiddenApps = it.hiddenApps + "pkg/.Main") }

        assertEquals(setOf("pkg/.Main"), model.data.value.hiddenApps)
    }

    @Test
    fun update_reads_the_store_only_for_the_write_itself() = runBlocking {
        val (deps, model) = loaded()
        val loadsBefore = deps.fakeStore.loads

        model.update { it.copy(hiddenApps = it.hiddenApps + "pkg/.Main") }

        assertEquals(loadsBefore, deps.fakeStore.loads)
    }

    @Test
    fun installed_apps_changing_drops_what_was_learned_about_them() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        deps.catalog.changesFlow = flowOf(Unit)

        ShellData(deps, Dispatchers.Unconfined).run()

        // Once on starting, for changes made while nothing followed them, and once for the change itself.
        assertEquals(2, deps.packagesChangedCalls.get())
    }

    @Test
    fun a_shortcut_change_marks_the_index_stale_without_reading_it() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        val changes = MutableSharedFlow<Unit>()
        deps.shortcuts.changesFlow = changes
        val model = ShellData(deps, Dispatchers.Unconfined)
        val running = launch(Dispatchers.Unconfined) { model.run() }
        changes.subscriptionCount.first { it > 0 }
        model.shortcuts()

        changes.emit(Unit)

        assertEquals(1, deps.shortcuts.entriesCalls.get())
        model.shortcuts()
        assertEquals(2, deps.shortcuts.entriesCalls.get())
        running.cancel()
    }

    @Test
    fun the_shortcut_index_is_read_off_the_calling_thread_and_only_once() = runBlocking {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "index-thread") }
        try {
            val deps = FakeDependencies(LauncherData(), emptyList())
            val model = ShellData(deps, executor.asCoroutineDispatcher())

            model.shortcuts()
            model.shortcuts()

            assertEquals(1, deps.shortcuts.entriesCalls.get())
            assertTrue(deps.shortcuts.entriesThread!!.name.startsWith("index-thread"))
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun shortcuts_are_read_again_while_this_is_not_the_home_app() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        val model = ShellData(deps, Dispatchers.Unconfined)
        deps.shortcuts.shortcutAccess = ShortcutAccess.NotDefaultHome
        assertEquals(emptyList<ShortcutEntry>(), model.shortcuts().entries)

        // Becoming the home app reports no change, so only asking again finds out.
        deps.shortcuts.shortcutAccess = ShortcutAccess.Granted

        assertEquals(3, model.shortcuts().entries.size)
    }

    @Test
    fun startup_decodes_the_store_once_and_hydrates_counts_from_the_database() = runBlocking {
        val deps = FakeDependencies(LauncherData(launchCounts = mapOf("pkg/.Main" to 4)), emptyList())

        ShellData(deps, Dispatchers.Unconfined).run()

        assertEquals(1, deps.fakeStore.loads)
        assertEquals(mapOf("pkg/.Main" to 4), deps.usage.counts())
    }
}
