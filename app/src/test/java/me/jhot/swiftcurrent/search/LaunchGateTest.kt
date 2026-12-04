package me.jhot.swiftcurrent.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class LaunchGateTest {
    private val launched = mutableListOf<String>()
    private val failures = mutableListOf<String>()
    private val errors = mutableListOf<String>()
    private var failedText = "could not launch"

    private fun TestScope.gate(
        scope: CoroutineScope = this,
        io: () -> CoroutineDispatcher = StandardTestDispatcher(testScheduler).let { d -> { d } },
    ) = LaunchGate(scope, io, { failedText }, { failures += it }, { errors += it.message.orEmpty() })

    private fun LaunchGate.go(name: String, block: () -> LaunchOutcome = { LaunchOutcome.Launched }) =
        run({ launched += name }, block)

    @Test
    fun a_successful_launch_calls_on_launched_and_reports_nothing() = runTest {
        gate().go("a")
        advanceUntilIdle()
        assertEquals(listOf("a"), launched)
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun a_failed_outcome_reports_its_message_and_not_on_launched() = runTest {
        gate().go("a") { LaunchOutcome.Failed("gone") }
        advanceUntilIdle()
        assertEquals(emptyList<String>(), launched)
        assertEquals(listOf("gone"), failures)
    }

    @Test
    fun an_exception_is_logged_and_reported_as_the_failed_text() = runTest {
        gate().go("a") { throw SecurityException("binder") }
        advanceUntilIdle()
        assertEquals(listOf("binder"), errors)
        assertEquals(listOf("could not launch"), failures)
        assertEquals(emptyList<String>(), launched)
    }

    @Test
    fun a_second_launch_while_one_is_in_flight_is_dropped() = runTest {
        val gate = gate()
        var secondRan = false
        gate.go("a")
        gate.go("b") { secondRan = true; LaunchOutcome.Launched }
        advanceUntilIdle()
        assertEquals(listOf("a"), launched)
        assertEquals(false, secondRan)
    }

    @Test
    fun the_gate_opens_again_after_success_failure_and_exception() = runTest {
        val gate = gate()
        gate.go("a")
        advanceUntilIdle()
        gate.go("b") { LaunchOutcome.Failed("no") }
        advanceUntilIdle()
        gate.go("c") { error("boom") }
        advanceUntilIdle()
        gate.go("d")
        advanceUntilIdle()
        assertEquals(listOf("a", "d"), launched)
        assertEquals(listOf("no", "could not launch"), failures)
    }

    @Test
    fun an_exception_from_on_launched_is_reported_and_releases_the_gate() = runTest {
        val gate = gate()
        gate.run({ error("after") }) { LaunchOutcome.Launched }
        advanceUntilIdle()
        gate.go("next")
        advanceUntilIdle()
        assertEquals(listOf("could not launch"), failures)
        assertEquals(listOf("next"), launched)
    }

    @Test
    fun cancellation_is_not_reported() = runTest {
        gate(CoroutineScope(coroutineContext + Job())).go("a") { throw CancellationException("stop") }
        advanceUntilIdle()
        assertEquals(emptyList<String>(), failures)
        assertEquals(emptyList<String>(), errors)
        assertEquals(emptyList<String>(), launched)
    }

    @Test
    fun a_scope_cancelled_mid_launch_reports_nothing() = runTest {
        val child = CoroutineScope(coroutineContext + Job())
        gate(child).go("a")
        child.cancel()
        advanceUntilIdle()
        assertEquals(emptyList<String>(), failures)
        assertEquals(emptyList<String>(), launched)
    }

    @Test
    fun the_dispatcher_and_failed_text_are_read_at_launch_time() = runTest {
        var dispatched = 0
        val inner = StandardTestDispatcher(testScheduler)
        val counting = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatched++
                inner.dispatch(context, block)
            }
        }
        var io: CoroutineDispatcher = inner
        val gate = gate(io = { io })
        io = counting
        failedText = "changed"
        gate.go("a") { error("boom") }
        advanceUntilIdle()
        assertEquals(1, dispatched)
        assertEquals(listOf("changed"), failures)
    }
}
