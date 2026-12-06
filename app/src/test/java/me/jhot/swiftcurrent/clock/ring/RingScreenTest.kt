package me.jhot.swiftcurrent.clock.ring

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Robolectric for android.util.Log, which the failure path writes to.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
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

    private val broken: () -> Boolean = { throw SecurityException("no access") }

    private fun read(
        notifications: () -> Boolean = { true },
        fullScreen: () -> Boolean = { true },
        interactive: () -> Boolean = { true },
        locked: () -> Boolean = { false },
    ) = RingScreen.startsItself(RingScreen.read(false, notifications, fullScreen, interactive, locked))

    // Review 11a: each system read that fails must fall to the side that opens the screen, so a ring is never left
    // without one because a state could not be read. Each case is one where only that read decides.
    @Test
    fun unreadableState_opensTheScreen() {
        assertEquals(false, read())
        assertEquals(true, read(notifications = broken))
        assertEquals(true, read(fullScreen = broken, interactive = { false }))
        assertEquals(true, read(fullScreen = { false }, interactive = broken))
        assertEquals(true, read(fullScreen = { false }, locked = broken))
    }
}
