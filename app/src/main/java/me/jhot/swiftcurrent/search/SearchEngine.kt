package me.jhot.swiftcurrent.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * How long after the first list is shown a late answer may still take the top row. A starting value:
 * swiftcurrent #77 sets it from measurements on the phone.
 */
private const val TOP_LOCK_MS = 250L

/** Only there to end a source that hangs; a slow one that works still joins, and the next keystroke ends the wait anyway. */
private const val SOURCE_CAP_MS = 10_000L

open class SearchEngine(
    private val sources: List<SearchSource>,
    private val timeoutMs: Long = SOURCE_CAP_MS,
    private val settleMs: Long = 100,
    private val options: () -> RankingOptions = { RankingOptions() },
    private val recents: () -> List<String> = { emptyList() },
    // Recents ids picked as an action inside another result, to that result: tapping one credits the owner.
    private val recentOwners: () -> Map<String, String> = { emptyMap() },
    // Contacts took about 200 ms to resolve on a warm emulator and about 400 ms in a slow session, so a tighter
    // budget dropped them. Every source answering ends the wait early, so this only costs time when one is stuck.
    private val recentsSettleMs: Long = 750,
    private val defaultApps: () -> DefaultApps = { DefaultApps() },
    /** [ContactHiding] keys of the contact methods the owner hid; read on each list, so a hide shows at once. */
    private val hidden: () -> Set<String> = { emptySet() },
    /**
     * Where matching and ranking run, so a keystroke never does that work on the main thread the list is drawn
     * on. Null keeps the caller's dispatcher, which is what the virtual-time tests rely on.
     */
    private val compute: CoroutineDispatcher? = null,
    /**
     * Told how long each source took to answer [results]; a null count is a source that timed out or failed.
     * A callback, because this class is plain JVM code. The query can be a contact's name, so a listener that
     * logs must not log its text. May be called on any thread.
     */
    private val onSourceTiming: (name: String, ms: Long, count: Int?, query: String) -> Unit = { _, _, _, _ -> },
    private val topLockMs: Long = TOP_LOCK_MS,
    /** Milliseconds on any steady clock; a parameter so virtual-time tests can supply theirs. */
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val observer: SearchObserver = SearchObserver.None,
) {
    // The recents answer for this engine's life (one search open), so clearing the field again asks no source.
    // Collections overlap (a keystroke cancels one while the next starts), so the answer is read and kept under a
    // lock; a resolve cut short by a keystroke keeps nothing, and the next empty query asks again.
    private val recentsLock = Mutex()
    private var resolvedRecents: List<SearchResult>? = null

    /**
     * Emits a growing merged, ranked list as each source answers. A source that throws, or is still
     * silent after [timeoutMs], is dropped; it never holds up the others.
     *
     * The first list waits until every source that [SearchSource.gatesFirstPaint] has answered or [settleMs]
     * has passed, whichever is first. Sources answer at different speeds, and showing each answer the moment it arrives made the
     * top row change shape (a contact gaining its app shortcuts) a moment after it appeared. Anything
     * slower than [settleMs] still streams in afterward, as before.
     *
     * A late answer may take the top row for [topLockMs] after the first list. After that the top row stays
     * for this query and later answers rank below it, since that row is what Enter opens and what a finger
     * may be heading for. The next keystroke ranks from scratch.
     *
     * [options] is read once per query and used for every list it emits, so a learned score that
     * changes while the owner types never reorders a list already shown.
     *
     * Nothing typed gives the owner's recent picks instead (see [recentRows]), as one list.
     */
    open fun results(query: String): Flow<List<SearchResult>> = channelFlow {
        observer.queryStarted(query.length)
        if (query.isEmpty()) {
            val ids = recents()
            val rows = if (ids.isEmpty()) emptyList() else recentsLock.withLock { resolvedRecents ?: recentRows(ids).also { resolvedRecents = it } }
            // The rows are kept for this engine's life, so a way hidden meanwhile is dropped when they are sent.
            val hiding = hidden()
            // A recents row for one way to reach a contact is known by the contact it belongs to and its own id.
            send(rows.filterNot { r -> r.ownerId != null && ContactHiding.key(r.ownerId, r.id) in hiding })
            return@channelFlow
        }
        if (query.isBlank()) {
            send(emptyList())
            return@channelFlow
        }
        val ranking = options()
        val defaults = defaultApps()
        // Children only send their answer here; the list is accumulated in this body alone,
        // so no state is shared between coroutines whatever dispatcher the caller collects on.
        val answers = Channel<Pair<SearchSource, List<SearchResult>?>>(Channel.UNLIMITED)
        for (source in sources) {
            launch {
                val started = System.nanoTime()
                val found = withTimeoutOrNull(timeoutMs) { answerOrNull { source.search(query) } }
                onSourceTiming(source.name, msSince(started), found?.size, query)
                answers.send(source to found)
            }
        }
        val merged = mutableListOf<SearchResult>()
        val gating = sources.count { it.gatesFirstPaint }
        // By name, which is what a result carries of its source.
        val neverOnTop = sources.filterNot { it.gatesFirstPaint }.mapTo(HashSet()) { it.name }
        var received = 0
        var gatingReceived = 0
        fun absorb(answer: Pair<SearchSource, List<SearchResult>?>) {
            val (source, found) = answer
            received++
            if (source.gatesFirstPaint) gatingReceived++
            if (found != null) merged += found
        }

        var firstShownAt: Long? = null
        var topId: String? = null

        /** [late] is the answer that asked for this list, once a first one has gone out. */
        suspend fun show(late: Pair<SearchSource, List<SearchResult>?>? = null) {
            val now = clock()
            val locked = firstShownAt?.let { now - it >= topLockMs } == true
            var ordered = Ranking.order(query, ContactFolding.mark(merged.toList()), ranking)
            // The locked row, else the best row of a source allowed on top. Moved before folding, so that it is
            // the row shortcuts fold onto.
            val unlocked = ordered.firstOrNull { it.sourceName !in neverOnTop }
            val keep = ordered.firstOrNull { locked && it.id == topId } ?: unlocked
            if (keep != null && keep !== ordered.first()) ordered = listOf(keep) + ordered.filter { it !== keep }
            val list = ContactHiding.apply(ContactFolding.foldIntoTop(fewEvents(ordered), defaults), hidden())
            if (late != null && firstShownAt != null) {
                val (source, found) = late
                val wouldTakeTop = unlocked != null && unlocked.id != topId && found.orEmpty().any { it.id == unlocked.id }
                observer.lateAnswer(source.name, wouldTakeTop, changedTop = list.firstOrNull()?.id != topId)
            }
            observer.shown(list.map { it.id })
            if (list.isNotEmpty()) {
                if (firstShownAt == null) firstShownAt = now
                // A row of a source that may not hold the top is not worth keeping there.
                if (!locked) topId = list.first().takeIf { it.sourceName !in neverOnTop }?.id
            }
            send(list)
        }

        // Nothing yet means nothing to show, so the previous list stays rather than flashing empty.
        // Every source waited for having found nothing is an answer too: it must clear the previous query's list.
        fun worthShowing() = merged.isNotEmpty() || received == sources.size || (gating > 0 && gatingReceived == gating)

        // Hold the first paint, unless the settle time is zero.
        if (settleMs > 0) {
            withTimeoutOrNull(settleMs) { while (gatingReceived < gating) absorb(answers.receive()) }
            if (worthShowing()) show()
        }
        while (received < sources.size) {
            val answer = answers.receive()
            absorb(answer)
            if (worthShowing()) show(answer)
        }
    }.let { flow -> if (compute == null) flow else flow.flowOn(compute) }

    /**
     * The rows for [ids], newest first: every source asked at once, and whatever has answered after
     * [recentsSettleMs] is the list. A later answer is dropped rather than added, so the list never grows or
     * reorders once shown, and ids that resolved nowhere let older ones fill the [RECENTS_SHOWN] rows. Not ranked
     * and not folded: the order is the order they were picked in, and every row is a plain tap target.
     *
     * The sources run as children of [this] so that one stuck in an uninterruptible call delays only the end of
     * the flow, not the list.
     */
    private suspend fun CoroutineScope.recentRows(ids: List<String>): List<SearchResult> {
        val wanted = ids.toCollection(LinkedHashSet())
        val answers = Channel<Pair<Int, List<SearchResult>?>>(Channel.UNLIMITED)
        val asks = sources.mapIndexed { index, source ->
            launch {
                val started = System.nanoTime()
                val found = answerOrNull { source.resolve(wanted) }
                onSourceTiming(source.name, msSince(started), found?.size, "")
                answers.send(index to found)
            }
        }
        val bySource = arrayOfNulls<List<SearchResult>>(sources.size)
        val answered = BooleanArray(sources.size)
        var received = 0
        withTimeoutOrNull(recentsSettleMs) {
            while (received < sources.size) {
                val (index, found) = answers.receive()
                bySource[index] = found
                answered[index] = true
                received++
            }
        }
        asks.forEach { it.cancel() }
        sources.forEachIndexed { index, source -> if (!answered[index]) onSourceTiming(source.name, recentsSettleMs, null, "") }
        // Source order, not answer order, settles an id two sources both claim, so the same open shows the same row.
        val byId = HashMap<String, SearchResult>()
        bySource.forEach { found -> found?.forEach { byId.putIfAbsent(it.id, it) } }
        val owners = recentOwners()
        return wanted.asSequence().mapNotNull { byId[it] }.take(RECENTS_SHOWN)
            .map { it.copy(secondary = emptyList(), ownerId = it.ownerId ?: owners[it.id]) }.toList()
    }

    /** The first [EVENTS_SHOWN] events as ranked, so a calendar cannot fill the list; other rows are untouched. */
    private fun fewEvents(ranked: List<SearchResult>): List<SearchResult> {
        var events = 0
        return ranked.filter { it.kind != Kind.Event || ++events <= EVENTS_SHOWN }
    }

    private fun msSince(startedNanos: Long) = (System.nanoTime() - startedNanos) / 1_000_000

    private suspend fun answerOrNull(ask: suspend () -> List<SearchResult>): List<SearchResult>? =
        try {
            ask()
        } catch (e: CancellationException) {
            // Only real cancellation of this coroutine propagates. A source that
            // cancelled itself (e.g. an inner withTimeout) is just dropped, or the
            // body would wait forever for its answer.
            if (!currentCoroutineContext().isActive) throw e
            null
        } catch (e: Exception) {
            null
        }

    private companion object {
        const val RECENTS_SHOWN = 8
        const val EVENTS_SHOWN = 5
    }
}
