package me.jhot.swiftcurrent.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionListenerTest {
    private class RecordingListener : SessionListener {
        val events = mutableListOf<String>()

        override fun screenChanged(screen: Screen) {
            events += "screen:$screen"
        }

        override fun resetTokenChanged(token: Int) {
            events += "reset:$token"
        }
    }

    @Test
    fun screen_off_tells_the_listener_the_new_token() {
        val session = LauncherSession()
        val l = RecordingListener()
        session.setListener(l)
        session.onScreenOff()
        assertTrue(l.events.contains("reset:1"))
    }

    @Test
    fun a_cleared_listener_hears_nothing() {
        val session = LauncherSession()
        val l = RecordingListener()
        session.setListener(l)
        session.clearListener(l)
        session.onScreenOff()
        assertEquals(emptyList<String>(), l.events)
    }

    @Test
    fun clearing_another_listener_keeps_the_current_one() {
        val session = LauncherSession()
        val l = RecordingListener()
        val other = RecordingListener()
        session.setListener(l)
        session.clearListener(other)
        session.onScreenOff()
        assertTrue(l.events.contains("reset:1"))
    }
}
