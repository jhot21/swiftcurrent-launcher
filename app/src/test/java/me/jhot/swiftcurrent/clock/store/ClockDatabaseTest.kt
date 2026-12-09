package me.jhot.swiftcurrent.clock.store

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * The alarm store enables multi-instance invalidation, so using it binds Room's service. Robolectric
 * resolves no service by default and would hand the connection a null ComponentName and binder, which
 * Room rejects with an NPE raised on whatever test next idles the main looper. `TestApp` binds the
 * real service; this pins that, so losing that setup fails here rather than in an unrelated test.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ClockDatabaseTest {
    @Test
    fun opening_the_alarm_store_leaves_nothing_on_the_main_looper() {
        val db = ClockDatabase.open(ApplicationProvider.getApplicationContext<Context>())
        runBlocking(Dispatchers.IO) { db.alarms().rows().first() }
        ShadowLooper.idleMainLooper()
    }
}
