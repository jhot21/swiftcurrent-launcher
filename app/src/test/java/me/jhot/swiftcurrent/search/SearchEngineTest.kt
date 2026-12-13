package me.jhot.swiftcurrent.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.jhot.swiftcurrent.search.sources.webSearchRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeSource(
    override val name: String,
    private val delayMs: Long = 0,
    private val labels: List<String> = emptyList(),
    private val fail: Boolean = false,
    private val onCall: () -> Unit = {},
) : SearchSource {
    override suspend fun search(query: String): List<SearchResult> {
        onCall()
        delay(delayMs)
        if (fail) error("boom")
        return labels.map { result(it, source = name) }
    }
}

/** Resolves the ids it [owns], in its own order (not the order asked), the way a real source answers. */
private class Resolver(
    override val name: String,
    private val owns: List<String>,
    private val delayMs: Long = 0,
    private val fail: Boolean = false,
    private val hang: Boolean = false,
) : SearchSource {
    var resolves = 0
    var searches = 0
    override suspend fun search(query: String): List<SearchResult> {
        searches++
        return emptyList()
    }

    override suspend fun resolve(ids: Set<String>): List<SearchResult> {
        resolves++
        if (hang) awaitCancellation()
        delay(delayMs)
        if (fail) error("boom")
        return owns.filter { it in ids }.map { recent(it, name) }
    }
}

private fun recent(id: String, source: String = "test") =
    SearchResult(id, "Label $id", source, Kind.App, null, Action(id, null) { LaunchOutcome.Launched })

/** A contact with one own action and a shortcut named after it, plus a recents row for that action. */
private class ContactWithShortcut : SearchSource {
    override val name = "Contacts"
    private val act = Action("Messages", null) { LaunchOutcome.Launched }
    override suspend fun search(query: String) = listOf(
        SearchResult(
            "contact:1", "Alex Example", name, Kind.Contact, null, Action("Alex Example", null) { LaunchOutcome.Launched },
            secondary = listOf(Action("Call", null, recentId = "contact:1|call|+15550100") { LaunchOutcome.Launched }),
        ),
        SearchResult(
            "shortcut:k", "Messages: Alex Example", "Shortcuts", Kind.Shortcut, null, act,
            appLabel = "Messages", entryLabel = "Alex Example",
        ),
    )

    override suspend fun resolve(ids: Set<String>) = ids.filter { it == "contact:1|call|+15550100" }.map {
        SearchResult(it, "Call: Alex Example", name, Kind.Contact, null, Action("Call", null, recentId = it) { LaunchOutcome.Launched }, ownerId = "contact:1")
    }
}

/** Answers [rows] for any query and resolves its own ids, counting both. */
private class Rows(override val name: String, private val rows: List<SearchResult>, private val delayMs: Long = 0) : SearchSource {
    var searches = 0
    var resolves = 0
    override suspend fun search(query: String): List<SearchResult> {
        searches++
        delay(delayMs)
        return rows
    }

    override suspend fun resolve(ids: Set<String>): List<SearchResult> {
        resolves++
        return rows.filter { it.id in ids }
    }
}

private fun row(id: String, label: String, source: String, kind: Kind) =
    SearchResult(id, label, source, kind, null, Action(label, null) { LaunchOutcome.Launched })

private fun alex(delayMs: Long = 0) = Rows("Contacts", listOf(row("contact:1", "Alex Example", "Contacts", Kind.Contact)), delayMs)

/** One shortcut named after the contact, so it can fold, and one that is not. */
private fun shortcutsForAlex() = Rows(
    "Shortcuts",
    listOf(
        row("shortcut:k", "Messages: Alex Example", "Shortcuts", Kind.Shortcut).copy(appLabel = "Messages", entryLabel = "Alex Example"),
        row("shortcut:other", "Alex timer", "Shortcuts", Kind.Shortcut),
    ),
)

