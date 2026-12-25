package me.jhot.swiftcurrent.shell

import android.content.Intent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.AgendaMapper
import me.jhot.swiftcurrent.agenda.CalendarAccess
import me.jhot.swiftcurrent.agenda.CalendarInfo
import me.jhot.swiftcurrent.agenda.CalendarRepository
import me.jhot.swiftcurrent.catalog.AppCatalog
import me.jhot.swiftcurrent.catalog.AppInfo
import me.jhot.swiftcurrent.catalog.RoomUsageStore
import me.jhot.swiftcurrent.clock.events.EventAlarms
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import me.jhot.swiftcurrent.context.MeldModes
import me.jhot.swiftcurrent.context.WifiNetworks
import me.jhot.swiftcurrent.context.WifiProblem
import me.jhot.swiftcurrent.core.ContextState
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.LauncherStore
import me.jhot.swiftcurrent.core.LegacyCounts
import me.jhot.swiftcurrent.core.WifiState
import me.jhot.swiftcurrent.core.db.SwiftcurrentDatabase
import me.jhot.swiftcurrent.lock.LauncherSession
import me.jhot.swiftcurrent.lock.LockController
import me.jhot.swiftcurrent.lock.LockResult
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.search.sources.AppLauncher
import me.jhot.swiftcurrent.search.sources.ContactReader
import me.jhot.swiftcurrent.search.sources.ContactRow
import me.jhot.swiftcurrent.shortcuts.Creator
import me.jhot.swiftcurrent.shortcuts.CreatorDiscovery
import me.jhot.swiftcurrent.shortcuts.LaunchMessages
import me.jhot.swiftcurrent.shortcuts.ShortcutAccess
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import me.jhot.swiftcurrent.shortcuts.ShortcutProvider
import me.jhot.swiftcurrent.shortcuts.UserShortcuts
import me.jhot.swiftcurrent.ui.design.RowIconSource
import me.jhot.swiftcurrent.ui.settings.SetupEnv
import java.util.concurrent.CopyOnWriteArrayList

/** Fakes shared by the shell tests, kept out of LauncherShellTest so that file is about behaviour. */
internal const val ALPHA = "pkg.alpha/.Main"
internal const val TASKER = "net.example.tasker"

internal class FakeStore(initial: LauncherData = LauncherData()) : LauncherStore {
    @Volatile var data = initial

    @Volatile var loadFails = false

    @Volatile var loads = 0

    /** Holds update() until completed, so a test can see the in-memory answer arrive first. */
    @Volatile var gate: CompletableDeferred<Unit>? = null

    @Volatile var failUpdates = false
    override suspend fun load(): LauncherData {
        loads++
        if (loadFails) throw java.io.IOException("disk")
        return data
    }
    private val lock = Any()
    override suspend fun update(transform: (LauncherData) -> LauncherData): LauncherData {
        gate?.await()
        if (failUpdates) error("disk full")
        return synchronized(lock) { transform(data).also { data = it } }
    }
}

internal class FakeCatalog(val list: List<AppInfo>) : AppCatalog {
    @Volatile var appsFails = false

    @Volatile var changesFlow: Flow<Unit> = emptyFlow()
    val appsCalls = java.util.concurrent.atomic.AtomicInteger()
    override fun apps(): List<AppInfo> {
        appsCalls.incrementAndGet()
        if (appsFails) throw IllegalStateException("binder died")
        return list
    }
    override val changes: Flow<Unit> get() = changesFlow
}

internal class FakeShortcuts : ShortcutProvider {
    val launched = CopyOnWriteArrayList<String>()

    @Volatile var shortcutAccess: ShortcutAccess = ShortcutAccess.Granted
    val accessCalls = java.util.concurrent.atomic.AtomicInteger()

    /** Set to make the access read fail, as a dead system service does. */
    @Volatile var accessFails: RuntimeException? = null
    override fun access(): ShortcutAccess {
        accessCalls.incrementAndGet()
        accessFails?.let { throw it }
        return shortcutAccess
    }
    val entriesCalls = java.util.concurrent.atomic.AtomicInteger()

    @Volatile var entriesThread: Thread? = null
    override fun entries(): List<ShortcutEntry> {
        entriesCalls.incrementAndGet()
        entriesThread = Thread.currentThread()
        return listOf("Bedtime", "Work", "Home").map {
            val key = "$TASKER/${it.lowercase()}"
            ShortcutEntry(key, "Tasker", TASKER, it.lowercase(), it, pinned = key in pinnedKeys)
        } + extraEntries
    }

