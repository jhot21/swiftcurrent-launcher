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

    private fun settingsOpened() = opened.map { it.action }

    @Test
    fun afterSave_asks() {
        assertTrue(ask.afterSave())
        assertEquals(listOf(p), permissions.requests)
    }

    @Test
    fun afterSave_granted_asksNothing() {
        granted = true
        assertFalse(ask.afterSave())
        assertTrue(permissions.requests.isEmpty())
    }

    @Test
    fun firstRefusal_rationaleAppears_stillAsksLater() {
        ask.afterSave()
        permissions.rationale += p
        ask.answered(false)
        assertFalse(ask.deniedForGood())
        assertTrue(ask.afterSave())
        assertTrue(settingsOpened().isEmpty())
    }

    @Test
    fun secondRefusal_rationaleGone_isDontAskAgain_soSaveAndStartStayQuiet() = runBlocking {
        permissions.rationale += p
        ask.afterSave()
        permissions.rationale -= p
        ask.answered(false)
        assertTrue(ask.deniedForGood())
        assertTrue(system.notificationsBlocked)
        permissions.requests.clear()
        assertFalse(ask.afterSave())
        assertFalse(ask.atStart { true })
        assertTrue(permissions.requests.isEmpty())
        // Not from a tap: nothing opens on its own.
        assertTrue(settingsOpened().isEmpty())
    }

    /** Seen on the emulator: Home over the dialog closes it with no choice, and that is not "don't ask again". */
    @Test
    fun dialogClosedWithoutAChoice_isNotDontAskAgain() {
        ask.afterSave()
        ask.answered(false)
        assertFalse(ask.deniedForGood())
        assertTrue(ask.afterSave())
    }

    @Test
    fun fix_whileTheDialogCanShow_asks() {
        ask.fix()
        assertEquals(listOf(p), permissions.requests)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun fix_deniedWithNoDialogShown_opensTheAppNotificationSettings() {
        // An earlier "don't ask again" this app never saw: the system denies at once, without a rationale either side.
        ask.fix()
        ask.answered(false)
        assertEquals(listOf("fix.APP_NOTIFICATIONS"), settingsOpened())
    }

    @Test
    fun fix_firstRefusal_opensNothing() {
        ask.fix()
        permissions.rationale += p
        ask.answered(false)
        assertTrue(opened.isEmpty())
    }

    /** Seen on the emulator: "Don't allow" a second time, from the warning, must not open settings over the answer. */
    @Test
    fun fix_secondRefusal_opensNothing_butIsRemembered() {
        permissions.rationale += p
        ask.fix()
        permissions.rationale -= p
        ask.answered(false)
        assertTrue(opened.isEmpty())
        assertTrue(ask.deniedForGood())
    }

    @Test
    fun fix_dontAskAgainKnown_opensTheAppNotificationSettings() {
        system.notificationsBlocked = true
        ask.fix()
        assertTrue(permissions.requests.isEmpty())
        assertEquals(listOf("fix.APP_NOTIFICATIONS"), settingsOpened())
    }

    @Test
    fun fix_grantedButNotificationsOff_opensTheAppNotificationSettings() {
        // Granted, yet the warning shows: the app's notifications were switched off in settings.
        granted = true
        ask.fix()
        assertEquals(listOf("fix.APP_NOTIFICATIONS"), settingsOpened())
    }

    @Test
    fun allowedLater_clearsDontAskAgain() {
        system.notificationsBlocked = true
        ask.answered(true)
        assertFalse(system.notificationsBlocked)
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
    fun answers_areCounted() {
        ask.answered(true)
        ask.answered(false)
        assertEquals(2, ask.answers.value)
    }
}