@OptIn(ExperimentalCoroutinesApi::class)
class SearchEngineTest {
    @Test
    fun a_hidden_folded_shortcut_leaves_the_contact_and_does_not_come_back_as_its_own_row() = runTest {
        val shown = SearchEngine(listOf(ContactWithShortcut())).results("alex").toList().last()
        assertEquals(listOf("Call", "Messages"), shown.single().secondary.map { it.label })
        val hidden = setOf(ContactHiding.key("contact:1", "shortcut:k"))
        val out = SearchEngine(listOf(ContactWithShortcut()), hidden = { hidden }).results("alex").toList().last()
        assertEquals(listOf("Call"), out.single().secondary.map { it.label })
    }

    @Test
    fun a_hidden_contact_method_is_left_out_of_recents() = runTest {
        val id = "contact:1|call|+15550100"
        val shown = SearchEngine(listOf(ContactWithShortcut()), recents = { listOf(id) }).results("").toList().last()
        assertEquals(listOf(id), shown.map { it.id })
        val hidden = setOf(ContactHiding.key("contact:1", id))
        val out = SearchEngine(listOf(ContactWithShortcut()), recents = { listOf(id) }, hidden = { hidden }).results("").toList().last()
        assertEquals(emptyList<String>(), out.map { it.id })
    }

