package me.jhot.swiftcurrent.shell

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.clock.events.EventTiming
import me.jhot.swiftcurrent.clock.ui.AlarmDraft
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.lock.LauncherSession
import me.jhot.swiftcurrent.lock.Screen
import me.jhot.swiftcurrent.lock.SessionListener
import me.jhot.swiftcurrent.ui.settings.SettingsNav
import me.jhot.swiftcurrent.ui.settings.SettingsRoute

sealed interface Overlay {
    data object None : Overlay

    /**
     * [anchor]: the bounds of the item it came from, in root coordinates, so the sheet can line its
     * first line up with it. [below] is the pop-up this one was opened over, if any: closing this one returns to it.
     */
    data class Popup(val entry: Entry, val anchor: Rect? = null, val below: Popup? = null) : Overlay

    /** [fromList]: opened from the app list, where the sheet offers add/remove favorite instead of editing them all. */
    data class ActionSheet(val entry: Entry, val fromList: Boolean = false) : Overlay

    /** The rename sheet for a Home item; the editor shows its own for its rows. */
    data class Rename(val entry: Entry) : Overlay

    /** [below]: the pop-up it was opened from, which closing gives back. */
    data class ChangeIcon(val entry: Entry, val below: Popup? = null) : Overlay
    data object Agenda : Overlay

    /** The forecast sheet, opened from the weather beside the clock. */
    data object Weather : Overlay

    /** The choice and confirmation for hiding an agenda event for good. */
    data class EventHide(val event: AgendaEvent) : Overlay

    /**
     * The alarm sheet for an agenda event: a new alarm, or a change to the one with id [editing]. [initial] is that
     * alarm's timing as it was tapped, so the form is not reset if it rings, moves or is deleted while the sheet is up.
     */
    data class EventAlarm(val event: AgendaEvent, val editing: Long? = null, val initial: EventTiming? = null) : Overlay

    /**
     * The alarm list. [editId] opens a stored alarm's editor over it; [draft] the editor for a new alarm another app
     * asked for, which nothing saves until the owner taps Save.
     */
    data class Alarms(val editId: Long? = null, val draft: AlarmDraft? = null) : Overlay
}

/** What the editor screen is editing; held by the shell while [me.jhot.swiftcurrent.lock.Screen.Editor] shows. */
sealed interface EditorTarget {
    data object Favorites : EditorTarget
    data class Popup(val entryId: String) : EditorTarget
}

/**
 * Overlay and message state of the shell, pure so it is testable without Compose. Which screen is
 * showing lives in the session, not here. At most one overlay is open: opening another replaces
 * it, except that a pop-up opened over a pop-up stacks on it (see [Overlay.Popup.below]).
 */
class ShellState : SessionListener {
    private val _overlay = MutableStateFlow<Overlay>(Overlay.None)
    val overlay: StateFlow<Overlay> = _overlay.asStateFlow()

    private val _message = MutableStateFlow<ShellMessage?>(null)
    val message: StateFlow<ShellMessage?> = _message.asStateFlow()

    // Bumped on every post so the same message shown twice restarts its auto-dismiss timer.
    private val _messageSerial = MutableStateFlow(0)
    val messageSerial: StateFlow<Int> = _messageSerial.asStateFlow()

    private val _editorTarget = MutableStateFlow<EditorTarget?>(null)
    val editorTarget: StateFlow<EditorTarget?> = _editorTarget.asStateFlow()

    // Kept here, not in composition, so an activity recreation does not drop the owner's place in Settings.
    private var settingsNav by mutableStateOf(SettingsNav(SettingsRoute.Root, exitAtStart = false))
    private var settingsFromSearch = false
    private var settingsFromAlarms = false

    /**
     * Where Settings opens next: its front page from the app list, a deeper page when something sends the owner there.
     * With [fromAlarms], opened from the alarm list's menu, Back from that first page returns to the list.
     */
    fun openSettings(start: SettingsRoute, fromSearch: Boolean = false, fromAlarms: Boolean = false) {
        settingsFromSearch = fromSearch
        settingsFromAlarms = fromAlarms
        settingsNav = SettingsNav(start, exitAtStart = fromSearch || fromAlarms)
        appearanceScroll = LazyListState()
    }

    /** Where leaving Settings goes when it was not opened from the alarm list: Home if from search, else the app list. */
    fun settingsExit(): Screen = if (settingsFromSearch) Screen.Home else Screen.AppList

    /** Leaves Settings by Back: to the alarm list it was opened from, else to [settingsExit]. */
    fun leaveSettings(session: LauncherSession) {
        if (settingsFromAlarms) requestAlarms(session) else session.navigate(settingsExit())
    }

    /** The page stack of the Settings visit in progress. */
    fun settingsNav(): SettingsNav = settingsNav

    /**
     * How far the Appearance page is scrolled. Kept here because choosing the wallpaper replaces the activity, and the
     * page must not jump to the top just as its sliders appear.
     */
    var appearanceScroll = LazyListState()
        private set

