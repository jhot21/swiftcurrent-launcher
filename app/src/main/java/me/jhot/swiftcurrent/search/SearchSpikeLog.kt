package me.jhot.swiftcurrent.search

import java.io.File

/**
 * What the engine tells whoever measures it (swiftcurrent #77, which chooses the top-row lock window). Ids are
 * for working out a row's position and must never be stored. Called from the engine's thread.
 */
interface SearchObserver {
    fun queryStarted(queryLength: Int) {}

    /** A list went out, top first. */
    fun shown(ids: List<String>) {}

    /**
     * [source] answered after the first list. [wouldTakeTop]: ranked without the lock, one of its rows would be
     * first. [changedTop]: the top row did change.
     */
    fun lateAnswer(source: String, wouldTakeTop: Boolean, changedTop: Boolean) {}

    object None : SearchObserver
}

/**
 * Writes one comma-separated line per event, times in ms from the query's first list:
 * `late,qlen,ms,source,cold,wouldTakeTop,changedTop`, `pick,qlen,ms,row,kind,topChanged` and `key,qlen,ms`.
 * No query text, label, name or id is ever written.
 */
class SearchSpikeRecorder(
    private val clock: () -> Long,
    /** The sources whose index is not loaded, asked as each query starts. */
    private val cold: () -> Set<String>,
    private val write: (String) -> Unit,
) : SearchObserver {
    private var length = 0
    private var coldNow = emptySet<String>()
    private var firstShownAt: Long? = null
    private var ids = emptyList<String>()
    private var topChanged = false

    @Synchronized
    override fun queryStarted(queryLength: Int) {
        firstShownAt?.let { write("key,$length,${clock() - it}") }
        length = queryLength
        coldNow = cold()
        firstShownAt = null
        ids = emptyList()
        topChanged = false
    }

    @Synchronized
    override fun shown(ids: List<String>) {
        if (ids.isEmpty()) return
        if (firstShownAt == null) firstShownAt = clock()
        this.ids = ids
    }

    @Synchronized
    override fun lateAnswer(source: String, wouldTakeTop: Boolean, changedTop: Boolean) {
        val since = firstShownAt ?: return
        topChanged = topChanged || changedTop
        write("late,$length,${clock() - since},$source,${bit(source in coldNow)},${bit(wouldTakeTop)},${bit(changedTop)}")
    }

    /** The owner tapped a row or pressed Enter. */
    @Synchronized
    fun picked(id: String, kind: Kind) {
        val since = firstShownAt ?: return
        write("pick,$length,${clock() - since},${ids.indexOf(id)},$kind,${bit(topChanged)}")
        firstShownAt = null
    }

    private fun bit(value: Boolean) = if (value) 1 else 0
}

/** An append-only text file that drops its oldest half when it would pass [maxBytes]. Not for the main thread. */
class CappedLog(private val file: File, private val maxBytes: Long = 1_000_000) {
    @Synchronized
    fun append(line: String) {
        val bytes = "$line\n".toByteArray()
        if (file.length() + bytes.size > maxBytes) {
            val lines = file.readLines()
            file.writeText(lines.drop(lines.size / 2 + 1).joinToString("") { "$it\n" })
        }
        file.appendBytes(bytes)
    }
}
