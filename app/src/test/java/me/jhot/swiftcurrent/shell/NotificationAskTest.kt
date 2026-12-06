package me.jhot.swiftcurrent.shell

import android.content.Intent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** When the notification permission is asked for, and when the app's notification settings open instead. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationAskTest {
    private var granted = false
    private val permissions = FakePermissions()
    private val system = FakeAlarmSystem()
    private val opened = mutableListOf<Intent>()
    private val ask = NotificationAsk({ granted }, permissions, system) { opened += it }
    private val p = NotificationAsk.PERMISSION

    @Test
    fun afterSave_neverAsked_asks_andRemembersIt() {
        assertTrue(ask.afterSave())
        assertEquals(listOf(p), permissions.requests)
        assertTrue(system.notificationsAsked)
    }

    @Test
    fun afterSave_granted_asksNothing() {
        granted = true
        assertFalse(ask.afterSave())
        assertTrue(permissions.requests.isEmpty())
    }

    @Test
    fun afterSave_deniedOnce_systemStillExplains_asksAgain() {
        system.notificationsAsked = true
        permissions.rationale += p
        assertTrue(ask.afterSave())
    }

    @Test
    fun afterSave_dontAskAgain_neitherAsksNorOpensSettings() {
        system.notificationsAsked = true
        assertTrue(ask.deniedForGood())
        assertFalse(ask.afterSave())
        assertTrue(permissions.requests.isEmpty())
        assertTrue(opened.isEmpty())
    }

    @Test
    fun fix_whileTheDialogCanShow_asks() {
        ask.fix()
        assertEquals(listOf(p), permissions.requests)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun fix_dontAskAgain_opensTheAppNotificationSettings() {
        system.notificationsAsked = true
        ask.fix()
        assertTrue(permissions.requests.isEmpty())
        assertEquals(listOf("fix.APP_NOTIFICATIONS"), opened.map { it.action })
    }

    @Test
    fun fix_grantedButNotificationsOff_opensTheAppNotificationSettings() {
        // Granted, yet the warning shows: the app's notifications were switched off in settings.
        granted = true
        ask.fix()
        assertEquals(listOf("fix.APP_NOTIFICATIONS"), opened.map { it.action })
    }

    @Test
    fun atStart_withAnAlarmOn_asksOncePerProcess() = runBlocking {
        assertTrue(ask.atStart { true })
        // A second shell in the same process (the activity recreated, Home shown again) asks nothing.
        val again = NotificationAsk({ granted }, permissions, system) { opened += it }
        assertFalse(again.atStart { true })
        assertEquals(listOf(p), permissions.requests)
    }

    @Test
    fun atStart_noAlarmOn_asksNothing() = runBlocking {
        assertFalse(ask.atStart { false })
        assertTrue(permissions.requests.isEmpty())
    }

    @Test
    fun atStart_granted_asksNothing_andDoesNotReadTheAlarms() = runBlocking {
        granted = true
        assertFalse(ask.atStart { error("not read") })
    }

    @Test
    fun atStart_dontAskAgain_asksNothing() = runBlocking {
        system.notificationsAsked = true
        assertFalse(ask.atStart { true })
        assertTrue(permissions.requests.isEmpty())
    }

    @Test
    fun answers_areCounted() {
        ask.answered()
        ask.answered()
        assertEquals(2, ask.answers.value)
    }
}
