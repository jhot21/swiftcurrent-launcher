package me.jhot.swiftcurrent

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.room.MultiInstanceInvalidationService
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.robolectric.Shadows.shadowOf

/** The two tests run in order: the second acts as work that the first left running after it ended. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
@OptIn(androidx.room.ExperimentalRoomApi::class)
class TestAppTest {
    private var connects = 0

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            connects++
        }

        override fun onServiceDisconnected(name: ComponentName?) = Unit
    }

    private fun bind(app: Context): Boolean {
        val bound = app.bindService(Intent(app, MultiInstanceInvalidationService::class.java), connection, Context.BIND_AUTO_CREATE)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        return bound
    }

    @Test
    fun a_the_running_app_binds() {
        val app = ApplicationProvider.getApplicationContext<TestApp>()
        finished = app
        assertEquals(true, bind(app))
        assertEquals(1, connects)
    }

    @Test
    fun b_an_app_whose_test_is_over_binds_nothing() {
        assertEquals(false, bind(checkNotNull(finished)))
        assertEquals(0, connects)
    }

    private companion object {
        var finished: TestApp? = null
    }
}