    /** Bumped on each visit from Home so the app list starts at the top; a recreation does not bump it. */
    var listVisit by mutableIntStateOf(0)
        private set

    fun nextListVisit() {
        listVisit++
    }

    fun openEditor(target: EditorTarget) {
        _overlay.value = Overlay.None
        _editorTarget.value = target
    }

    fun closeEditor() {
        _editorTarget.value = null
    }

    fun openPopup(entry: Entry, anchor: Rect? = null) {
        _overlay.value = Overlay.Popup(entry, anchor, below = _overlay.value as? Overlay.Popup)
    }

    fun openActionSheet(entry: Entry, fromList: Boolean = false) {
        _overlay.value = Overlay.ActionSheet(entry, fromList)
    }

    fun openRename(entry: Entry) {
        _overlay.value = Overlay.Rename(entry)
    }

    fun openChangeIcon(entry: Entry) {
        _overlay.value = Overlay.ChangeIcon(entry, below = _overlay.value as? Overlay.Popup)
    }

    fun openWeather() {
        _overlay.value = Overlay.Weather
    }

    fun openAgenda() {
        _overlay.value = Overlay.Agenda
    }

    fun openEventHide(event: AgendaEvent) {
        _overlay.value = Overlay.EventHide(event)
    }

    fun openEventAlarm(event: AgendaEvent, editing: Long? = null, initial: EventTiming? = null) {
        _overlay.value = Overlay.EventAlarm(event, editing, initial)
    }

    fun openAlarms(editId: Long? = null, draft: AlarmDraft? = null) {
        _overlay.value = Overlay.Alarms(editId, draft)
    }

    // An alarm list asked for from outside the shell, waiting for Home to show.
    private var pendingAlarms: Overlay.Alarms? = null

    /**
     * The alarm list, asked for by another app (`SHOW_ALARMS`, or `SET_ALARM` for the owner to confirm, as [draft]) or
     * by [leaveSettings]. It opens over Home: at once if Home is already showing, else as soon as the shell shows Home,
     * so the change of screen does not close it again.
     */
    fun requestAlarms(session: LauncherSession, draft: AlarmDraft? = null) {
        session.clearListReturn()
        session.navigate(Screen.Home)
        if (lastScreen == Screen.Home) {
            pendingAlarms = null
            openAlarms(draft = draft)
        } else {
            pendingAlarms = Overlay.Alarms(draft = draft)
        }
    }

    fun dismissOverlay() {
        _overlay.value = Overlay.None
    }

    /** Closes only the top pop-up of a stack, returning to the one beneath; anything else closes outright. */
    fun dismissTop() {
        _overlay.value = when (val top = _overlay.value) {
            is Overlay.Popup -> top.below
            is Overlay.ChangeIcon -> top.below
            else -> null
        } ?: Overlay.None
    }

    /**
     * A Home press with something open on top only closes it; otherwise it is the session's rule
     * (Home opens search, anywhere else returns Home). Without this, search would open under the overlay.
     */
    fun onHomePressed(session: LauncherSession) {
        if (_overlay.value != Overlay.None) dismissOverlay() else session.onHomePressed()
    }

    private var lastScreen: Screen? = null

    private var attaches = 0

    /** Returns what [detach] needs: a new activity can attach before the one it replaces has let go. */
    fun attach(session: LauncherSession): Int {
        attaches++
        session.setListener(this)
        screenChanged(session.screen.value)
        resetTokenChanged(session.resetToken.value)
        return attaches
    }

    /** Only the latest attach can be undone; an earlier holder letting go late changes nothing. */
    fun detach(session: LauncherSession, attached: Int) {
        if (attached == attaches) session.clearListener(this)
    }

    /** Overlays render above every screen, so one must never outlive a change of screen. */
    override fun screenChanged(screen: Screen) {
        if (screen != lastScreen) {
            lastScreen = screen
            dismissOverlay()
        }
        if (screen == Screen.Home) {
            pendingAlarms?.let { _overlay.value = it }
            pendingAlarms = null
        }
    }

    private var lastResetToken: Int? = null

    /** A screen lock discards everything transient: overlays, the message and a pending editor. Seen once per token. */
    override fun resetTokenChanged(token: Int) {
        val previous = lastResetToken
        lastResetToken = token
        if (previous != null && previous != token) {
            _overlay.value = Overlay.None
            pendingAlarms = null
            _message.value = null
            _editorTarget.value = null
            settingsFromAlarms = false
            settingsNav = SettingsNav(SettingsRoute.Root, exitAtStart = settingsFromSearch)
            listVisit = 0
        }
    }

    fun showMessage(message: ShellMessage) {
        _message.value = message
        _messageSerial.value += 1
    }

    fun dismissMessage() {
        _message.value = null
    }

    companion object {
        /** Home gestures run only on Home with nothing on top, so a swipe never reaches a covered screen. */
        fun gesturesEnabled(screen: Screen, overlay: Overlay): Boolean =
            screen == Screen.Home && overlay == Overlay.None
    }
}
