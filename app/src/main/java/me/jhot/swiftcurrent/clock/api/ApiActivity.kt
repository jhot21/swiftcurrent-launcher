package me.jhot.swiftcurrent.clock.api

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.text.format.DateUtils
import android.util.Log
import android.widget.Toast
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.SwiftcurrentApp
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.engine.ClockCommands
import me.jhot.swiftcurrent.clock.ring.RingingService
import java.time.Instant

private const val TAG = "ApiActivity"

/**
 * Where Android's AlarmClock intents from other apps (Tasker, assistants) arrive, through an alias that requires
 * `com.android.alarm.permission.SET_ALARM`. Shows nothing: it hands the request to [AlarmApi] and finishes once it
 * is done, so the ringing service can still be started while this activity is in the foreground.
 *
 * In the launcher process, which is not direct-boot aware: before the first unlock these intents reach nothing
 * here. Until the alarm list and editor exist, a create is saved and toasted, whatever its skip UI.
 */
class ApiActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated while the first request is still being handled: that one finishes it, it must not run twice.
        if (savedInstanceState != null) {
            finish()
            return
        }
        val app = application as SwiftcurrentApp
        val deps = app.dependencies
        val api = deps.alarmApi
        if (api == null) {
            finish()
            return
        }
        val request = AlarmIntents.parse(intent, Instant.ofEpochMilli(deps.nowMs()), deps.zone())
        if (request is ApiRequest.Invalid) Log.w(TAG, "refused ${intent.action}: ${request.reason}")
        app.handleAlarmRequest(api, request) { result ->
            runOnUiThread {
                toast(applicationContext, result)
                finish()
            }
        }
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
