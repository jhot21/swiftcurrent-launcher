package me.jhot.swiftcurrent.search

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LazyIndexTest {
    private var loads = 0
    private var gate: CompletableDeferred<Unit>? = null
    private var failure: Exception? = null
    private val index = LazyIndex(
        load = {
            val n = ++loads
            gate?.await()
            failure?.let { throw it }
            "v$n"
        },
        clock = { 42L },
    )

    @Test
    fun two_callers_share_one_load() = runTest {
        gate = CompletableDeferred()
        val first = async { index.get() }
        val second = async { index.get() }
        runCurrent()
        gate!!.complete(Unit)
        assertEquals("v1" to "v1", first.await() to second.await())
        assertEquals(1, loads)
    }

    @Test
    fun the_state_goes_from_cold_through_loading_to_ready() = runTest {
        assertEquals(IndexState.Cold, index.state.value)
        gate = CompletableDeferred()
        val read = async { index.get() }
        runCurrent()
        assertEquals(IndexState.Loading<String>(null), index.state.value)
        gate!!.complete(Unit)
        read.await()
        assertEquals(IndexState.Ready("v1", builtAtMs = 42, stale = false), index.state.value)
    }

    @Test
    fun invalidating_does_not_load_and_the_old_value_stays_readable() = runTest {
        index.get()
        index.invalidate()
        assertEquals(1, loads)
        assertEquals("v1", index.peek())
        assertEquals(IndexState.Ready("v1", builtAtMs = 42, stale = true), index.state.value)
    }

    @Test
    fun a_read_after_invalidating_loads_once_more() = runTest {
        index.get()
        index.invalidate()
        assertEquals("v2", index.get())
        assertEquals("v2", index.get())
        assertEquals(2, loads)
    }

    @Test
    fun an_invalidation_during_a_load_leaves_its_result_stale() = runTest {
        gate = CompletableDeferred()
        val read = async { index.get() }
        runCurrent()
        index.invalidate()
        gate!!.complete(Unit)
        assertEquals("v1", read.await())
        assertEquals(IndexState.Ready("v1", builtAtMs = 42, stale = true), index.state.value)
        gate = null
        assertEquals("v2", index.get())
    }

    @Test
    fun a_failed_reload_keeps_the_previous_value() = runTest {
        index.get()
        index.invalidate()
        failure = IllegalStateException("binder died")
        assertEquals("v1", index.get())
        assertEquals("v1", index.peek())
        assertTrue(index.state.value is IndexState.Failed)
    }

    @Test
    fun a_failed_first_load_reaches_the_caller_and_the_next_one_retries() = runTest {
        failure = IllegalStateException("binder died")
        assertEquals("binder died", runCatching { index.get() }.exceptionOrNull()?.message)
        assertNull(index.peek())
        failure = null
        assertEquals("v2", index.get())
    }

    @Test
    fun callers_waiting_on_a_load_that_fails_do_not_each_try_again() = runTest {
        gate = CompletableDeferred()
        failure = IllegalStateException("binder died")
        val reads = List(3) { async { runCatching { index.get() }.isFailure } }
        runCurrent()
        gate!!.complete(Unit)
        assertEquals(listOf(true, true, true), reads.map { it.await() })
        assertEquals(1, loads)
    }

    @Test
    fun prefetch_swallows_a_failure() = runTest {
        failure = IllegalStateException("binder died")
        index.prefetch()
        assertTrue(index.state.value is IndexState.Failed)
    }

    @Test
    fun a_caller_cancelled_mid_load_does_not_throw_the_load_away() = runTest {
        gate = CompletableDeferred()
        // A keystroke replacing the search that started the load.
        val replaced = launch { index.get() }
        runCurrent()
        val cancelling = launch { replaced.cancelAndJoin() }
        runCurrent()
        gate!!.complete(Unit)
        cancelling.join()
        assertEquals("v1", index.get())
        assertEquals(1, loads)
    }
}
