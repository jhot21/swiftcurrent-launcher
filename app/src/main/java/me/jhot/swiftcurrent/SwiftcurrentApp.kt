package me.jhot.swiftcurrent

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import me.jhot.swiftcurrent.clock.api.AlarmApi
import me.jhot.swiftcurrent.clock.api.ApiRequest
import me.jhot.swiftcurrent.clock.api.ApiResult
import me.jhot.swiftcurrent.clock.engine.ClockCommands
import me.jhot.swiftcurrent.clock.engine.ClockGraph
import me.jhot.swiftcurrent.clock.engine.isAlarmProcess
import me.jhot.swiftcurrent.context.BLUETOOTH_CHANGE_ACTIONS
import me.jhot.swiftcurrent.context.DefaultMeldModes
import me.jhot.swiftcurrent.lock.LauncherSession
import me.jhot.swiftcurrent.lock.ScreenResetReceiver
import me.jhot.swiftcurrent.shell.DefaultDependencies
import me.jhot.swiftcurrent.shell.LauncherDependencies
import me.jhot.swiftcurrent.shell.ShellData
import me.jhot.swiftcurrent.shell.ShellState

open class SwiftcurrentApp : Application() {
    val session = LauncherSession()
    val shellState = ShellState()

    /** Created once per process; the activity may be recreated, the data layer is not. */
    val dependencies: LauncherDependencies by lazy { createDependencies() }

    /** The seam tests use to run the real activity against fakes. */
    protected open fun createDependencies(): LauncherDependencies = DefaultDependencies(this, session)

    /**
     * What the shell loaded and whether first run was offered. Held here so an activity recreation
     * neither flashes a black frame while reloading nor offers setup a second time.
     */
    val shellData: ShellData by lazy { ShellData(dependencies, Dispatchers.IO) }

    private val alarmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Moves the event alarms an older version kept for the Clock handoff into the alarm store; [done] runs when that
     * has finished, however it went. Safe to run any number of times.
     */
    fun importOldAlarms(done: () -> Unit = {}) {
        alarmScope.launch {
            try {
                dependencies.importOldAlarms()
            } catch (e: Exception) {
                // An import that failed is tried again at the next start; it must not take the launcher down.
                Log.e("AlarmImport", "import failed", e)
            } finally {
                done()
            }
        }
    }

    /**
     * Handles what another app asked of the alarms, off the main thread and beyond the activity that received it;
     * [done] gets the result, or null if it failed.
     */
    fun handleAlarmRequest(api: AlarmApi, request: ApiRequest, done: (ApiResult?) -> Unit) {
        alarmScope.launch {
            val result = try {
                api.handle(request)
            } catch (e: Exception) {
                Log.e("AlarmApi", "alarm request failed", e)
                null
            }
            done(result)
        }
    }

    /** Waits for every alarm request and import started so far: tests settle on this instead of polling. */
    @VisibleForTesting
    internal suspend fun awaitAlarmWork() = alarmScope.coroutineContext.job.children.toList().joinAll()

    /** Seam for tests: Robolectric runs every app as the main process. */
    protected open fun currentProcessName(): String = getProcessName().orEmpty()

    override fun onCreate() {
        super.onCreate()
        // Before anything else: :alarm may run before the first unlock, where launcher storage cannot be read.
        if (isAlarmProcess(currentProcessName())) {
            ClockGraph.of(this)
            return
        }
        // App lifetime: never unregistered, so any screen-off resets the launcher.
        registerReceiver(ScreenResetReceiver(session), ScreenResetReceiver.filter(), Context.RECEIVER_NOT_EXPORTED)

        // Screen off is one of the calendar check's triggers, while this process runs.
        registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = ClockCommands.reconcile(context)
            },
            ScreenResetReceiver.filter(),
            Context.RECEIVER_NOT_EXPORTED,
        )

        // Context changes are nudges to re-read, never state themselves. Registered here, for the process,
        // since Meld delivers only to runtime receivers and one tied to an activity would miss changes.
        val refresh = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = dependencies.refreshContext()
        }
        // Meld is another app, so its broadcast needs an exported receiver. Any app could send this action,
        // which is harmless: it only causes a re-read of Meld's provider. A blocked set that changed does
        // not move the active modes, so it has an action of its own.
        ContextCompat.registerReceiver(
            this,
            refresh,
            IntentFilter().apply {
                addAction(DefaultMeldModes.ACTION_MODES_CHANGED)
                addAction(DefaultMeldModes.ACTION_BLOCKED_APPS_CHANGED)
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
        // Exported because these come from the Bluetooth process (its own uid, not system_server), which a
        // not-exported receiver may not hear. They are protected broadcasts, so no other app can send them.
        ContextCompat.registerReceiver(
            this,
            refresh,
            IntentFilter().apply { BLUETOOTH_CHANGE_ACTIONS.forEach(::addAction) },
            ContextCompat.RECEIVER_EXPORTED,
        )
        // A stopped process missed every broadcast, so read once at start.
        dependencies.refreshContext()
        // After an update the launcher starts (as home app) before anything else touches the old alarms.
        importOldAlarms()
        ClockCommands.reconcile(this)
    }
}