    /** More shortcuts beyond Tasker's, for a test that needs one named after a contact. */
    @Volatile var extraEntries: List<ShortcutEntry> = emptyList()

    @Volatile var pinnedKeys: Set<String> = emptySet()

    @Volatile var unpinOutcome: LaunchOutcome = LaunchOutcome.Launched
    override fun launch(key: String): LaunchOutcome { launched += key; return LaunchOutcome.Launched }
    val unpinned = CopyOnWriteArrayList<String>()
    override fun unpin(key: String): LaunchOutcome { unpinned += key; return unpinOutcome }

    @Volatile var changesFlow: Flow<Unit> = emptyFlow()
    override val changes: Flow<Unit> get() = changesFlow
}

internal class FakeCalendar(var events: List<AgendaEvent> = emptyList(), var infos: List<CalendarInfo> = emptyList()) : CalendarRepository {
    /** How many agenda reads have finished; a test waits on it because the answer lands from the IO thread. */
    val loads = java.util.concurrent.atomic.AtomicInteger()

    @Volatile var loadDelayMs = 0L
    override fun load(now: java.time.Instant, days: Int, enabled: Set<Long>?): CalendarAccess.Granted {
        if (loadDelayMs > 0) Thread.sleep(loadDelayMs)
        return CalendarAccess.Granted(AgendaMapper.filter(events, enabled).filter { it.end > now }).also { loads.incrementAndGet() }
    }
    override fun calendars() = infos

    @Volatile var descriptions: Map<Long, String> = emptyMap()
    override fun description(eventId: Long): String? = descriptions[eventId]

    /** What search sees; set per test. */
    @Volatile var occurrences: List<me.jhot.swiftcurrent.agenda.EventOccurrence> = emptyList()
    val occurrenceReads = java.util.concurrent.atomic.AtomicInteger()
    override fun occurrences(now: java.time.Instant, days: Int, enabled: Set<Long>?): List<me.jhot.swiftcurrent.agenda.EventOccurrence> {
        occurrenceReads.incrementAndGet()
        return occurrences.filter { enabled == null || it.event.calendarId in enabled }
    }

    /** What the alarm reconcile sees; null is a read that failed. */
    @Volatile var alarmRows: List<AgendaEvent>? = null
    val alarmReads = java.util.concurrent.atomic.AtomicInteger()

    @Volatile var alarmFailure: RuntimeException? = null
    override fun alarmEvents(from: java.time.Instant, to: java.time.Instant): List<AgendaEvent>? {
        alarmReads.incrementAndGet()
        alarmFailure?.let { throw it }
        return alarmRows
    }

    @Volatile var changesFlow: Flow<Unit> = emptyFlow()
    override val changes: Flow<Unit> get() = changesFlow
}

internal class FakeLock(var result: LockResult = LockResult.Locked) : LockController {
    var calls = 0
    override fun lock(): LockResult { calls++; return result }
}

internal class FakeSetupEnv(
    @Volatile var home: Boolean = false,
    @Volatile var contacts: Boolean = false,
    @Volatile var calendar: Boolean = false,
    @Volatile var lock: Boolean = false,
) : SetupEnv {
    override fun isDefaultHome() = home
    override fun hasContacts() = contacts
    override fun hasCalendar() = calendar
    override fun lockServiceOn() = lock
}

/** The alarm list's system: a health state set by the test, fix pages as plain intents named by page. */
internal class FakeAlarmSystem : me.jhot.swiftcurrent.clock.AlarmSystem {
    @Volatile var state = me.jhot.swiftcurrent.clock.HealthState()

    /** How many times the health was read. */
    val reads = java.util.concurrent.atomic.AtomicInteger()
    override suspend fun health() = state.also { reads.incrementAndGet() }
    override fun fixIntent(page: me.jhot.swiftcurrent.clock.FixPage) = Intent("fix.${page.name}")

    @Volatile var level = 4
    override val volume = object : me.jhot.swiftcurrent.clock.AlarmVolume {
        override val min = 1
        override val max = 7
        override fun get() = level
        override fun set(index: Int) { level = index }
    }

    @Volatile override var notificationsBlocked = false
    private val started = java.util.concurrent.atomic.AtomicBoolean(false)
    override fun claimStartAsk() = started.compareAndSet(false, true)
}

