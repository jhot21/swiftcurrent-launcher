package me.jhot.swiftcurrent

import android.content.Intent
import android.content.ServiceConnection
import androidx.room.MultiInstanceInvalidationService
import org.robolectric.Shadows.shadowOf

/**
 * The app every Robolectric test runs as (see `robolectric.properties`), with Room's multi-instance
 * invalidation service bound for real.
 *
 * The alarm store enables multi-instance invalidation, so Room binds that service whenever the
 * database is first used. Robolectric resolves no service by default and hands the connection a null
 * ComponentName and binder, which Room's Kotlin callback rejects with an NPE. Being posted to the
 * main looper, it then fails whichever test next idles: a real failure, of that test, for a database
 * it may never touch.
 */
@OptIn(androidx.room.ExperimentalRoomApi::class)
open class TestApp : SwiftcurrentApp() {
    @Volatile private var testOver = false

    /** Robolectric calls this as a test ends; a real device never does. */
    override fun onTerminate() {
        testOver = true
        super.onTerminate()
    }

    // Work a test leaves running can open the alarm database late. A bind made after Robolectric has reset, before
    // the next app has registered the service, gets a null ComponentName on the next test's main looper.
    override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean =
        !testOver && super.bindService(service, conn, flags)

    override fun onCreate() {
        // The alarm process's receivers run in :alarm in production. Since AGP 9 the unit-test manifest carries them, so
        // Robolectric registers them in the launcher's test process: every broadcast the launcher sends (a reconcile on
        // each start) would then build a second alarm graph on a background thread, and its database would bind Room's
        // invalidation service after the test has ended.
        shadowOf(this).registeredReceivers
            .filter { it.broadcastReceiver.javaClass.name in ALARM_PROCESS_RECEIVERS }
            .forEach { unregisterReceiver(it.broadcastReceiver) }
        // Before super.onCreate(): the launcher's dependencies open the alarm store.
        val intent = Intent(this, MultiInstanceInvalidationService::class.java)
        val binder = MultiInstanceInvalidationService().onBind(intent)
        shadowOf(this).setComponentNameAndServiceForBindServiceForIntent(intent, intent.component, binder)
        super.onCreate()
    }

    private companion object {
        val ALARM_PROCESS_RECEIVERS = setOf(
            "me.jhot.swiftcurrent.clock.engine.CommandReceiver",
            "me.jhot.swiftcurrent.clock.engine.FireReceiver",
            "me.jhot.swiftcurrent.clock.engine.SystemReceiver",
        )
    }
}
