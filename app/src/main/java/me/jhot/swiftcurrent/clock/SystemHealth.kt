package me.jhot.swiftcurrent.clock

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.clock.ring.RingNotifications
import me.jhot.swiftcurrent.clock.store.AlarmStore
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "AlarmHealth"

/** The alarm stream's volume, as the settings page's slider moves it. */
interface AlarmVolume {
    val min: Int
    val max: Int

    /** Null when it cannot be read. */
    fun get(): Int?
    fun set(index: Int)
}

/** What the alarm list asks of the system: its health, the pages that fix it, the alarm volume. */
interface AlarmSystem {
    /** Never throws; whatever cannot be read is left healthy. */
    suspend fun health(): HealthState

    /** The system page for [page], or this app's details page if that one does not open on this phone. */
    fun fixIntent(page: FixPage): Intent

    val volume: AlarmVolume

    /** Kept across starts: the notification permission was asked for at least once, so a silent denial means "don't ask again". */
    var notificationsAsked: Boolean

    /** True the first time in this process: the start check for the notification permission runs once per start. */
    fun claimStartAsk(): Boolean
}

/** Reads the real system. Runs in the launcher's process; the reads go to [io]. */
class AndroidAlarmSystem(
    context: Context,
    private val store: AlarmStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : AlarmSystem {
    private val app = context.applicationContext
    private val pkg = app.packageName
    private val prefs by lazy { app.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val startAsked = AtomicBoolean(false)
    private val notifications get() = app.getSystemService(NotificationManager::class.java)
    private val audio get() = app.getSystemService(AudioManager::class.java)

    override suspend fun health(): HealthState = withContext(io) {
        readHealth(
            notificationsAllowed = {
                app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
                    notifications.areNotificationsEnabled()
            },
            ringChannelLowered = {
                // Not made yet (no ring so far) is not lowered: it is made at high importance.
                val channel = notifications.getNotificationChannel(RingNotifications.CHANNEL_RINGING)
                channel != null && channel.importance < NotificationManager.IMPORTANCE_HIGH
            },
            fullScreenAllowed = { notifications.canUseFullScreenIntent() },
            exactAlarmsAllowed = { app.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() },
            alarmVolumeZero = { audio.getStreamVolume(AudioManager.STREAM_ALARM) == 0 },
            dnd = { dndOf(notifications) },
            notScheduled = { store.readAll().count { (alarm, occ) -> alarm.enabled && occ?.phase == Phase.NOT_SCHEDULED } },
            homeApp = { app.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME) },
        )
    }

    override fun fixIntent(page: FixPage): Intent {
        val pm = app.packageManager
        val opens = candidates(page).firstOrNull { intent ->
            try {
                pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())) != null
            } catch (e: RuntimeException) {
                Log.w(TAG, "cannot resolve ${intent.action}", e)
                false
            }
        }
        return (opens ?: appDetails()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun appDetails() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))

    private fun candidates(page: FixPage): List<Intent> = when (page) {
        FixPage.APP_NOTIFICATIONS -> listOf(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg),
        )
        FixPage.RING_CHANNEL -> listOf(
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                .putExtra(Settings.EXTRA_CHANNEL_ID, RingNotifications.CHANNEL_RINGING),
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg),
        )
        FixPage.FULL_SCREEN -> listOf(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$pkg")))
        FixPage.EXACT_ALARMS -> listOf(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$pkg")))
        FixPage.SOUND -> listOf(Intent(Settings.ACTION_SOUND_SETTINGS))
        // Do Not Disturb's own page has no public action constant; its action string is stable since Android 6.
        FixPage.DND -> listOf(Intent(ZEN_MODE_SETTINGS), Intent(Settings.ACTION_SOUND_SETTINGS))
        FixPage.HOME_APP -> listOf(Intent(Settings.ACTION_HOME_SETTINGS), Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
    }

    override val volume = object : AlarmVolume {
        override val min get() = guard(0) { audio.getStreamMinVolume(AudioManager.STREAM_ALARM) }
        override val max get() = guard(7) { audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) }
        override fun get(): Int? = guard(null) { audio.getStreamVolume(AudioManager.STREAM_ALARM) }
        override fun set(index: Int) {
            guard(Unit) { audio.setStreamVolume(AudioManager.STREAM_ALARM, index, 0) }
        }
    }

    override var notificationsAsked: Boolean
        get() = guard(false) { prefs.getBoolean(KEY_ASKED, false) }
        set(value) {
            guard(Unit) { prefs.edit().putBoolean(KEY_ASKED, value).apply() }
        }

    override fun claimStartAsk() = startAsked.compareAndSet(false, true)

    private companion object {
        const val PREFS = "alarm_health"
        const val KEY_ASKED = "notifications_asked"
        const val ZEN_MODE_SETTINGS = "android.settings.ZEN_MODE_SETTINGS"
    }
}

private fun <T> guard(fallback: T, read: () -> T): T = try {
    read()
} catch (e: RuntimeException) {
    Log.w(TAG, "cannot read or change the alarm volume", e)
    fallback
}

/** How Do Not Disturb treats alarms now. In priority mode the policy in force decides; Android 15 merges the modes' own. */
internal fun dndOf(notifications: NotificationManager): Dnd = when (notifications.currentInterruptionFilter) {
    NotificationManager.INTERRUPTION_FILTER_NONE -> Dnd.TOTAL_SILENCE
    NotificationManager.INTERRUPTION_FILTER_PRIORITY -> {
        val policy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            notifications.consolidatedNotificationPolicy
        } else {
            notifications.notificationPolicy
        }
        if (policy.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS == 0) Dnd.ALARMS_BLOCKED else Dnd.ALARMS_SOUND
    }
    else -> Dnd.ALARMS_SOUND
}

/**
 * The state from its reads. Each read that throws leaves its field healthy, so a phone that hides some state never
 * shows a warning it cannot back, and the list never fails to open for it.
 */
internal suspend fun readHealth(
    notificationsAllowed: () -> Boolean,
    ringChannelLowered: () -> Boolean,
    fullScreenAllowed: () -> Boolean,
    exactAlarmsAllowed: () -> Boolean,
    alarmVolumeZero: () -> Boolean,
    dnd: () -> Dnd,
    notScheduled: suspend () -> Int,
    homeApp: () -> Boolean,
    warn: (Exception) -> Unit = { Log.w(TAG, "cannot read part of the alarm health", it) },
): HealthState {
    val healthy = HealthState()

    fun <T> read(fallback: T, get: () -> T): T = try {
        get()
    } catch (e: RuntimeException) {
        warn(e)
        fallback
    }
    val notScheduledCount = try {
        notScheduled()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        warn(e)
        healthy.notScheduled
    }
    return HealthState(
        notificationsAllowed = read(healthy.notificationsAllowed, notificationsAllowed),
        ringChannelLowered = read(healthy.ringChannelLowered, ringChannelLowered),
        fullScreenAllowed = read(healthy.fullScreenAllowed, fullScreenAllowed),
        exactAlarmsAllowed = read(healthy.exactAlarmsAllowed, exactAlarmsAllowed),
        alarmVolumeZero = read(healthy.alarmVolumeZero, alarmVolumeZero),
        dnd = read(healthy.dnd, dnd),
        notScheduled = notScheduledCount,
        homeApp = read(healthy.homeApp, homeApp),
    )
}