/** Records what the setup page asks the system for; [deliver] plays the permission result back. */
internal class FakePermissions : PermissionRequester {
    val requests = CopyOnWriteArrayList<String>()

    /** Permissions asked for in the same dialog as a request. */
    val companions = CopyOnWriteArrayList<String>()

    /** Permissions the system would still explain; absent means it will not (the owner chose "don't ask again"). */
    val rationale = mutableSetOf<String>()

    @Volatile var onResult: (String, Boolean) -> Unit = { _, _ -> }

    private class Listener { @Volatile var onResult: (String, Boolean) -> Unit = { _, _ -> } }

    private val listeners = CopyOnWriteArrayList<Listener>()

    /**
     * Pass as the shell's `permissions`. Every host that asks for a permission gets its own listener, as it gets
     * its own launcher on a device, so an answer reaches all of them (each ignores permissions it did not ask
     * for). A single shared callback went to whichever host recomposed last, and the answer a test delivered
     * was lost to it when the order changed under load.
     */
    val factory: PermissionRequesterFactory = { onResult ->
        val listener = remember { Listener().also { listeners += it } }
        DisposableEffect(listener) { onDispose { listeners -= listener } }
        listener.onResult = onResult
        this
    }

    override fun request(permission: String, vararg companions: String) {
        requests += permission
        this.companions += companions
    }
    override fun shouldShowRationale(permission: String) = permission in rationale
    fun deliver(permission: String, granted: Boolean) {
        onResult(permission, granted)
        listeners.forEach { it.onResult(permission, granted) }
    }
}

// Setup is already seen unless a test is about first run, so the page does not cover every other test's Home.
internal class FakeDependencies(data: LauncherData, apps: List<AppInfo>, setupSeen: Boolean = true) : LauncherDependencies {
    override var rowIcons: RowIconSource = RowIconSource.None

    // Declared first: the alarm objects below take clock::zone while the class is being built.
    override val clock: Clock = object : Clock {
        override fun nowMs() = nowMillis
        override fun zone(): java.time.ZoneId = java.time.ZoneId.of("UTC")
        override fun minuteTicks() = minutes ?: flowOf(nowMillis)
        override fun clockText() = flowOf("8:40")
        override fun dateText() = flowOf("Sun, Nov 8")
    }

    override val permissions: Permissions = object : Permissions {
        override fun permissionGranted(permission: String) = permission in grantedPermissions
        override fun permissionNeededToStart(intent: Intent): String? = startNeeds?.takeIf { it !in grantedPermissions }
        override fun contactsGranted() = this@FakeDependencies.contactsGranted
        override fun calendarGranted() = this@FakeDependencies.calendarGranted.also { calendarChecks.incrementAndGet() }
        override fun lockServiceOn() = lockOn
    }

    override val documents: Documents = object : Documents {
        override suspend fun unreadableBackup() = unreadable
        override suspend fun clearUnreadableBackup() { unreadable = null }
        override fun readDocument(uri: android.net.Uri) = storedDocuments[uri.toString()] ?: throw java.io.IOException("no such document")
        override fun writeDocument(uri: android.net.Uri, text: String) { storedDocuments[uri.toString()] = text }
    }

    val fakeSetup = FakeSetupEnv()
    override val setupEnv: SetupEnv = fakeSetup
    val fakeStore = FakeStore(if (setupSeen) data.copy(settings = data.settings.copy(setupSeen = true)) else data)
    override val store: LauncherStore = fakeStore

    /** Counts as an older version left them in DataStore; the given data's counts start here, as on an upgrade. */
    @Volatile var legacyCounts: Map<String, Int>? = data.launchCounts.ifEmpty { null }
    private val database = androidx.room.Room.inMemoryDatabaseBuilder(
        androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>(),
        SwiftcurrentDatabase::class.java,
    ).build()
    val usageDao = database.usage()
    override val usage = RoomUsageStore(
        usageDao,
        object : LegacyCounts {
            override suspend fun read() = legacyCounts
            override suspend fun drop() { legacyCounts = null }
        },
        { clock.nowMs() },
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
    )
    override val catalog = FakeCatalog(apps)
    val packagesChangedCalls = java.util.concurrent.atomic.AtomicInteger()
    override fun packagesChanged() { packagesChangedCalls.incrementAndGet() }
    override val shortcuts = FakeShortcuts()
    override val creators = FakeCreators()
    val userStarts = CopyOnWriteArrayList<Intent>()

