package me.jhot.swiftcurrent.shell

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Settings
import me.jhot.swiftcurrent.search.IndexStatus
import me.jhot.swiftcurrent.search.SearchIndex
import me.jhot.swiftcurrent.search.sources.ContactRow
import me.jhot.swiftcurrent.shortcuts.ShortcutAccess
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import me.jhot.swiftcurrent.weather.Condition
import me.jhot.swiftcurrent.weather.Current
import me.jhot.swiftcurrent.weather.Day
import me.jhot.swiftcurrent.weather.Forecast
import me.jhot.swiftcurrent.weather.ForecastSeries
import me.jhot.swiftcurrent.weather.Weather
import me.jhot.swiftcurrent.weather.WeatherState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

private fun shownWeather(highC: Double) = WeatherState.Showing(
    Forecast(
        Current(Condition.CLEAR_DAY, highC, null),
        listOf(Day(LocalDate.of(2026, 12, 15), highC, 10.0, Condition.CLEAR_DAY, null, null)),
        ZoneId.of("UTC"),
        Instant.parse("2026-12-15T12:00:00Z"),
    ),
    stale = false,
)

private class GatedWeather(val result: WeatherState) : Weather {
    val started = CompletableDeferred<Unit>()
    val gate = CompletableDeferred<Unit>()

    override suspend fun refreshIfStale(): WeatherState {
        started.complete(Unit)
        gate.await()
        return result
    }

