package me.jhot.swiftcurrent.clock.api

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.text.format.DateUtils
import android.util.Log
import android.widget.Toast
import me.jhot.swiftcurrent.HomeActivity
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.SwiftcurrentApp
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.engine.ClockCommands
import me.jhot.swiftcurrent.clock.ring.RingingService
import me.jhot.swiftcurrent.clock.ui.AlarmDraft
import me.jhot.swiftcurrent.clock.ui.AlarmsPresenter
import java.time.Instant

private const val TAG = "ApiActivity"

/**
 * Where Android's AlarmClock intents from other apps (Tasker, assistants) arrive: the alarm-changing ones through an
 * alias that requires `com.android.alarm.permission.SET_ALARM` ([AlarmChangeActivity]), `SHOW_ALARMS` through an open
 * one ([AlarmListActivity]), which is refused anything else. Shows nothing itself: it hands the request to [AlarmApi] and finishes once it is done, so the
 * ringing service can still be started while this activity is in the foreground.
 *
 * Show, and a create without skip UI, open the launcher with the alarm list over Home, the latter with the editor
 * filled in and nothing saved. The draft goes through the app's shell state in this process
 * ([me.jhot.swiftcurrent.shell.ShellState.requestAlarms]), never as extras to Home, which is exported and would have
 * to trust them. A create with skip UI is saved and toasted.
 *
 * A request from another app never asks for the notification permission here (no dialog over a headless request):
 * the launcher's start-time ask and the alarm list's warning cover it.
 *
 * In the launcher process, which is not direct-boot aware: before the first unlock these intents reach nothing here.
 */
abstract class ApiActivity(
    /** Whether requests here may change alarms: only behind the guarded alias. */
    private val mayChange: Boolean,
) : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated while the first request is still being handled: that one finishes it, it must not run twice.
        if (savedInstanceState != null) {
            finish()
            return
        }
        handle(intent)
    }

    /**
     * A request sent while this one is still being handled (Tasker setting alarms back to back) arrives here as a new
     * intent, not as a new activity; it is handled too, and the activity finishes once all are done.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private var inFlight = 0

    private fun handle(intent: Intent) {
        val app = application as SwiftcurrentApp
        val deps = app.dependencies
        val api = deps.alarmApi
        if (api == null) {
            if (inFlight == 0) finish()
            return
        }
        val now = Instant.ofEpochMilli(deps.clock.nowMs())
        val parsed = AlarmIntents.parse(intent, now, deps.clock.zone())
        // The open alias is only for showing the list; an explicit intent to it must not change alarms. Its own class
        // says so: an alias or intent component cannot, as a singleTop instance opened through one alias would
        // receive intents sent through the other.
        // Only SHOW_ALARMS itself: a SET_ALARM without an hour also reads as Show, and is not this alias's to take.
        val request = if (!mayChange && (intent.action != AlarmClock.ACTION_SHOW_ALARMS || parsed != ApiRequest.Show)) {
            ApiRequest.Invalid("only SHOW_ALARMS without the SET_ALARM permission")
        } else {
            parsed
        }
        if (request is ApiRequest.Invalid) Log.w(TAG, "refused ${intent.action}: ${request.reason}")
        inFlight++
        app.handleAlarmRequest(api, request) { result ->
            runOnUiThread {
                when (result) {
                    ApiResult.Shown -> openAlarms(app, null)
                    is ApiResult.Confirm -> openAlarms(app, AlarmsPresenter.draftOf(result.alarm, now, deps.clock.zone()))
                    else -> toast(applicationContext, result)
                }
                if (--inFlight == 0) finish()
            }
        }
    }

    private fun openAlarms(app: SwiftcurrentApp, draft: AlarmDraft?) {
        app.shellState.requestAlarms(app.session, draft)
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun toast(context: Context, result: ApiResult?) {
        if (result !is ApiResult.Set) return
        val at = result.ringsAt ?: return
        val time = DateUtils.formatDateTime(
            context,
            at.toEpochMilli(),
            DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY,
        )
        Toast.makeText(context, context.getString(R.string.alarm_api_set, time), Toast.LENGTH_SHORT).show()
    }
}

/** Behind the alias that needs `SET_ALARM`: may change alarms. */
class AlarmChangeActivity : ApiActivity(mayChange = true)

/** Behind the open `SHOW_ALARMS` alias: shows the list, refuses everything else. */
class AlarmListActivity : ApiActivity(mayChange = false)

/** A ringing alarm is the service's; the rest goes to the alarm process's command receiver. */
class AndroidAlarmActions(private val context: Context) : AlarmActions {
    override fun stopRinging(token: Token) = service(RingingService.ACTION_STOP, token)
    override fun stopSnoozed(token: Token) = ClockCommands.send(context, ClockCommands.ACTION_STOP, token)
    override fun skipUpcoming(token: Token) = ClockCommands.send(context, ClockCommands.ACTION_SKIP_UPCOMING, token)
    override fun snooze(token: Token) = service(RingingService.ACTION_SNOOZE, token)

    private fun service(action: String, token: Token) {
        try {
            context.startForegroundService(RingingService.intent(context, action, token))
        } catch (e: RuntimeException) {
            Log.e(TAG, "cannot send $action", e)
        }
    }
}