    @Volatile var userStartFails: Exception? = null
    override val userShortcuts = UserShortcuts(
        { userStarts += it; userStartFails?.let { e -> throw e } },
        LaunchMessages("shortcut gone", "shortcut not allowed", "shortcut damaged"),
        drawableIcons = me.jhot.swiftcurrent.shortcuts.DrawableIcons { byteArrayOf(7) },
    )
    val fakeCalendar = FakeCalendar()
    override val calendar: CalendarRepository = fakeCalendar

    private val clockDatabase = androidx.room.Room.inMemoryDatabaseBuilder(
        androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>(),
        ClockDatabase::class.java,
    ).build()
    val alarmStore = RoomAlarmStore(clockDatabase)

    /** How many times the launcher asked the alarm process to act on the store. */
    val alarmReconciles = java.util.concurrent.atomic.AtomicInteger()

    /** The real launcher side over an in-memory alarm store, so the sheet's calls really write. */
    override val eventAlarms = EventAlarms(
        alarmStore,
        { alarmReconciles.incrementAndGet() },
        { java.time.Instant.ofEpochMilli(nowMillis) },
        "Event",
    )

    /** What the alarm intents asked the alarm process to do, by name. */
    val alarmActions = CopyOnWriteArrayList<Pair<String, me.jhot.swiftcurrent.clock.Token>>()
    override val alarmApi = me.jhot.swiftcurrent.clock.api.AlarmApi(
        alarmStore,
        { alarmReconciles.incrementAndGet() },
        object : me.jhot.swiftcurrent.clock.api.AlarmActions {
            override fun stopRinging(token: me.jhot.swiftcurrent.clock.Token) { alarmActions += "stopRinging" to token }
            override fun stopSnoozed(token: me.jhot.swiftcurrent.clock.Token) { alarmActions += "stopSnoozed" to token }
            override fun skipUpcoming(token: me.jhot.swiftcurrent.clock.Token) { alarmActions += "skipUpcoming" to token }
            override fun snooze(token: me.jhot.swiftcurrent.clock.Token) { alarmActions += "snooze" to token }
        },
        { java.time.Instant.ofEpochMilli(nowMillis) },
        clock::zone,
    )

    /** Set to hold the list's and settings page's write of the alarm settings until completed. */
    @Volatile var alarmSettingsGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    /** A write of the alarm settings has reached the store, held or not. */
    @Volatile var alarmSettingsWriteStarted = false

    private val gatedAlarmStore = object : me.jhot.swiftcurrent.clock.store.AlarmStore by alarmStore {
        override suspend fun saveSettings(s: me.jhot.swiftcurrent.clock.Settings) {
            alarmSettingsWriteStarted = true
            alarmSettingsGate?.await()
            alarmStore.saveSettings(s)
        }
    }

    override val alarms = me.jhot.swiftcurrent.clock.ui.AlarmsPresenter(
        gatedAlarmStore,
        { alarmReconciles.incrementAndGet() },
        { java.time.Instant.ofEpochMilli(nowMillis) },
        clock::zone,
    )

    val fakeAlarmSystem = FakeAlarmSystem()
    override val alarmSystem: me.jhot.swiftcurrent.clock.AlarmSystem = fakeAlarmSystem

    /** What a long press on the time opens; null is a phone with no clock app. */
    @Volatile var clockAppIntent: Intent? = null
    override fun clockApp(): Intent? = clockAppIntent

    /** The phone's contacts, one row per way to reach them. */
    @Volatile var contactRows: List<ContactRow> = emptyList()

    /** How many times recents asked for contacts by id; a test waits on it to know a resolve really ran. */
    val contactResolves = java.util.concurrent.atomic.AtomicInteger()
    val contactNameReads = java.util.concurrent.atomic.AtomicInteger()

    /** Holds the contact name read until opened, for a test that looks at a load in progress. */
    @Volatile var contactNamesGate: java.util.concurrent.CountDownLatch? = null

    @Volatile var contactChanges: Flow<Unit> = emptyFlow()
    override val contacts = object : ContactReader {
        override fun names(): List<me.jhot.swiftcurrent.search.sources.ContactName> {
            contactNameReads.incrementAndGet()
            contactNamesGate?.await()
            return contactRows.distinctBy { it.contactId }.map { me.jhot.swiftcurrent.search.sources.ContactName(it.contactId, it.name) }
        }
        override val changes: Flow<Unit> get() = contactChanges
        override fun rowsForContacts(ids: Set<Long>) = contactRows.filter { it.contactId in ids }.also { contactResolves.incrementAndGet() }
    }
    val launches = CopyOnWriteArrayList<String>()

