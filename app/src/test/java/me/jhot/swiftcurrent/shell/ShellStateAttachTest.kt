package me.jhot.swiftcurrent.shell

import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.lock.LauncherSession
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ShellStateAttachTest {
    private val session = LauncherSession()
    private val state = ShellState()

    private fun sheetAfterScreenOff(): Overlay {
        state.openActionSheet(Entry("a/.M", Target.App("a/.M")))
        session.onScreenOff()
        return state.overlay.value
    }

    /** A replacement activity attaches before the old one is destroyed. */
    @Test
    fun an_earlier_holder_letting_go_late_leaves_the_state_attached() {
        val old = state.attach(session)
        state.attach(session)
        state.detach(session, old)
        assertEquals(Overlay.None, sheetAfterScreenOff())
    }

    @Test
    fun the_latest_holder_letting_go_detaches() {
        state.detach(session, state.attach(session))
        state.openActionSheet(Entry("a/.M", Target.App("a/.M")))
        val open = state.overlay.value
        session.onScreenOff()
        assertEquals(open, state.overlay.value)
    }
}
