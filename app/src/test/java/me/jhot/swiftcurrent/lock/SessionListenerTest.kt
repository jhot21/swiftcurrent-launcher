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

    @Test
    fun navigate_tells_the_listener() {
        val session = LauncherSession()
        val l = RecordingListener()
        session.setListener(l)
        session.navigate(Screen.AppList)
        assertEquals(listOf("screen:AppList"), l.events)
    }

    @Test
    fun home_pressed_on_home_reports_search() {
        val session = LauncherSession()
        val l = RecordingListener()
        session.setListener(l)
        session.onHomePressed()
        assertEquals(listOf("screen:Search"), l.events)
    }

    @Test
    fun openSetup_reports_setup() {
        val session = LauncherSession()
        val l = RecordingListener()
        session.setListener(l)
        session.openSetup(SetupOrigin.FirstRun)
        assertEquals(listOf("screen:Setup"), l.events)
    }

    @Test
    fun a_quick_return_without_home_reports_the_list() {
        val session = LauncherSession()
        val l = RecordingListener()
        session.setListener(l)
        session.markListLaunch(0)
        session.onReturnedWithoutHome(1_000)
        assertEquals(listOf("screen:AppList"), l.events)
    }

    @Test
    fun screen_off_reports_home_then_the_token() {
        val session = LauncherSession()
        val l = RecordingListener()
        session.setListener(l)
        session.onScreenOff()
        assertEquals(listOf("screen:Home", "reset:1"), l.events)
    }
}