    @Test
    fun sources_run_on_the_compute_dispatcher_when_given_one() = runBlocking {
        val caller = Thread.currentThread()
        lateinit var worker: Thread
        var ran: Thread? = null
        val source = object : SearchSource {
            override val name = "t"
            override suspend fun search(query: String): List<SearchResult> {
                ran = Thread.currentThread()
                return listOf(result("Maps", source = name))
            }
        }
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "compute-test").also { worker = it } }
        try {
            SearchEngine(listOf(source), compute = pool.asCoroutineDispatcher()).results("map").toList()
            // By identity: coroutine debug mode renames the thread while it works and restores the name later.
            assertSame(worker, ran)
            assertNotEquals(caller, ran)
        } finally {
            pool.shutdown()
        }
    }

    @Test
    fun blank_or_whitespace_query_returns_nothing() = runTest {
        var calls = 0
        val engine = SearchEngine(listOf(FakeSource("a", labels = listOf("Maps"), onCall = { calls++ })))
        assertEquals(listOf(emptyList<SearchResult>()), engine.results("  ").toList())
        assertEquals(0, calls)
    }

    @Test
    fun slow_source_times_out_and_others_still_arrive() = runTest {
        val engine = SearchEngine(
            listOf(FakeSource("slow", delayMs = 10_000, labels = listOf("Maps slow")), FakeSource("fast", labels = listOf("Maps"))),
            timeoutMs = 1000,
        )
        val emissions = engine.results("map").toList()
        assertEquals(listOf("Maps"), emissions.last().map { it.label })
        assertEquals(1000L, testScheduler.currentTime)
    }

    @Test
    fun sources_that_answer_within_the_settle_time_produce_one_list() = runTest {
        val engine = SearchEngine(
            listOf(FakeSource("a", delayMs = 10, labels = listOf("Maps")), FakeSource("b", delayMs = 40, labels = listOf("Maps two"))),
            settleMs = 100,
        )
        val emissions = engine.results("map").toList()
        assertEquals(listOf(listOf("Maps", "Maps two")), emissions.map { l -> l.map { it.label } })
    }

    @Test
    fun a_query_nothing_matches_still_clears_the_list() = runTest {
        val engine = SearchEngine(listOf(FakeSource("a", labels = emptyList()), FakeSource("b", delayMs = 30, labels = emptyList())), settleMs = 100)
        assertEquals(listOf(emptyList<SearchResult>()), engine.results("zzz").toList())
    }

    @Test
    fun throwing_source_is_dropped() = runTest {
        val engine = SearchEngine(listOf(FakeSource("bad", fail = true), FakeSource("ok", labels = listOf("Maps"))))
        assertEquals(listOf("Maps"), engine.results("map").toList().last().map { it.label })
    }

    @Test
    fun partial_results_emit_before_slow_source_finishes() = runTest {
        val engine = SearchEngine(
            listOf(FakeSource("slow", delayMs = 800, labels = listOf("Maps slow")), FakeSource("fast", labels = listOf("Maps"))),
            timeoutMs = 1000,
            settleMs = 100,
        )
        val seen = mutableListOf<List<String>>()
        val job = launch { engine.results("map").collect { seen += it.map { r -> r.label } } }
        runCurrent()
        // Held for the settle time, so a slow source does not make the list change shape a moment after it shows.
        assertEquals(emptyList<List<String>>(), seen)
        advanceTimeBy(100)
        runCurrent()
        assertEquals(listOf(listOf("Maps")), seen)
        advanceTimeBy(900)
        runCurrent()
        assertEquals(listOf("Maps", "Maps slow"), seen.last())
        job.join()
    }

    @Test
    fun options_are_read_once_per_query() = runTest {
        var reads = 0
        val engine = SearchEngine(
            listOf(
                FakeSource("fast", labels = listOf("Maps")),
                FakeSource("later", delayMs = 50, labels = listOf("Mail")),
                FakeSource("slow", delayMs = 400, labels = listOf("Mark")),
            ),
            settleMs = 100,
            options = { reads++; RankingOptions() },
        )
        val emissions = engine.results("ma").toList()
        // Two lists, both ranked with the one value: the first row never moves because a setting was re-read.
        assertEquals(2, emissions.size)
        assertEquals(1, reads)
    }

    @Test
    fun options_reach_ranking() = runTest {
        val shortcut = result("Mail: inbox", Kind.Shortcut)
        val contact = result("Mary", Kind.Contact)
        val source = object : SearchSource {
            override val name = "fake"
            override suspend fun search(query: String) = listOf(shortcut, contact)
        }
        val byDefault = SearchEngine(listOf(source), options = { RankingOptions(contactsFirst = false) })
        assertEquals(listOf("Mail: inbox", "Mary"), byDefault.results("ma").toList().last().map { it.label })
        val contactsFirst = SearchEngine(listOf(source), options = { RankingOptions(contactsFirst = true) })
        assertEquals(listOf("Mary", "Mail: inbox"), contactsFirst.results("ma").toList().last().map { it.label })
    }

    private fun selfCancelling(name: String, thrower: suspend () -> Nothing) = object : SearchSource {
        override val name = name
        override suspend fun search(query: String): List<SearchResult> = thrower()
    }

    private suspend fun collectWithin(engine: SearchEngine) =
        withTimeout(5_000) { engine.results("map").toList() }

    @Test
    fun source_that_throws_CancellationException_is_dropped_and_flow_completes() = runTest {
        val engine = SearchEngine(
            listOf(selfCancelling("bad") { throw CancellationException("self") }, FakeSource("ok", labels = listOf("Maps"))),
        )
        assertEquals(listOf("Maps"), collectWithin(engine).last().map { it.label })
    }

    @Test
    fun source_that_throws_TimeoutCancellationException_is_dropped() = runTest {
        val engine = SearchEngine(
            listOf(
                selfCancelling("bad") { withTimeout(1) { awaitCancellation() } },
                FakeSource("ok", labels = listOf("Maps")),
            ),
        )
        assertEquals(listOf("Maps"), collectWithin(engine).last().map { it.label })
    }

    @Test
    fun cancelling_collection_cancels_sources() = runTest {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val hanging = object : SearchSource {
            override val name = "hang"
            override suspend fun search(query: String): List<SearchResult> {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    cancelled.complete(Unit)
                }
            }
        }
        val job = launch { SearchEngine(listOf(hanging), timeoutMs = Long.MAX_VALUE / 2).results("x").toList() }
        started.await()
        job.cancel()
        runCurrent()
        // The timeout is effectively infinite, so only propagated cancellation can end the source.
        assertTrue(cancelled.isCompleted)
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    fun concurrent_sources_on_a_multithreaded_dispatcher_lose_nothing() = runBlocking {
        repeat(50) {
            val sources = (1..12).map { i -> FakeSource("s$i", delayMs = 1, labels = listOf("Map $i")) }
            val last = withContext(Dispatchers.Default) {
                SearchEngine(sources).results("map").toList().last()
            }
            assertEquals(12, last.size)
        }
    }

    @Test
    fun each_source_reports_its_name_count_and_a_null_count_when_it_times_out() = runTest {
        val timings = mutableListOf<Triple<String, Int?, String>>()
        val engine = SearchEngine(
            listOf(FakeSource("slow", delayMs = 5_000, labels = listOf("Maps slow")), FakeSource("fast", delayMs = 20, labels = listOf("Maps", "Maps two"))),
            timeoutMs = 1000,
            onSourceTiming = { name, _, count, query -> timings += Triple(name, count, query) },
        )
        engine.results("map").toList()
        assertEquals(listOf(Triple("fast", 2, "map"), Triple("slow", null, "map")), timings)
    }

    @Test
    fun recents_report_every_source_including_one_that_misses_the_budget() = runTest {
        val timings = mutableListOf<Pair<String, Int?>>()
        val engine = SearchEngine(
            listOf(Resolver("hung", emptyList(), hang = true), Resolver("fast", listOf("r1"))),
            recents = { listOf("r1") },
            onSourceTiming = { name, _, count, _ -> timings += name to count },
        )
        engine.results("").toList()
        assertEquals(listOf("fast" to 1, "hung" to null), timings)
    }

    private class Rows(
        override val name: String,
        private val delayMs: Long,
        private val rows: List<SearchResult>,
        override val gatesFirstPaint: Boolean = true,
    ) : SearchSource {
        override suspend fun search(query: String): List<SearchResult> {
            delay(delayMs)
            return rows
        }
    }

    private fun contactRow(label: String) = SearchResult(
        "contact:$label", label, "Contacts", Kind.Contact, null, Action(label, null) { LaunchOutcome.Launched },
    )

    private fun shortcutFor(app: String, person: String) = SearchResult(
        "shortcut:$app/$person", "$app: $person", "Shortcuts", Kind.Shortcut, null, Action(app, null) { LaunchOutcome.Launched },
        appLabel = app, entryLabel = person,
    )

    /** Every list shown for "map", as labels, with the engine reading the test's virtual time. */
    private suspend fun TestScope.listsFor(vararg sources: SearchSource, query: String = "map") =
        SearchEngine(sources.toList(), clock = { testScheduler.currentTime }).results(query).toList()

    @Test
    fun a_slow_source_still_joins_and_one_past_the_cap_does_not() = runTest {
        val late = listsFor(Rows("a", 0, listOf(result("Maps"))), Rows("b", 2_000, listOf(result("Maps late"))))
        assertEquals(listOf("Maps", "Maps late"), late.last().map { it.label })
        val capped = listsFor(Rows("a", 0, listOf(result("Maps"))), Rows("b", 60_000, listOf(result("Maps never"))))
        assertEquals(listOf("Maps"), capped.last().map { it.label })
    }

    @Test
    fun a_late_answer_inside_the_window_can_take_the_top_row() = runTest {
        // The first list goes out when the settle time ends, at 100 ms.
        val lists = listsFor(Rows("a", 0, listOf(result("Old maps"))), Rows("b", 200, listOf(result("Maps"))))
        assertEquals(listOf("Maps", "Old maps"), lists.last().map { it.label })
    }

    @Test
    fun a_late_answer_after_the_window_is_ranked_below_the_top_row() = runTest {
        val lists = listsFor(
            Rows("a", 0, listOf(result("Old maps"), result("Older maps"))),
            Rows("b", 500, listOf(result("Maps"))),
        )
        assertEquals(listOf("Old maps", "Maps", "Older maps"), lists.last().map { it.label })
    }

    @Test
    fun the_window_locks_whatever_took_the_top_inside_it() = runTest {
        val lists = listsFor(
            Rows("a", 0, listOf(result("Old maps"))),
            Rows("b", 200, listOf(result("Maps two"))),
            Rows("c", 500, listOf(result("Maps"))),
        )
        assertEquals(listOf("Maps two", "Maps", "Old maps"), lists.last().map { it.label })
    }

    @Test
    fun a_contact_locked_on_top_still_gets_a_late_shortcut_folded_onto_it() = runTest {
        val lists = listsFor(
            Rows("a", 0, listOf(contactRow("Alex Example"))),
            Rows("b", 500, listOf(shortcutFor("Gmail", "Alex Example"))),
            query = "alex",
        )
        assertEquals(listOf("Alex Example"), lists.last().map { it.label })
        assertEquals(listOf("Gmail"), lists.last().single().secondary.map { it.label })
    }

    @Test
    fun a_contact_arriving_after_the_lock_takes_no_shortcuts_and_not_the_top() = runTest {
        val lists = listsFor(
            Rows("a", 0, listOf(shortcutFor("Gmail", "Alex Example"))),
            Rows("b", 500, listOf(contactRow("Alex Example"))),
            query = "alex",
        )
        assertEquals(listOf("Gmail: Alex Example", "Alex Example"), lists.last().map { it.label })
        assertTrue(lists.last().all { it.secondary.isEmpty() })
    }

    @Test
    fun a_source_that_does_not_gate_the_first_paint_is_not_waited_for() = runTest {
        var first = -1L
        val engine = SearchEngine(
            listOf(Rows("a", 10, listOf(result("Maps"))), Rows("web", 5_000, listOf(result("Maps web", source = "web")), gatesFirstPaint = false)),
            settleMs = 100,
            clock = { testScheduler.currentTime },
        )
        engine.results("map").collect { if (first < 0) first = testScheduler.currentTime }
        assertEquals(10L, first)
    }

    @Test
    fun a_source_that_does_not_gate_never_takes_the_top_row() = runTest {
        val lists = listsFor(
            Rows("a", 0, listOf(result("Old maps"))),
            Rows("web", 50, listOf(result("Maps", source = "web")), gatesFirstPaint = false),
        )
        assertEquals(listOf("Old maps", "Maps"), lists.last().map { it.label })
        assertTrue(lists.all { it.first().label == "Old maps" })
    }

    @Test
    fun a_local_answer_after_the_window_still_goes_above_rows_that_do_not_gate() = runTest {
        val lists = listsFor(
            Rows("web", 0, listOf(result("Maps", source = "web")), gatesFirstPaint = false),
            Rows("a", 500, listOf(result("Old maps"))),
        )
        assertEquals(listOf("Old maps", "Maps"), lists.last().map { it.label })
    }

    @Test
    fun no_local_match_clears_the_old_list_without_waiting_for_a_source_that_does_not_gate() = runTest {
        var first = -1L
        val engine = SearchEngine(
            listOf(Rows("a", 10, emptyList()), Rows("web", 5_000, emptyList(), gatesFirstPaint = false)),
            clock = { testScheduler.currentTime },
        )
        engine.results("map").collect { if (first < 0) first = testScheduler.currentTime }
        assertEquals(10L, first)
    }

    private fun events(vararg inDateOrder: String) = inDateOrder.mapIndexed { i, title ->
        result(title, Kind.Event).copy(startMillis = i.toLong())
    }

    @Test
    fun no_more_than_five_events_are_listed_and_other_rows_are_untouched() = runTest {
        val rows = events("Map 1", "Map 2", "Map 3", "Map 4", "Map 5", "Map 6", "Map 7") +
            (1..6).map { result("Maps $it") }
        val shown = SearchEngine(listOf(Rows("a", 0, rows))).results("map").toList().last()
        assertEquals(listOf("Map 1", "Map 2", "Map 3", "Map 4", "Map 5"), shown.filter { it.kind == Kind.Event }.map { it.label })
        assertEquals(6, shown.count { it.kind == Kind.App })
    }

    @Test
    fun an_event_picked_before_is_one_of_the_five_although_it_is_sixth_by_date() = runTest {
        val rows = events("Map 1", "Map 2", "Map 3", "Map 4", "Map 5", "Map 6")
        val learned = RankingOptions(learned = LearnedScore { id, _ -> if (id.endsWith("Map 6")) 1.0 else 0.0 })
        val shown = SearchEngine(listOf(Rows("a", 0, rows)), options = { learned }).results("map").toList().last()
        assertEquals(listOf("Map 6", "Map 1", "Map 2", "Map 3", "Map 4"), shown.map { it.label })
    }

    private fun ids(list: List<SearchResult>) = list.map { it.id }

    @Test
    fun empty_query_resolves_recents_in_order_up_to_eight() = runTest {
        val recents = (1..10).map { "r$it" }
        // Each source answers in its own order; the list follows the recents order regardless.
        val odd = Resolver("odd", recents.filterIndexed { i, _ -> i % 2 == 0 }.reversed())
        val even = Resolver("even", recents.filterIndexed { i, _ -> i % 2 == 1 }, delayMs = 30)
        val engine = SearchEngine(listOf(odd, even), recents = { recents })
        val emissions = engine.results("").toList()
        assertEquals(listOf((1..8).map { "r$it" }), emissions.map(::ids))
    }

    @Test
    fun unresolved_ids_are_skipped_and_older_ones_fill_the_list() = runTest {
        val recents = (1..12).map { "r$it" }
        // An uninstalled app, a deleted contact and a removed shortcut: nobody resolves them.
        val gone = setOf("r2", "r5", "r7")
        val engine = SearchEngine(listOf(Resolver("all", recents - gone)), recents = { recents })
        assertEquals(listOf("r1", "r3", "r4", "r6", "r8", "r9", "r10", "r11"), ids(engine.results("").toList().single()))
    }

    @Test
    fun a_slow_source_costs_only_its_own_entries() = runTest {
        val engine = SearchEngine(
            listOf(
                Resolver("slow", listOf("r1"), delayMs = 1000),
                Resolver("bad", listOf("r2"), fail = true),
                Resolver("fast", listOf("r3", "r4")),
            ),
            timeoutMs = 1500,
            recents = { listOf("r1", "r2", "r3", "r4") },
        )
        // One list, never grown by the late answer.
        assertEquals(listOf(listOf("r3", "r4")), engine.results("").toList().map(::ids))
    }

    @Test
    fun a_hung_source_costs_only_the_recents_budget() = runTest {
        val engine = SearchEngine(
            listOf(Resolver("hung", listOf("r1"), hang = true), Resolver("ok", listOf("r2"))),
            timeoutMs = Long.MAX_VALUE / 2,
            recents = { listOf("r1", "r2") },
            recentsSettleMs = 300,
        )
        var shownAt = -1L
        val first = engine.results("").first().also { shownAt = testScheduler.currentTime }
        assertEquals(listOf("r2"), ids(first))
        assertEquals(300L, shownAt)
    }

    @Test
    fun a_source_answering_inside_the_budget_keeps_its_entries() = runTest {
        val engine = SearchEngine(
            listOf(Resolver("contacts", listOf("r1"), delayMs = 200), Resolver("apps", listOf("r2"))),
            recents = { listOf("r1", "r2") },
            recentsSettleMs = 300,
        )
        val emissions = engine.results("").toList()
        assertEquals(listOf(listOf("r1", "r2")), emissions.map(::ids))
        // Everyone answered, so the list did not wait out the budget.
        assertEquals(200L, testScheduler.currentTime)
    }

    @Test
    fun a_source_answering_at_four_hundred_ms_keeps_its_entries() = runTest {
        // A slow contacts provider took about 400 ms on the emulator; the default budget must still wait for it.
        val engine = SearchEngine(
            listOf(Resolver("contacts", listOf("r1"), delayMs = 400), Resolver("apps", listOf("r2"))),
            recents = { listOf("r1", "r2") },
        )
        assertEquals(listOf(listOf("r1", "r2")), engine.results("").toList().map(::ids))
        assertEquals(400L, testScheduler.currentTime)
    }

    @Test
    fun recents_resolve_once_per_open_not_per_empty_query() = runTest {
        val sources = listOf(Resolver("a", listOf("r1")), Resolver("b", listOf("r2"), delayMs = 20))
        val engine = SearchEngine(sources, recents = { listOf("r1", "r2") })
        val first = engine.results("").toList()
        engine.results("a").toList()
        val again = engine.results("").toList()
        assertEquals(sources.size, sources.sumOf { it.resolves })
        assertEquals(first, again)
        assertEquals(listOf(listOf("r1", "r2")), again.map(::ids))
    }

    @Test
    fun no_recents_asks_no_source() = runTest {
        val source = Resolver("a", listOf("r1"))
        val engine = SearchEngine(listOf(source), recents = { emptyList() })
        assertEquals(listOf(emptyList<SearchResult>()), engine.results("").toList())
        assertEquals(0, source.resolves)
        assertEquals(0, source.searches)
    }

    @Test
    fun a_typed_query_never_resolves_recents() = runTest {
        var reads = 0
        val source = Resolver("a", listOf("r1"))
        val engine = SearchEngine(listOf(source), recents = { reads++; listOf("r1") })
        engine.results("r").toList()
        assertEquals(0, source.resolves)
        assertEquals(0, reads)
    }

    @Test
    fun whitespace_only_query_emits_nothing() = runTest {
        val source = Resolver("a", listOf("r1"))
        val engine = SearchEngine(listOf(source), recents = { listOf("r1") })
        assertEquals(listOf(emptyList<SearchResult>()), engine.results("  ").toList())
        assertEquals(0, source.resolves)
    }

    @Test
    fun a_scope_asks_only_its_sources() = runTest {
        val apps = Rows("Apps", listOf(row("app:a", "Alex app", "Apps", Kind.App)))
        val contacts = alex()
        SearchEngine(listOf(apps, contacts)).results("alex", Scopes.Apps).toList()
        assertEquals(1, apps.searches)
        assertEquals(0, contacts.searches)
    }

    @Test
    fun a_scope_does_not_wait_for_sources_it_never_asks() = runTest {
        val apps = Rows("Apps", listOf(row("app:a", "Alex app", "Apps", Kind.App)), delayMs = 10)
        val engine = SearchEngine(listOf(apps, alex()), settleMs = 100)
        engine.results("alex", Scopes.Apps).first()
        assertEquals(10L, testScheduler.currentTime)
    }

    @Test
    fun the_contacts_scope_folds_shortcut_buttons_and_drops_shortcut_rows() = runTest {
        val out = SearchEngine(listOf(alex(), shortcutsForAlex())).results("alex", Scopes.Contacts).toList().last()
        assertEquals(listOf("contact:1"), out.map { it.id })
        assertEquals(listOf("Messages"), out.single().secondary.map { it.label })
    }

    @Test
    fun a_shortcut_ranked_above_the_contact_does_not_cost_the_contact_its_buttons() = runTest {
        // A learned pick sorts before kind, so a shortcut picked before ranks above the contact.
        val options = { RankingOptions(learned = { id, _ -> if (id == "shortcut:other") 5.0 else 0.0 }) }
        val out = SearchEngine(listOf(alex(), shortcutsForAlex()), options = options).results("alex", Scopes.Contacts).toList().last()
        assertEquals(listOf("contact:1"), out.map { it.id })
        assertEquals(listOf("Messages"), out.single().secondary.map { it.label })
    }

    @Test
    fun a_scope_shows_no_empty_list_while_only_dropped_rows_have_arrived() = runTest {
        val out = SearchEngine(listOf(alex(delayMs = 300), shortcutsForAlex()), settleMs = 100).results("alex", Scopes.Contacts).toList()
        assertTrue(out.toString(), out.all { it.isNotEmpty() })
        assertEquals(listOf("contact:1"), out.last().map { it.id })
    }

    @Test
    fun a_scoped_empty_query_gives_recents_of_that_kind() = runTest {
        val appRows = (1..8).map { row("app:$it", "App $it", "Apps", Kind.App) }
        val contactRows = (1..2).map { row("contact:$it", "Person $it", "Contacts", Kind.Contact) }
        val ids = appRows.map { it.id } + contactRows.map { it.id }
        val engine = SearchEngine(listOf(Rows("Apps", appRows), Rows("Contacts", contactRows)), recents = { ids })
        assertEquals(listOf("contact:1", "contact:2"), engine.results("", Scopes.Contacts).toList().last().map { it.id })
    }

    @Test
    fun recents_asked_scoped_then_unscoped_resolve_once() = runTest {
        val contacts = alex()
        val engine = SearchEngine(listOf(contacts), recents = { listOf("contact:1") })
        engine.results("", Scopes.Apps).toList()
        assertEquals(listOf("contact:1"), engine.results("").toList().last().map { it.id })
        assertEquals(1, contacts.resolves)
    }

    @Test
    fun a_hidden_way_does_not_use_up_a_recents_slot() = runTest {
        val way = row("contact:9|call|+1", "Call: Zed", "Contacts", Kind.Contact).copy(ownerId = "contact:9")
        val apps = (1..8).map { row("app:$it", "App $it", "Apps", Kind.App) }
        val engine = SearchEngine(
            listOf(Rows("Contacts", listOf(way)), Rows("Apps", apps)),
            recents = { listOf(way.id) + apps.map { it.id } },
            hidden = { setOf(ContactHiding.key("contact:9", way.id)) },
        )
        assertEquals(apps.map { it.id }, engine.results("").toList().last().map { it.id })
    }

    @Test
    fun the_events_scope_shows_more_than_five_events() = runTest {
        val events = Rows("Events", (1..9).map { row("event:$it", "Dinner $it", "Events", Kind.Event) })
        val engine = SearchEngine(listOf(events))
        assertEquals(9, engine.results("dinner", Scopes.Events).toList().last().size)
        assertEquals(5, engine.results("dinner").toList().last().size)
    }

    @Test
    fun a_pick_made_through_a_contacts_shortcut_button_stays_in_the_contacts_recents() = runTest {
        val engine = SearchEngine(
            listOf(shortcutsForAlex()),
            recents = { listOf("shortcut:k", "shortcut:other") },
            // Only the first was picked as a button inside a contact's row.
            recentOwners = { mapOf("shortcut:k" to "contact:1") },
        )
        assertEquals(listOf("shortcut:k"), engine.results("", Scopes.Contacts).toList().last().map { it.id })
        // It is still a shortcut, so it stays among those too.
        assertEquals(listOf("shortcut:k", "shortcut:other"), engine.results("", Scopes.Shortcuts).toList().last().map { it.id })
    }

    /** An engine that makes web rows, noting each text it was handed. */
    private fun webEngine(handed: MutableList<String>, vararg sources: SearchSource, recents: List<String> = emptyList()) = SearchEngine(
        sources.toList(),
        recents = { recents },
        webRow = { scope, text ->
            handed += text
            webSearchRow(scope, text, { "Search for $it." }) { LaunchOutcome.Launched }
        },
    )

    @Test
    fun a_web_scope_asks_no_source_and_lists_one_row() = runTest {
        val contacts = alex()
        val out = webEngine(mutableListOf(), contacts).results("alex", Scopes.Kagi).toList()
        assertEquals(listOf(listOf("web:!k")), out.map { list -> list.map { it.id } })
        assertEquals(Kind.Web, out.single().single().kind)
        assertEquals(0, contacts.searches)
    }

    @Test
    fun the_engine_hands_on_the_text_trimmed() = runTest {
        val handed = mutableListOf<String>()
        webEngine(handed).results("  best pizza ", Scopes.Kagi).toList()
        assertEquals(listOf("best pizza"), handed)
    }

    @Test
    fun a_blank_web_search_lists_nothing_even_with_recents() = runTest {
        val contacts = alex()
        val engine = webEngine(mutableListOf(), contacts, recents = listOf("contact:1"))
        for (text in listOf("", "   ")) assertEquals(listOf(emptyList<SearchResult>()), engine.results(text, Scopes.Kagi).toList())
        assertEquals(0, contacts.resolves)
    }

    @Test
    fun the_web_rows_label_quote_and_url_use_the_same_text() = runTest {
        val opened = mutableListOf<String>()
        val row = webSearchRow(Scopes.DuckDuckGo, "a & b", { "Search for $it." }) { url -> opened += url; LaunchOutcome.Launched }
        assertEquals("Search for a & b.", row.label)
        assertEquals("a & b", row.quoted)
        row.primary.perform()
        assertEquals(listOf("https://duckduckgo.com/?q=a+%26+b"), opened)
    }
}
