package me.jhot.swiftcurrent.shell

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.lock.LauncherSession
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The clock's time-change receiver has to be gone by the time the last collector has left. Released later, on a
 * background thread, it can run after the process, or a test's Robolectric environment, has been torn down, and
 * the exception it throws there is reported against whichever test runs next.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ClockReceiverTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    // The manifest's own receivers (the alarm process's SystemReceiver hears this action too) are not the clock's.
    private val declared = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_RECEIVERS)
        .receivers.orEmpty().map { it.name }.toSet()

    private fun timeReceivers() = shadowOf(app).registeredReceivers.count {
        it.intentFilter.hasAction(Intent.ACTION_TIME_CHANGED) && it.broadcastReceiver.javaClass.name !in declared
    }

    @Test
    fun the_time_change_receiver_is_released_as_the_last_collector_leaves() = runBlocking {
        val clock = DefaultDependencies(app, LauncherSession()).clock
        // Many rounds: a release that merely happens soon would still win some of them.
        repeat(200) {
            val collector = launch(Dispatchers.Default, CoroutineStart.UNDISPATCHED) { clock.clockText().collect {} }
            while (timeReceivers() == 0) Thread.yield()
            collector.cancelAndJoin()
            assertEquals("round $it", 0, timeReceivers())
        }
    }
}