    /** The usage count the launcher saw at the moment of each launch. */
    val countsAtLaunch = CopyOnWriteArrayList<Int>()

    @Volatile var launchOutcome: LaunchOutcome = LaunchOutcome.Launched
    override val appLauncher = AppLauncher { c ->
        countsAtLaunch += usage.counts()[c] ?: 0
        launches += c
        launchOutcome
    }
    val fakeLock = FakeLock()
    override val lock: LockController = fakeLock
    override val session = LauncherSession()
    val started = CopyOnWriteArrayList<Intent>()

    @Volatile var startOutcome: LaunchOutcome = LaunchOutcome.Launched

    @Volatile var contactsGranted = true

    @Volatile var calendarGranted = true

    @Volatile var nowMillis = 1_000L

    val calendarChecks = java.util.concurrent.atomic.AtomicInteger()

    /** Set before composing to drive more than the one tick. */
    var minutes: kotlinx.coroutines.flow.Flow<Long>? = null

    /** Every address suggestions were asked at, and what each of those asks is answered. */
    val suggestionUrls = CopyOnWriteArrayList<String>()

    @Volatile var suggestionAnswer: List<String>? = null
    override val suggestions = me.jhot.swiftcurrent.search.SuggestionClient { url ->
        suggestionUrls += url
        suggestionAnswer
    }

    @Volatile var browserList: List<Browser> = emptyList()
    override fun browsers() = browserList

    /** Browsers that are not on the phone: nothing sent to one starts. */
    @Volatile var gonePackages: Set<String> = emptySet()

    @Volatile var installed: Set<String> = emptySet()
    val installChecks = java.util.concurrent.atomic.AtomicInteger()
    override fun isInstalled(pkg: String) = (pkg in installed).also { installChecks.incrementAndGet() }

    override fun startActivity(intent: Intent): LaunchOutcome {
        started += intent
        return if (intent.`package` in gonePackages) LaunchOutcome.Failed("gone") else startOutcome
    }
    val shadePulls = java.util.concurrent.atomic.AtomicInteger()

    @Volatile var shadeWorks = true
    override fun expandNotifications(): Boolean { shadePulls.incrementAndGet(); return shadeWorks }
    val recordedHaptics = RecordingHaptics()
    override val haptics: HapticPlayer = recordedHaptics

    @Volatile var mainThreadLabels = 0
    override fun packageLabel(packageName: String): String? {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) mainThreadLabels++
        return null
    }

    @Volatile var lockOn = false

    @Volatile var unreadable: String? = null
    val storedDocuments = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** The live context a test drives directly, as the monitor would after a read. */
    val context = MutableStateFlow(ContextState())
    override val contextState: StateFlow<ContextState> = context
    val grantedPermissions: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** The permission every started activity demands in this test, until it is granted. */
    @Volatile var startNeeds: String? = null

    @Volatile var wifiProblem: WifiProblem? = null
    override val wifi: WifiNetworks = object : WifiNetworks {
        override fun current(): WifiState? = null
        override fun scan(): List<me.jhot.swiftcurrent.context.Sighting>? = null
        override fun problem() = wifiProblem
        override fun watch(onChange: () -> Unit, onScan: () -> Unit) = Unit
    }

    val contextRefreshes = java.util.concurrent.atomic.AtomicInteger()
    override fun refreshContext() { contextRefreshes.incrementAndGet() }

    /** What the Meld mode picker reads; null is Meld unreadable. */
    @Volatile var meldModeNames: List<String>? = null
    override val meldModes: MeldModes = object : MeldModes {
        override fun modes() = meldModeNames
        override fun active(): List<String>? = null
    }
}

/** What the launcher asked the vibrator for, so a test can tell which tick fired and how strong. */
internal class RecordingHaptics : HapticPlayer {
    val ticks = CopyOnWriteArrayList<String>()
    override fun scrub(strength: Int) { ticks += "scrub:$strength" }
    override fun gesture(strength: Int) { ticks += "gesture:$strength" }
}

internal class FakeCreators(var list: List<Creator> = emptyList()) : CreatorDiscovery {
    override fun creators() = list
    override fun icon(creator: Creator): android.graphics.drawable.Drawable? =
        if (creator.isWebLink) android.graphics.drawable.ColorDrawable(0xFF336699.toInt()) else null
}
