package me.jhot.swiftcurrent.shell

import android.content.Intent
import kotlinx.coroutines.flow.StateFlow
import me.jhot.swiftcurrent.agenda.CalendarRepository
import me.jhot.swiftcurrent.catalog.AppCatalog
import me.jhot.swiftcurrent.catalog.RoomUsageStore
import me.jhot.swiftcurrent.clock.api.AlarmApi
import me.jhot.swiftcurrent.clock.events.EventAlarms
import me.jhot.swiftcurrent.clock.ui.AlarmsPresenter
import me.jhot.swiftcurrent.context.BluetoothDevices
import me.jhot.swiftcurrent.context.MeldModes
import me.jhot.swiftcurrent.context.NoBluetoothDevices
import me.jhot.swiftcurrent.context.NoContextState
import me.jhot.swiftcurrent.context.NoMeldModes
import me.jhot.swiftcurrent.context.NoSeenNetworks
import me.jhot.swiftcurrent.context.NoWifiNetworks
import me.jhot.swiftcurrent.context.SeenNetworks
import me.jhot.swiftcurrent.context.WifiNetworks
import me.jhot.swiftcurrent.core.ContextState
import me.jhot.swiftcurrent.core.LauncherStore
import me.jhot.swiftcurrent.lock.LauncherSession
import me.jhot.swiftcurrent.lock.LockController
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.search.SuggestionClient
import me.jhot.swiftcurrent.search.sources.AppLauncher
import me.jhot.swiftcurrent.search.sources.ContactReader
import me.jhot.swiftcurrent.shortcuts.CreatorDiscovery
import me.jhot.swiftcurrent.shortcuts.ShortcutProvider
import me.jhot.swiftcurrent.shortcuts.UserShortcuts
import me.jhot.swiftcurrent.ui.design.RowIconSource
import me.jhot.swiftcurrent.ui.settings.SetupEnv
import me.jhot.swiftcurrent.weather.NoWeather
import me.jhot.swiftcurrent.weather.Weather

private val NoSuggestions = SuggestionClient { null }

/**
 * Everything the shell needs from the outside world, so the real Android objects live only in
 * [DefaultDependencies] and tests can supply fakes. [shortcuts], [creators], [userShortcuts],
 * [contacts], [calendar], [catalog], [appLauncher] and [startActivity] are blocking IPC: the shell calls them off the main thread.
 */
interface LauncherDependencies {
    val store: LauncherStore
    val usage: RoomUsageStore
    val catalog: AppCatalog
    val shortcuts: ShortcutProvider
    val creators: CreatorDiscovery
    val userShortcuts: UserShortcuts
    val contacts: ContactReader
    val calendar: CalendarRepository

    /** Event alarms; null where there are none, so fakes need not provide them. */
    val eventAlarms: EventAlarms? get() = null

    /** What other apps ask of the alarms through Android's AlarmClock intents; null where there is none. */
    val alarmApi: AlarmApi? get() = null

    /** The alarm list and editor's logic; null where there is none, so fakes need not provide it. */
    val alarms: AlarmsPresenter? get() = null

    /** The system state alarms depend on (the list's warning), its fix pages and the alarm volume; null where there is none. */
    val alarmSystem: me.jhot.swiftcurrent.clock.AlarmSystem? get() = null

    /** The phone's own clock app's launcher entry, never this app; null if there is none. Blocking (package manager). */
    fun clockApp(): Intent? = null

    val appLauncher: AppLauncher
    val lock: LockController
    val session: LauncherSession

    /** What the setup page reads about the device; blocking, so read off the main thread. */
    val setupEnv: SetupEnv

    val clock: Clock
    val permissions: Permissions
    fun startActivity(intent: Intent): LaunchOutcome

    /** Whether an app the launcher can hand something to is on the phone. Blocking. */
    fun isInstalled(pkg: String): Boolean = false

    /** The launcher's own haptic ticks; nothing by default so fakes need not provide one. */
    val haptics: HapticPlayer get() = HapticPlayer.None

    /** Pulls the notification shade down; true when the call went through. Best effort: the system offers no public call. */
    fun expandNotifications(): Boolean = false

    /** Installed apps changed, or may have while nothing was following: drop what was learned about them. */
    fun packagesChanged() {}

    /** Icons that can lead a row in place of the dot; none by default so fakes need not provide any. */
    val rowIcons: RowIconSource get() = RowIconSource.None

    val documents: Documents

    /** The installed app's name for [packageName], or null when it is gone. Blocking binder call. */
    fun packageLabel(packageName: String): String?

    // The defaults are shared objects, not `get() = <new object>`, so every read sees the same flow.

    /** Last-known Bluetooth and Meld state that favorites' conditions are checked against. */
    val contextState: StateFlow<ContextState> get() = NoContextState

    /** Meld's modes, for the mode picker. Blocking IPC. */
    val meldModes: MeldModes get() = NoMeldModes

    /** Paired and connected devices, for the device picker. Blocking, may wait on a bind. */
    val bluetooth: BluetoothDevices get() = NoBluetoothDevices

    /** The Wi-Fi connection that favorites' conditions are checked against. */
    val wifi: WifiNetworks get() = NoWifiNetworks

    /** Network names offered by the Wi-Fi picker. */
    val seenNetworks: SeenNetworks get() = NoSeenNetworks

    /** Completes web searches. No answer by default so fakes need not provide one. */
    val suggestions: SuggestionClient get() = NoSuggestions

    /** Weather for Home and the agenda; nothing by default so fakes need not provide any. */
    val weather: Weather get() = NoWeather

    /** Installed browsers an engine can be told to use. Blocking (package manager). */
    fun browsers(): List<Browser> = emptyList()

    /** Re-reads every context source; for broadcasts and for right after a permission is granted. */
    fun refreshContext() {}

    /** Android finished a Wi-Fi scan. */
    fun onWifiScan() {}
}
