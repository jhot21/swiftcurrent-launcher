package me.jhot.swiftcurrent.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface IndexState<out T> {
    data object Cold : IndexState<Nothing>
    data class Loading<T>(val previous: T?) : IndexState<T>
    data class Ready<T>(val value: T, val builtAtMs: Long, val stale: Boolean) : IndexState<T>
    data class Failed<T>(val previous: T?, val error: Throwable) : IndexState<T>
}

/**
 * A value that is expensive to read, kept for as long as this object lives and read again only when asked for
 * after [invalidate]. A change notification therefore costs nothing until somebody wants the value.
 *
 * [load] moves itself off the caller's thread. Once started it runs to the end whatever happens to the caller:
 * search cancels its sources on every keystroke, and a load slower than the typing would otherwise never finish.
 */
class LazyIndex<T : Any>(private val load: suspend () -> T, private val clock: () -> Long) {
    private val current = MutableStateFlow<IndexState<T>>(IndexState.Cold)
    val state: StateFlow<IndexState<T>> = current.asStateFlow()

    private val loading = Mutex()

    // Both guarded by synchronized(this), with every write to the state: an invalidation and the end of a load
    // must not interleave, or a change made during the load would be taken as already read.
    private var invalidations = 0

    @Volatile private var loads = 0

    /** Marks the value out of date. It stays readable, and nothing is loaded. */
    fun invalidate() = synchronized(this) {
        invalidations++
        val now = current.value
        if (now is IndexState.Ready) current.value = now.copy(stale = true)
    }

    /** The value even if out of date; never loads. */
    fun peek(): T? = when (val now = current.value) {
        IndexState.Cold -> null
        is IndexState.Loading -> now.previous
        is IndexState.Ready -> now.value
        is IndexState.Failed -> now.previous
    }

    /**
     * The value, loaded first if there is none or it is out of date; callers that arrive during a load share it.
     * A failed load gives the previous value, and throws only when there is none.
     */
    suspend fun get(): T {
        clean()?.let { return it }
        val seen = loads
        return loading.withLock {
            clean() ?: run {
                val now = current.value
                // The load this caller waited for failed: share that answer rather than try once per caller.
                if (now is IndexState.Failed && loads != seen) now.previous ?: throw now.error else reload()
            }
        }
    }

    /** [get] for a caller that only wants the value ready for later. */
    suspend fun prefetch() {
        try {
            get()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The state says it failed, and the next read tries again.
        }
    }

    private fun clean(): T? = (current.value as? IndexState.Ready)?.takeIf { !it.stale }?.value

    private suspend fun reload(): T = withContext(NonCancellable) {
        val previous = peek()
        val before = synchronized(this@LazyIndex) {
            current.value = IndexState.Loading(previous)
            invalidations
        }
        try {
            val value = load()
            synchronized(this@LazyIndex) {
                loads++
                current.value = IndexState.Ready(value, clock(), stale = invalidations != before)
            }
            value
        } catch (e: Throwable) {
            synchronized(this@LazyIndex) {
                loads++
                current.value = IndexState.Failed(previous, e)
            }
            if (e is Exception && previous != null) previous else throw e
        }
    }
}
