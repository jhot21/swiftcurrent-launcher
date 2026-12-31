package me.jhot.swiftcurrent.shell

import androidx.compose.runtime.snapshots.Snapshot
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.clock.events.EventTiming
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.lock.LauncherSession
import me.jhot.swiftcurrent.lock.Screen
import me.jhot.swiftcurrent.ui.settings.SettingsRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellStateTest {
    private val a = Entry("a", Target.App("pkg.a/.Main"))
    private val b = Entry("b", Target.Folder)

    @Test
    fun the_list_visit_can_be_observed_by_composition() {
        val s = ShellState()
        val read = mutableListOf<Any>()
        Snapshot.observe(readObserver = { read += it }) { s.listVisit }
        assertEquals(1, read.size)
        s.nextListVisit()
        assertEquals(1, s.listVisit)
    }

    @Test
    fun starts_with_no_overlay_and_no_message() {
        val s = ShellState()
        assertEquals(Overlay.None, s.overlay.value)
        assertEquals(null, s.message.value)
    }

    @Test
    fun opening_an_overlay_replaces_the_previous_one() {
        val s = ShellState()
        s.openPopup(a)
        assertEquals(Overlay.Popup(a), s.overlay.value)
        s.openActionSheet(a)
        assertEquals(Overlay.ActionSheet(a), s.overlay.value)
        s.dismissOverlay()
        assertEquals(Overlay.None, s.overlay.value)
    }

    @Test
    fun the_icon_picker_opened_from_a_popup_gives_the_popup_back() {
        val s = ShellState()
        s.openPopup(a)
        s.openChangeIcon(a)
        s.dismissTop()
        assertEquals(Overlay.Popup(a), s.overlay.value)
    }

    @Test
    fun a_popup_opened_over_a_popup_stacks_and_closing_returns_to_the_one_beneath() {
        val s = ShellState()
        s.openPopup(a)
        s.openPopup(b)
        assertEquals(Overlay.Popup(b, below = Overlay.Popup(a)), s.overlay.value)
        s.dismissTop()
        assertEquals(Overlay.Popup(a), s.overlay.value)
        s.dismissTop()
        assertEquals(Overlay.None, s.overlay.value)
    }

    @Test
    fun dismissing_the_overlay_closes_a_whole_stack() {
        val s = ShellState()
        s.openPopup(a)
        s.openPopup(b)
        s.dismissOverlay()
        assertEquals(Overlay.None, s.overlay.value)
    }

    @Test
    fun a_popup_does_not_stack_on_a_sheet() {
        val s = ShellState()
        s.openActionSheet(a)
        s.openPopup(b)
        assertEquals(Overlay.Popup(b), s.overlay.value)
        s.openActionSheet(a)
        s.dismissTop()
        assertEquals(Overlay.None, s.overlay.value)
    }

    @Test
    fun gestures_run_only_on_home_with_no_overlay() {
        val s = ShellState()
        fun enabled(screen: Screen) = ShellState.gesturesEnabled(screen, s.overlay.value)
        assertTrue(enabled(Screen.Home))
        for (screen in listOf(Screen.AppList, Screen.Search, Screen.Settings)) assertFalse(enabled(screen))
        s.openPopup(a)
        assertFalse(enabled(Screen.Home))
        s.dismissOverlay()
        s.openActionSheet(a)
        assertFalse(enabled(Screen.Home))
        s.dismissOverlay()
        assertTrue(enabled(Screen.Home))
    }

    @Test
    fun a_message_stays_until_dismissed_and_reposting_bumps_the_serial() {
        val s = ShellState()
        s.showMessage(ShellMessage.LockNeedsService)
        val first = s.messageSerial.value
        assertEquals(ShellMessage.LockNeedsService, s.message.value)
        s.showMessage(ShellMessage.LockNeedsService)
        assertTrue(s.messageSerial.value > first)
        s.dismissMessage()
        assertEquals(null, s.message.value)
    }

    @Test
    fun overlays_and_messages_are_independent() {
        val s = ShellState()
        s.openPopup(a)
        s.showMessage(ShellMessage.Error("x"))
        s.dismissOverlay()
        assertEquals(ShellMessage.Error("x"), s.message.value)
        s.openPopup(a)
        s.dismissMessage()
        assertEquals(Overlay.Popup(a), s.overlay.value)
    }

    @Test
    fun home_press_with_a_sheet_open_only_closes_the_sheet() {
        val s = ShellState()
        val session = LauncherSession()
        s.openActionSheet(a)
        s.onHomePressed(session)
        assertEquals(Overlay.None, s.overlay.value)
        assertEquals(Screen.Home, session.screen.value)
    }

    @Test
    fun home_press_with_a_popup_open_only_closes_the_popup() {
        val s = ShellState()
        val session = LauncherSession()
        s.openPopup(a)
        s.onHomePressed(session)
        assertEquals(Overlay.None, s.overlay.value)
        assertEquals(Screen.Home, session.screen.value)
    }

    @Test
    fun home_press_with_the_agenda_open_only_closes_it() {
        val s = ShellState()
        val session = LauncherSession()
        s.openAgenda()
        s.onHomePressed(session)
        assertEquals(Overlay.None, s.overlay.value)
        assertEquals(Screen.Home, session.screen.value)
    }

    @Test
    fun the_alarm_sheets_replace_the_agenda_and_returning_shows_it_again() {
        val start = java.time.Instant.parse("2026-11-08T11:30:00Z")
        val event = AgendaEvent("Standup", start, start.plusSeconds(1800), false, null, 0x2E7D32, 1, eventId = 21)
        val s = ShellState()

        s.openAgenda()
        s.openEventAlarm(event)
        assertEquals(Overlay.EventAlarm(event), s.overlay.value)
        s.openEventAlarm(event, 4, EventTiming.BeforeStart(15))
        assertEquals(Overlay.EventAlarm(event, 4, EventTiming.BeforeStart(15)), s.overlay.value)
        s.openAgenda()
        assertEquals(Overlay.Agenda, s.overlay.value)
    }

    @Test
    fun hiding_an_event_opens_its_own_overlay() {
        val start = java.time.Instant.parse("2026-11-08T11:30:00Z")
        val event = AgendaEvent("Standup", start, start.plusSeconds(1800), false, null, 0x2E7D32, 1, eventId = 21)
        val s = ShellState()

        s.openAgenda()
        s.openEventHide(event)
        assertEquals(Overlay.EventHide(event), s.overlay.value)
    }

    @Test
    fun home_press_with_nothing_open_still_opens_search_from_home() {
        val s = ShellState()
        val session = LauncherSession()
        s.onHomePressed(session)
        assertEquals(Screen.Search, session.screen.value)
    }

    @Test
    fun an_overlay_never_survives_a_screen_change() {
        val s = ShellState()
        s.screenChanged(Screen.Home)
        s.openActionSheet(a)
        s.screenChanged(Screen.Home)
        assertEquals("the same screen again is not a change", Overlay.ActionSheet(a), s.overlay.value)
        s.screenChanged(Screen.AppList)
        assertEquals(Overlay.None, s.overlay.value)
    }

    @Test
    fun alarms_askedForOnHome_openAtOnce() {
        val s = ShellState()
        val session = LauncherSession()
        s.screenChanged(Screen.Home)
        s.requestAlarms(session)
        assertEquals(Overlay.Alarms(), s.overlay.value)
    }

    // Another app's SHOW_ALARMS while the app list shows: the shell returns Home, and that change must not close it.
    @Test
    fun alarms_askedForElsewhere_openOnceHomeShows() {
        val s = ShellState()
        val session = LauncherSession()
        session.navigate(Screen.AppList)
        s.screenChanged(Screen.AppList)
        val draft = me.jhot.swiftcurrent.clock.ui.AlarmDraft(time = java.time.LocalTime.of(7, 0))
        s.requestAlarms(session, draft)

        assertEquals(Screen.Home, session.screen.value)
        s.screenChanged(Screen.Home)
        assertEquals(Overlay.Alarms(draft = draft), s.overlay.value)
        s.dismissOverlay()
        s.screenChanged(Screen.Home)
        assertEquals("opened once", Overlay.None, s.overlay.value)
    }

    @Test
    fun settings_nav_is_one_object_until_settings_is_opened_again() {
        val s = ShellState()
        val first = s.settingsNav()
        assertSame(first, s.settingsNav())
        s.openSettings(SettingsRoute.HiddenApps)
        assertNotSame(first, s.settingsNav())
        assertEquals(SettingsRoute.HiddenApps, s.settingsNav().current.value)
    }

    @Test
    fun a_lock_gives_settings_a_fresh_nav_at_the_front_page() {
        val s = ShellState()
        s.resetTokenChanged(0)
        s.openSettings(SettingsRoute.HiddenApps)
        val before = s.settingsNav()
        s.resetTokenChanged(1)
        assertNotSame(before, s.settingsNav())
        assertEquals(SettingsRoute.Root, s.settingsNav().current.value)
    }

    @Test
    fun attach_syncs_a_lock_that_happened_while_nothing_was_attached() {
        val s = ShellState()
        val session = LauncherSession()
        val attached = s.attach(session)
        s.openActionSheet(a)
        s.detach(session, attached)
        session.onScreenOff()
        s.attach(session)
        assertEquals(Overlay.None, s.overlay.value)
    }

    @Test
    fun the_first_token_seen_clears_nothing() {
        val s = ShellState()
        s.screenChanged(Screen.Home)
        s.openActionSheet(a)
        s.attach(LauncherSession())
        assertEquals(Overlay.ActionSheet(a), s.overlay.value)
    }

    @Test
    fun an_overlay_closes_in_the_same_call_that_changes_the_screen() {
        val s = ShellState()
        val session = LauncherSession()
        s.attach(session)
        s.openActionSheet(a)
        session.navigate(Screen.AppList)
        assertEquals(Overlay.None, s.overlay.value)
    }

    @Test
    fun alarms_asked_for_from_the_app_list_open_and_stay_open() {
        val s = ShellState()
        val session = LauncherSession()
        s.attach(session)
        session.navigate(Screen.AppList)
        val draft = me.jhot.swiftcurrent.clock.ui.AlarmDraft(time = java.time.LocalTime.of(7, 0))
        s.requestAlarms(session, draft)
        assertEquals(Overlay.Alarms(draft = draft), s.overlay.value)
        s.dismissOverlay()
        session.navigate(Screen.Home)
        assertEquals(Overlay.None, s.overlay.value)
    }

    @Test
    fun alarms_asked_for_before_any_shell_open_when_it_attaches() {
        val s = ShellState()
        val session = LauncherSession()
        s.requestAlarms(session)
        assertEquals(Overlay.None, s.overlay.value)
        s.attach(session)
        assertEquals(Overlay.Alarms(), s.overlay.value)
    }

    @Test
    fun settings_from_the_alarm_list_leaves_at_its_first_page_back_to_the_list() {
        val s = ShellState()
        val session = LauncherSession()
        s.attach(session)
        s.openSettings(SettingsRoute.Alarms, fromAlarms = true)
        session.navigate(Screen.Settings)
        assertFalse(s.settingsNav().back())
        s.leaveSettings(session)
        assertEquals(Screen.Home, session.screen.value)
        assertEquals(Overlay.Alarms(), s.overlay.value)
    }

    @Test
    fun a_lock_drops_the_return_to_the_alarm_list() {
        val s = ShellState()
        val session = LauncherSession()
        s.attach(session)
        s.openSettings(SettingsRoute.Alarms, fromAlarms = true)
        session.navigate(Screen.Settings)
        s.resetTokenChanged(session.resetToken.value + 1)
        s.leaveSettings(session)
        assertEquals(Screen.AppList, session.screen.value)
        assertEquals(Overlay.None, s.overlay.value)
    }

    @Test
    fun a_later_settings_visit_has_no_leftover_return_to_the_alarm_list() {
        val s = ShellState()
        val session = LauncherSession()
        s.attach(session)
        s.openSettings(SettingsRoute.Alarms, fromAlarms = true)
        session.navigate(Screen.Settings)
        // SHOW_ALARMS while on the page: the list opens without the page having been left by Back.
        s.requestAlarms(session)
        assertEquals(Overlay.Alarms(), s.overlay.value)
        s.openSettings(SettingsRoute.Root)
        session.navigate(Screen.Settings)
        s.leaveSettings(session)
        assertEquals(Screen.AppList, session.screen.value)
        assertEquals(Overlay.None, s.overlay.value)
    }
}
