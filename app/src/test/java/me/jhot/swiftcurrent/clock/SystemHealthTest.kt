package me.jhot.swiftcurrent.clock

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.clock.ring.RingNotifications
import me.jhot.swiftcurrent.clock.store.AlarmStore
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Instant
import java.time.LocalTime

/** The reader over Robolectric's system services: each problem is read from the state that causes it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SystemHealthTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(app, ClockDatabase::class.java).allowMainThreadQueries().build()
    private var rows: List<Pair<Alarm, Occurrence?>> = emptyList()
    private val store: AlarmStore = object : AlarmStore by RoomAlarmStore(db) {
        override suspend fun readAll() = rows
    }
    private val system = AndroidAlarmSystem(app, store, Dispatchers.Unconfined)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val audio = app.getSystemService(AudioManager::class.java)

    private fun read() = runBlocking { system.health() }

    @Before
    fun healthy() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_HOME)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @Test
    fun healthy_readsHealthy() {
        val state = read()
        // Full-screen intent is not something Robolectric models; whatever it says, the rest is healthy.
        assertEquals(HealthState(fullScreenAllowed = state.fullScreenAllowed), state)
    }

    @Test
    fun notificationPermissionDenied() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(read().notificationsAllowed)
    }

    @Test
    fun appNotificationsOff() {
        shadowOf(notifications).setNotificationsEnabled(false)
        assertFalse(read().notificationsAllowed)
    }

    @Test
    fun ringChannelTurnedDown() {
        notifications.createNotificationChannel(NotificationChannel(RingNotifications.CHANNEL_RINGING, "Ringing", NotificationManager.IMPORTANCE_DEFAULT))
        assertTrue(read().ringChannelLowered)
    }

    @Test
    fun ringChannelHigh_orNotMadeYet_isFine() {
        assertFalse(read().ringChannelLowered)
        notifications.createNotificationChannel(NotificationChannel(RingNotifications.CHANNEL_RINGING, "Ringing", NotificationManager.IMPORTANCE_HIGH))
        assertFalse(read().ringChannelLowered)
    }

    @Test
    fun exactAlarmsDenied() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertFalse(read().exactAlarmsAllowed)
    }

    @Test
    fun alarmVolumeZero() {
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        assertTrue(read().alarmVolumeZero)
    }

    @Test
    fun dndTotalSilence() {
        shadowOf(notifications).setNotificationPolicyAccessGranted(true)
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        assertEquals(Dnd.TOTAL_SILENCE, read().dnd)
    }

    @Test
    fun dndPriority_alarmsOff_blocks_alarmsOn_sounds() {
        shadowOf(notifications).setNotificationPolicyAccessGranted(true)
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        notifications.notificationPolicy = NotificationManager.Policy(0, 0, 0)
        assertEquals(Dnd.ALARMS_BLOCKED, read().dnd)
        notifications.notificationPolicy = NotificationManager.Policy(NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS, 0, 0)
        assertEquals(Dnd.ALARMS_SOUND, read().dnd)
    }

    @Test
    fun dndAlarmsOnly_sounds() {
        shadowOf(notifications).setNotificationPolicyAccessGranted(true)
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        assertEquals(Dnd.ALARMS_SOUND, read().dnd)
    }

    @Test
    fun notScheduled_countsEnabledAlarmsOnly() {
        val at = Instant.parse("2026-12-07T17:00:00Z")
        fun row(id: Long, enabled: Boolean, phase: Phase) =
            Alarm(id, Rule.Weekly(LocalTime.of(7, 0), setOf(java.time.DayOfWeek.MONDAY)), "", enabled) to Occurrence(id, 0, at, phase, at)
        rows = listOf(row(1, true, Phase.NOT_SCHEDULED), row(2, false, Phase.NOT_SCHEDULED), row(3, true, Phase.WAITING))
        assertEquals(1, read().notScheduled)
    }

    @Test
    fun notHomeApp() {
        shadowOf(app.getSystemService(RoleManager::class.java)).removeHeldRole(RoleManager.ROLE_HOME)
        assertFalse(read().homeApp)
    }

    @Test
    fun everyReadFailing_isHealthy_andWarnsEach() {
        var warnings = 0
        val state = runBlocking {
            readHealth(
                notificationsAllowed = { error("x") },
                ringChannelLowered = { error("x") },
                fullScreenAllowed = { error("x") },
                exactAlarmsAllowed = { error("x") },
                alarmVolumeZero = { error("x") },
                dnd = { error("x") },
                notScheduled = { throw java.io.IOException("db") },
                homeApp = { error("x") },
                warn = { warnings++ },
            )
        }
        assertEquals(HealthState(), state)
        assertEquals(8, warnings)
    }

    @Test
    fun storeFailing_leavesTheRestRead() {
        val failing = AndroidAlarmSystem(
            app,
            object : AlarmStore by store {
                override suspend fun readAll(): List<Pair<Alarm, Occurrence?>> = throw IllegalStateException("locked")
            },
            Dispatchers.Unconfined,
        )
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        val state = runBlocking { failing.health() }
        assertEquals(0, state.notScheduled)
        assertTrue(state.alarmVolumeZero)
    }

    // The fix pages: each problem's own page where the phone has it, else the next candidate, else the app's details.

    private fun register(action: String, data: String? = null) {
        val component = ComponentName("com.android.settings", "Settings\$${action.substringAfterLast('.')}")
        val pm = shadowOf(app.packageManager)
        pm.addActivityIfNotPresent(component)
        pm.addIntentFilterForActivity(
            component,
            IntentFilter(action).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                if (data != null) addDataScheme(data)
            },
        )
    }

    private val pkg get() = app.packageName

    @Test
    fun fix_appNotifications() {
        register(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        val intent = system.fixIntent(FixPage.APP_NOTIFICATIONS)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intent.action)
        assertEquals(pkg, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test
    fun fix_ringChannel_orAppNotificationsWithoutAChannelPage() {
        register(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, system.fixIntent(FixPage.RING_CHANNEL).action)
        register(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        val intent = system.fixIntent(FixPage.RING_CHANNEL)
        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, intent.action)
        assertEquals(pkg, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
        assertEquals(RingNotifications.CHANNEL_RINGING, intent.getStringExtra(Settings.EXTRA_CHANNEL_ID))
    }

    @Test
    fun fix_fullScreen() {
        register(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package")
        val intent = system.fixIntent(FixPage.FULL_SCREEN)
        assertEquals(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, intent.action)
        assertEquals("package:$pkg", intent.dataString)
    }

    @Test
    fun fix_exactAlarms() {
        register(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package")
        val intent = system.fixIntent(FixPage.EXACT_ALARMS)
        assertEquals(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, intent.action)
        assertEquals("package:$pkg", intent.dataString)
    }

    @Test
    fun fix_sound() {
        register(Settings.ACTION_SOUND_SETTINGS)
        assertEquals(Settings.ACTION_SOUND_SETTINGS, system.fixIntent(FixPage.SOUND).action)
    }

    @Test
    fun fix_dnd_orSoundWithoutADndPage() {
        register(Settings.ACTION_SOUND_SETTINGS)
        assertEquals(Settings.ACTION_SOUND_SETTINGS, system.fixIntent(FixPage.DND).action)
        register("android.settings.ZEN_MODE_SETTINGS")
        assertEquals("android.settings.ZEN_MODE_SETTINGS", system.fixIntent(FixPage.DND).action)
    }

    @Test
    fun fix_homeApp() {
        register(Settings.ACTION_HOME_SETTINGS)
        assertEquals(Settings.ACTION_HOME_SETTINGS, system.fixIntent(FixPage.HOME_APP).action)
    }

    @Test
    fun fix_nothingOpens_fallsBackToAppDetails_inANewTask() {
        for (page in FixPage.entries) {
            val intent = system.fixIntent(page)
            assertEquals(page.name, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
            assertEquals("package:$pkg", intent.dataString)
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        }
    }

    @Test
    fun notificationsBlocked_isKept() {
        assertFalse(system.notificationsBlocked)
        system.notificationsBlocked = true
        assertTrue(AndroidAlarmSystem(app, store).notificationsBlocked)
    }

    @Test
    fun startAsk_claimedOncePerProcess() {
        assertTrue(system.claimStartAsk())
        assertFalse(system.claimStartAsk())
    }

    @Test
    fun volume_readsAndSetsTheAlarmStream() {
        system.volume.set(3)
        assertEquals(3, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        assertEquals(3, system.volume.get())
        assertEquals(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), system.volume.max)
    }
}
