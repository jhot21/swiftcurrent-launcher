package me.jhot.swiftcurrent.clock.ring

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.engine.ClockCommands
import me.jhot.swiftcurrent.shell.ClockApp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val TAG = "RingNotifications"

/**
 * The alarm process's notifications. Channels are made here, by the alarm process, before each post, so they exist
 * before the first unlock and without the launcher ever having run. Nothing here reads credential-protected storage.
 */
class RingNotifications(context: Context, private val zone: () -> ZoneId = ZoneId::systemDefault) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(NotificationManager::class.java)

    init {
        // Replaced by the upcoming and snoozed channels: a channel's importance cannot be raised once made. When built,
        // not before every post: the clock graph builds one per process; the few other builds (the still-in-Clock
        // notice, a refused ring start) repeat a delete that does nothing once the channel is gone.
        try {
            manager.deleteNotificationChannel(OLD_CHANNEL_STATUS)
        } catch (e: RuntimeException) {
            Log.e(TAG, "cannot delete the old status channel", e)
        }
    }

    fun ensureChannels() {
        val alarmAudio = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        manager.createNotificationChannels(
            listOf(
                // Sound and vibration come from the ringing service, so they do not depend on this channel.
                channel(CHANNEL_RINGING, R.string.alarm_channel_ringing, NotificationManager.IMPORTANCE_HIGH) {
                    setSound(null, null)
                    enableVibration(false)
                },
                channel(CHANNEL_SERVICE, R.string.alarm_channel_service, NotificationManager.IMPORTANCE_LOW),
                // Clock's importance for these: on the lock screen and in the shade's alerting section, but quiet.
                channel(CHANNEL_UPCOMING, R.string.alarm_channel_upcoming, NotificationManager.IMPORTANCE_DEFAULT) {
                    setSound(null, null)
                    enableVibration(false)
                },
                channel(CHANNEL_SNOOZED, R.string.alarm_channel_snoozed, NotificationManager.IMPORTANCE_DEFAULT) {
                    setSound(null, null)
                    enableVibration(false)
                },
                channel(CHANNEL_MISSED, R.string.alarm_channel_missed, NotificationManager.IMPORTANCE_DEFAULT),
                channel(CHANNEL_CHANGES, R.string.alarm_channel_changes, NotificationManager.IMPORTANCE_DEFAULT),
                // Only for when the ringing service could not start: the notification is then the sound.
                channel(CHANNEL_BACKUP, R.string.alarm_channel_backup, NotificationManager.IMPORTANCE_HIGH) {
                    setSound(Settings.System.DEFAULT_ALARM_ALERT_URI, alarmAudio)
                    enableVibration(true)
                },
            ),
        )
    }

    private fun channel(id: String, name: Int, importance: Int, setup: NotificationChannel.() -> Unit = {}) =
        NotificationChannel(id, app.getString(name), importance).apply {
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setup()
        }

    /** Shown for the moment between the service starting and knowing what rings. */
    fun preparing(): Notification {
        ensureChannels()
        return Notification.Builder(app, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(app.getString(R.string.alarm_default_label))
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** For when building a proper notification failed: going foreground must not depend on it. */
    fun minimal(): Notification {
        try {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_SERVICE, "Alarm", NotificationManager.IMPORTANCE_LOW))
        } catch (e: RuntimeException) {
            Log.e(TAG, "cannot make the service channel", e)
        }
        return Notification.Builder(app, CHANNEL_SERVICE)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /**
     * The foreground notification of a ring, as Clock's heads-up: the name, then "Sun 1:48 AM". The system shows the
     * ringing screen from its full-screen intent, or this as a heads-up while the phone is in use. Only with [alert]
     * does an update of it pop up (or bring the screen) again: a new ring with no ringing screen up to show it.
     */
    fun ringing(token: Token, label: String?, alert: Boolean = false): Notification {
        ensureChannels()
        val screen = screen(token, start = false)
        return Notification.Builder(app, CHANNEL_RINGING)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(title(label))
            .setContentText(dayTime(token.scheduledFor))
            .setOnlyAlertOnce(!alert)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .addAction(action(R.string.alarm_snooze, serviceAction(RingingService.ACTION_SNOOZE, token)))
            .addAction(action(R.string.alarm_stop, serviceAction(RingingService.ACTION_STOP, token)))
            .build()
    }

    fun upcoming(token: Token, label: String?) = post(
        token.alarmId,
        STATUS_ID,
        Notification.Builder(app, CHANNEL_UPCOMING)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(app.getString(R.string.alarm_upcoming))
            .setContentText(notice(token.scheduledFor, label))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(R.string.alarm_dismiss_alarm, command(ClockCommands.ACTION_SKIP_UPCOMING, token)))
            .build(),
    )

    /** Ongoing, as a recompute posts it again: swiped away, it would keep coming back. */
    fun snoozed(token: Token, until: Instant, label: String?) = post(
        token.alarmId,
        STATUS_ID,
        Notification.Builder(app, CHANNEL_SNOOZED)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(app.getString(R.string.alarm_snoozed))
            .setContentText(notice(until, label))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            // Clock's label for ending a snooze; it is the Stop command.
            .addAction(action(R.string.alarm_dismiss_alarm, command(ClockCommands.ACTION_STOP, token)))
            .build(),
    )

    /** Stays until the user clears it; [clear] leaves it. */
    fun missed(alarmId: Long, label: String?, at: Instant) = post(
        alarmId,
        MISSED_ID,
        Notification.Builder(app, CHANNEL_MISSED)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(app.getString(R.string.alarm_missed))
            .setContentText(notice(at, label))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .build(),
    )

    /** An event alarm went with its cancelled or deleted event. Under its own id, so a later ring cannot clear it. */
    fun cancelled(alarmId: Long, label: String?, at: Instant?) = post(
        alarmId,
        CANCELLED_ID,
        Notification.Builder(app, CHANNEL_CHANGES)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(app.getString(R.string.alarm_cancelled))
            .setContentText(if (at == null) title(label) else line(label, time(at)))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .build(),
    )

    /**
     * An alarm an older version left in the clock app and meant to dismiss, which nothing here dismisses any more. Its
     * button opens the clock app, so the owner can delete it there. Posted by the launcher process.
     */
    fun stillInClock(legacyId: Long, label: String): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        val clock = clockApp()
        return post(
            legacyId,
            STILL_IN_CLOCK_ID,
            Notification.Builder(app, CHANNEL_CHANGES)
                .setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle(app.getString(R.string.alarm_still_in_clock))
                .setContentText(label)
                .setStyle(Notification.BigTextStyle().bigText(app.getString(R.string.alarm_still_in_clock_text, label)))
                .setAutoCancel(true)
                .apply {
                    if (clock != null) {
                        val open = PendingIntent.getActivity(app, legacyId.toInt(), clock, PendingIntent.FLAG_IMMUTABLE)
                        setContentIntent(open)
                        addAction(action(R.string.alarm_open_clock, open))
                    }
                }
                .build(),
            tag = legacyTag(legacyId),
        )
    }

    /** The clock app itself, never this app: its alarm list needs a permission Swiftcurrent does not hold. */
    private fun clockApp(): Intent? = try {
        ClockApp.intent(app.packageManager, app.packageName)
    } catch (e: RuntimeException) {
        Log.e(TAG, "cannot look for the clock app", e)
        null
    }

    /**
     * The ringing service was refused: the notification itself rings, insistently, on the alarm stream, and its screen
     * starts the service from the foreground.
     */
    fun backup(token: Token) {
        val screen = screen(token, start = true)
        post(
            token.alarmId,
            BACKUP_ID,
            Notification.Builder(app, CHANNEL_BACKUP)
                .setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle(app.getString(R.string.alarm_default_label))
                .setContentText(time(token.scheduledFor))
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(screen)
                .setFullScreenIntent(screen, true)
                .setAutoCancel(true)
                .build()
                .apply { flags = flags or Notification.FLAG_INSISTENT },
        )
    }

    /** Upcoming and snoozed notices; never the missed one, nor the ring. */
    fun clear(alarmId: Long) {
        manager.cancel(tag(alarmId), STATUS_ID)
        manager.cancel(tag(alarmId), BACKUP_ID)
    }

    fun clearBackup(alarmId: Long) = manager.cancel(tag(alarmId), BACKUP_ID)

    /** False when it could not be posted. */
    private fun post(alarmId: Long, id: Int, notification: Notification, tag: String = tag(alarmId)): Boolean {
        ensureChannels()
        return try {
            manager.notify(tag, id, notification)
            true
        } catch (e: RuntimeException) {
            // No notification permission is not a reason to lose the rest of the work.
            Log.e(TAG, "cannot post notification for alarm $alarmId", e)
            false
        }
    }

    private fun title(label: String?) = label?.takeIf { it.isNotBlank() } ?: app.getString(R.string.alarm_default_label)

    private fun line(label: String?, text: String) = app.getString(R.string.alarm_notice_line, title(label), text)

    /** "Sun 1:48 AM - Wake", or only the day and time for an unnamed alarm, as Clock writes its notices. */
    private fun notice(at: Instant, label: String?): String =
        label?.takeIf { it.isNotBlank() }?.let { app.getString(R.string.alarm_notice_text, dayTime(at), it) } ?: dayTime(at)

    private fun dayTime(at: Instant): String {
        val skeleton = if (DateFormat.is24HourFormat(app)) "EEEHm" else "EEEhma"
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)
        return DateTimeFormatter.ofPattern(pattern).withZone(zone()).format(at)
    }

    private fun time(at: Instant): String {
        val skeleton = if (DateFormat.is24HourFormat(app)) "Hm" else "hm"
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)
        return DateTimeFormatter.ofPattern(pattern).withZone(zone()).format(at)
    }

    private fun action(title: Int, intent: PendingIntent) =
        Notification.Action.Builder(null, app.getString(title), intent).build()

    private fun screen(token: Token, start: Boolean): PendingIntent = PendingIntent.getActivity(
        app,
        0,
        RingingActivity.intent(app, token, start),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun serviceAction(action: String, token: Token): PendingIntent = PendingIntent.getForegroundService(
        app,
        0,
        RingingService.intent(app, action, token),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun command(action: String, token: Token): PendingIntent = PendingIntent.getBroadcast(
        app,
        0,
        ClockCommands.intent(app, action, token),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val CHANNEL_RINGING = "alarm_ringing"
        const val CHANNEL_SERVICE = "alarm_service"
        const val CHANNEL_UPCOMING = "alarm_upcoming"
        const val CHANNEL_SNOOZED = "alarm_snoozed"
        private const val OLD_CHANNEL_STATUS = "alarm_status"
        const val CHANNEL_MISSED = "alarm_missed"
        const val CHANNEL_BACKUP = "alarm_backup"
        const val CHANNEL_CHANGES = "alarm_changes"
        val CHANNELS = listOf(CHANNEL_RINGING, CHANNEL_SERVICE, CHANNEL_UPCOMING, CHANNEL_SNOOZED, CHANNEL_MISSED, CHANNEL_BACKUP, CHANNEL_CHANGES)

        /** The foreground notifications: one ring at a time. */
        const val RINGING_ID = 1
        const val PREPARING_ID = 2

        /** Per alarm, under [tag]: upcoming and snoozed share one slot, as they never stand together. */
        const val STATUS_ID = 10
        const val MISSED_ID = 11
        const val BACKUP_ID = 12
        const val CANCELLED_ID = 13
        const val STILL_IN_CLOCK_ID = 14

        fun tag(alarmId: Long) = "alarm:$alarmId"

        /** Old rows' ids are not alarm ids, so they get their own tag. */
        fun legacyTag(legacyId: Long) = "legacy-alarm:$legacyId"
    }
}
