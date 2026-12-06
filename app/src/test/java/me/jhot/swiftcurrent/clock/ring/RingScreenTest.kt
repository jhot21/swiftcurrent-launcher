package me.jhot.swiftcurrent.clock.ring

import org.junit.Assert.assertEquals
import org.junit.Test

class RingScreenTest {
    private fun state(
        notifications: Boolean = true,
        fullScreen: Boolean = true,
        interactive: Boolean = false,
        locked: Boolean = true,
        shown: Boolean = false,
    ) = ScreenState(notifications, fullScreen, interactive, locked, shown)

    @Test
    fun withNotificationsAndFullScreen_theSystemShowsIt() {
        assertEquals(false, RingScreen.startsItself(state()))
        assertEquals(false, RingScreen.startsItself(state(interactive = true, locked = false)))
    }

    // The release blocker: after the update POST_NOTIFICATIONS is denied, so no notification, no heads-up, no screen.
    @Test
    fun withoutNotifications_itOpensItself_inUseOrNot() {
        assertEquals(true, RingScreen.startsItself(state(notifications = false)))
        assertEquals(true, RingScreen.startsItself(state(notifications = false, interactive = true, locked = false)))
    }

    // Without the full-screen permission the system shows a heads-up: enough while the phone is in use, nothing on a
    // dark or locked screen.
    @Test
    fun withoutFullScreen_itOpensItselfOnlyWhereTheSystemWouldHave() {
        assertEquals(true, RingScreen.startsItself(state(fullScreen = false)))
        assertEquals(true, RingScreen.startsItself(state(fullScreen = false, interactive = true, locked = true)))
        assertEquals(false, RingScreen.startsItself(state(fullScreen = false, interactive = true, locked = false)))
    }

    @Test
    fun aScreenAlreadyUp_isNotOpenedAgain() {
        assertEquals(false, RingScreen.startsItself(state(notifications = false, shown = true)))
    }
}
