package me.jhot.swiftcurrent.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One launch at a time: a second tap while the first is in flight would launch (and count) twice. Launches are
 * blocking IPC, so they run on [io]; the outcome is handled in [scope]'s context.
 *
 * Call from the thread [scope] runs on. [io] and [failedText] are read at each launch, so a screen can keep one gate
 * while they change.
 */
class LaunchGate(
    private val scope: CoroutineScope,
    private val io: () -> CoroutineDispatcher,
    private val failedText: () -> String,
    private val onFailure: (String) -> Unit,
    private val onError: (Exception) -> Unit = {},
) {
    private var launching = false

    fun run(onLaunched: () -> Unit = {}, block: () -> LaunchOutcome) {
        if (launching) return
        launching = true
        scope.launch {
            try {
                when (val out = withContext(io()) { block() }) {
                    LaunchOutcome.Launched -> onLaunched()
                    is LaunchOutcome.Failed -> onFailure(out.message)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Binder calls can throw (SecurityException, DeadObjectException); show it, never crash. The
                // exception's own text is not written for the person holding the phone.
                onError(e)
                onFailure(failedText())
            } finally {
                launching = false
            }
        }
    }
}