    override suspend fun series(forecast: Forecast): ForecastSeries? = null
}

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
    fun a_calendar_change_marks_the_events_stale_without_reading_them() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        val changes = MutableSharedFlow<Unit>()
        deps.fakeCalendar.changesFlow = changes
        // The shell follows providers for as long as it follows package changes, which really never ends.
        deps.catalog.changesFlow = MutableSharedFlow()
        val model = ShellData(deps, Dispatchers.Unconfined)
        val running = launch(Dispatchers.Unconfined) { model.run() }
        changes.subscriptionCount.first { it > 0 }
        model.prefetchSearchIndexes()

        changes.emit(Unit)

        assertEquals(1, deps.fakeCalendar.occurrenceReads.get())
        model.eventIndex.get()
        assertEquals(2, deps.fakeCalendar.occurrenceReads.get())
        running.cancel()
    }

    @Test
    fun calendar_access_granted_later_is_read_on_the_next_search_open() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        deps.calendarGranted = false
        val model = ShellData(deps, Dispatchers.Unconfined)
        model.prefetchSearchIndexes()
        assertEquals(0, deps.fakeCalendar.occurrenceReads.get())

        deps.calendarGranted = true
        model.prefetchSearchIndexes()

        assertEquals(1, deps.fakeCalendar.occurrenceReads.get())
    }

    @Test
    fun calendar_changes_are_followed_once_access_is_granted() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        deps.calendarGranted = false
        val changes = MutableSharedFlow<Unit>()
        // Without the permission the real flow closes at once, as an empty one does.
        deps.fakeCalendar.changesFlow = emptyFlow()
        // The shell follows providers for as long as it follows package changes, which really never ends.
        deps.catalog.changesFlow = MutableSharedFlow()
        val model = ShellData(deps, Dispatchers.Unconfined)
        val running = launch(Dispatchers.Unconfined) { model.run() }
        model.ready.first { it }

        deps.calendarGranted = true
        deps.fakeCalendar.changesFlow = changes
        model.prefetchSearchIndexes()

        changes.subscriptionCount.first { it > 0 }
        changes.emit(Unit)
        model.eventIndex.get()
        assertEquals(2, deps.fakeCalendar.occurrenceReads.get())
        running.cancel()
    }

    @Test
    fun events_read_on_an_earlier_day_are_read_again_when_search_opens() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        val model = ShellData(deps, Dispatchers.Unconfined)
        model.prefetchSearchIndexes()
        model.prefetchSearchIndexes()
        assertEquals(1, deps.fakeCalendar.occurrenceReads.get())

        deps.nowMillis += 24 * 60 * 60 * 1000L
        model.prefetchSearchIndexes()

        assertEquals(2, deps.fakeCalendar.occurrenceReads.get())
    }

    @Test
    fun a_contact_change_marks_the_names_stale_without_reading_them() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        val changes = MutableSharedFlow<Unit>()
        deps.contactChanges = changes
        deps.catalog.changesFlow = MutableSharedFlow()
        val model = ShellData(deps, Dispatchers.Unconfined)
        val running = launch(Dispatchers.Unconfined) { model.run() }
        changes.subscriptionCount.first { it > 0 }
        model.prefetchSearchIndexes()

        changes.emit(Unit)

        assertEquals(1, deps.contactNameReads.get())
        model.contactIndex.get()
        assertEquals(2, deps.contactNameReads.get())
        running.cancel()
    }

    @Test
    fun contact_access_granted_later_is_read_on_the_next_search_open() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        deps.contactsGranted = false
        val model = ShellData(deps, Dispatchers.Unconfined)
        model.prefetchSearchIndexes()
        assertEquals(0, deps.contactNameReads.get())

        deps.contactsGranted = true
        model.prefetchSearchIndexes()

        assertEquals(1, deps.contactNameReads.get())
    }

    @Test
    fun startup_decodes_the_store_once_and_hydrates_counts_from_the_database() = runBlocking {
        val deps = FakeDependencies(LauncherData(launchCounts = mapOf("pkg/.Main" to 4)), emptyList())

        ShellData(deps, Dispatchers.Unconfined).run()

        assertEquals(1, deps.fakeStore.loads)
        assertEquals(mapOf("pkg/.Main" to 4), deps.usage.counts())
    }

    private suspend fun ShellData.statusOf(index: SearchIndex, expected: (IndexStatus) -> Boolean) =
        searchStatus.map { all -> all.single { it.index == index }.status }.first(expected)

    @Test
    fun search_status_reports_a_load_in_progress_then_its_count() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        deps.contactRows = listOf(ContactRow(1, "Alex Example", "vnd.android.cursor.item/name", "Alex Example"))
        val gate = CountDownLatch(1)
        deps.contactNamesGate = gate
        val model = ShellData(deps, Dispatchers.IO)

        val prefetch = launch(Dispatchers.Default) { model.prefetchSearchIndexes() }
        while (deps.contactNameReads.get() == 0) delay(5)
        assertEquals(IndexStatus.Loading, model.statusOf(SearchIndex.Contacts) { true })
        gate.countDown()
        prefetch.join()

        val ready = model.statusOf(SearchIndex.Contacts) { it is IndexStatus.Ready } as IndexStatus.Ready
        assertEquals(1, ready.count)
    }

    @Test
    fun search_status_reports_a_missing_permission() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        deps.contactsGranted = false
        val model = ShellData(deps, Dispatchers.Unconfined)

        model.prefetchSearchIndexes()

        model.statusOf(SearchIndex.Contacts) { it == IndexStatus.NoAccess }
        assertEquals(listOf(SearchIndex.Apps, SearchIndex.Shortcuts, SearchIndex.Contacts, SearchIndex.Events), model.searchStatus.first().map { it.index })
    }

    @Test
    fun loading_missing_indexes_leaves_an_out_of_date_one_alone() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        val model = ShellData(deps, Dispatchers.Unconfined)
        model.contactIndex.get()
        model.contactIndex.invalidate()

        model.loadMissingIndexes()

        assertEquals(1, deps.contactNameReads.get())
        assertEquals(1, deps.fakeCalendar.occurrenceReads.get())
    }

    @Test
    fun rebuilding_reads_every_index_again() = runBlocking {
        val deps = FakeDependencies(LauncherData(), emptyList())
        val model = ShellData(deps, Dispatchers.Unconfined)
        model.prefetchSearchIndexes()

        model.rebuildSearchIndexes()

        assertEquals(2, deps.contactNameReads.get())
        assertEquals(2, deps.fakeCalendar.occurrenceReads.get())
        assertEquals(2, deps.shortcuts.entriesCalls.get())
    }

    @Test
    fun a_refresh_overtaken_by_a_newer_one_does_not_wipe_the_newer_result() = runBlocking {
        val first = GatedWeather(shownWeather(20.0))
        val second = GatedWeather(shownWeather(25.0))
        val sequence = ArrayDeque(listOf<Weather>(first, second))
        val base = FakeDependencies(LauncherData(settings = Settings(weatherEnabled = true)), emptyList())
        base.grantedPermissions += Manifest.permission.ACCESS_COARSE_LOCATION
        val deps = object : LauncherDependencies by base {
            override val weather = object : Weather {
                override suspend fun refreshIfStale() = sequence.removeFirst().refreshIfStale()

                override suspend fun series(forecast: Forecast): ForecastSeries? = null
            }
        }
        val model = ShellData(deps, Dispatchers.Unconfined)
        model.run()
        val older = launch { model.refreshWeather() }
        first.started.await()
        val newer = launch { model.refreshWeather() }
        second.started.await()
        second.gate.complete(Unit)
        newer.join()
        assertEquals(second.result, model.weather.value)
        first.gate.complete(Unit)
        older.join()
        assertEquals("the newer forecast stays", second.result, model.weather.value)
    }
}
