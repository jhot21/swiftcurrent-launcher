package me.jhot.swiftcurrent.shell

import android.Manifest
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.agenda.EventSnapshot
import me.jhot.swiftcurrent.catalog.AppInfo
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Renames
import me.jhot.swiftcurrent.core.orElse
import me.jhot.swiftcurrent.search.IndexStatus
import me.jhot.swiftcurrent.search.LazyIndex
import me.jhot.swiftcurrent.search.SearchIndex
import me.jhot.swiftcurrent.search.SearchIndexStatus
import me.jhot.swiftcurrent.search.indexStatus
import me.jhot.swiftcurrent.search.sources.ContactSnapshot
import me.jhot.swiftcurrent.shortcuts.ShortcutAccess
import me.jhot.swiftcurrent.shortcuts.ShortcutSnapshot
import me.jhot.swiftcurrent.shortcuts.readShortcuts
import me.jhot.swiftcurrent.ui.search.HintCursor
import me.jhot.swiftcurrent.weather.WeatherState
import java.time.Instant

/** How far ahead search looks for events. */
private const val EVENT_WINDOW_DAYS = 365

/**
 * What the shell shows, loaded off the main thread. Usage loads from the database alongside it and
 * [ready] does not wait for that: a launch made first is kept when the stored counts arrive.
 */
class ShellData(private val deps: LauncherDependencies, private val io: CoroutineDispatcher) {
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _data = MutableStateFlow(LauncherData())
    val data: StateFlow<LauncherData> = _data.asStateFlow()

    // The installed apps as the system names them; only [namedApps] is published, since every screen
    // shows the owner's names.
    private val installedApps = MutableStateFlow<List<AppInfo>>(emptyList())

    private val _namedApps = MutableStateFlow<List<AppInfo>>(emptyList())

    /**
     * The installed apps with the owner's names applied (each keeps the system name in `systemLabel`):
     * what every screen shows and sorts by, so the list, search, Home and the editor cannot disagree.
     */
    val namedApps: StateFlow<List<AppInfo>> = _namedApps.asStateFlow()

    /** The system's shortcuts, read when first wanted and again only after a change. */
    val shortcutIndex = LazyIndex({ withContext(io) { logged("reading shortcuts") { readShortcuts(deps.shortcuts) } } }, deps.clock::nowMs)

    /** A year of calendar events, read when first wanted and again only after a change or on a new day. */
    val eventIndex = LazyIndex({ withContext(io) { logged("reading events") { readEvents() } } }, deps.clock::nowMs)

    private fun readEvents(): EventSnapshot {
        val at = Instant.ofEpochMilli(deps.clock.nowMs())
        val granted = deps.permissions.calendarGranted()
        // Every calendar: the owner's switches are applied per query, so changing one needs no read.
        return EventSnapshot(at, if (granted) deps.calendar.occurrences(at, EVENT_WINDOW_DAYS, null) else emptyList(), granted)
    }

    /** Every contact's name, read when first wanted and again only after a change. */
    val contactIndex = LazyIndex({ withContext(io) { logged("reading contacts") { readContacts() } } }, deps.clock::nowMs)

    private fun readContacts(): ContactSnapshot {
        val granted = deps.permissions.contactsGranted()
        // Folded here, so the first keystroke does not pay for it.
        val names = if (granted) deps.contacts.names().onEach { it.folded } else emptyList()
        return ContactSnapshot(names, granted)
    }

    private val contactAccess = MutableStateFlow(false)

    // The permission as last seen. The change flow closes itself without it, so it is followed again after a grant.
    private val calendarAccess = MutableStateFlow(false)

    private val _weather = MutableStateFlow<WeatherState?>(null)

    /** The weather currently shown; null until the first refresh, and whenever weather is off or not permitted. */
    val weather: StateFlow<WeatherState?> = _weather.asStateFlow()

    /** Set when the switch was refused; kept in memory only, so a new process costs one extra tap before blocked shows. */
    var weatherAskedAndDenied: Boolean = false

    private val weatherLock = Any()
    private var weatherGeneration = 0L

    /** Hides weather at once and invalidates any refresh in flight (turned off, revoked, or a new foreground). */
    fun clearWeather() {
        synchronized(weatherLock) {
            weatherGeneration++
            _weather.value = null
        }
    }

    /**
     * Reads weather off the main thread if it is still enabled and permitted when the read returns, so a
     * refresh overtaken by a switch-off or a revoke leaves Home hidden, and one overtaken by a newer refresh leaves that one's result.
     */
    suspend fun refreshWeather(force: Boolean = false): WeatherState? {
        val generation = synchronized(weatherLock) { ++weatherGeneration }
        val result = withContext(io) { if (force) deps.weather.refresh() else deps.weather.refreshIfStale() }
        val stillWanted = orElse(false) {
            withContext(io) {
                val enabled = deps.store.load().settings.weatherEnabled
                val granted = deps.permissions.permissionGranted(Manifest.permission.ACCESS_COARSE_LOCATION)
                enabled && granted
            }
        }
        synchronized(weatherLock) {
            // Overtaken: whoever overtook it (a newer refresh or clearWeather) has published or will publish.
            if (weatherGeneration != generation) return null
            _weather.value = if (stillWanted) result else null
            return result.takeIf { stillWanted }
        }
    }

    private fun invalidateOutdatedEvents() {
        val last = eventIndex.peek() ?: return
        val zone = deps.clock.zone()
        val newDay = last.readAt.atZone(zone).toLocalDate() < Instant.ofEpochMilli(deps.clock.nowMs()).atZone(zone).toLocalDate()
        if (newDay || last.granted != calendarAccess.value) eventIndex.invalidate()
    }

    /** How each index stands, for the line in search and the list in its settings. */
    val searchStatus: Flow<List<SearchIndexStatus>> by lazy {
        combine(
            namedApps,
            shortcutIndex.state,
            combine(contactIndex.state, contactAccess, ::Pair),
            combine(eventIndex.state, calendarAccess, ::Pair),
        ) { apps, shortcuts, (contacts, contactsAllowed), (events, calendarAllowed) ->
            // Without the access a shortcut read succeeds and holds nothing, so the snapshot is what says so.
            val shortcutsAllowed = shortcutIndex.peek()?.access.let { it == null || it == ShortcutAccess.Granted }
            listOf(
                SearchIndexStatus(SearchIndex.Apps, IndexStatus.Ready(apps.size, null, stale = false)),
                SearchIndexStatus(SearchIndex.Shortcuts, indexStatus(shortcuts, shortcutsAllowed) { it.entries.size }),
                SearchIndexStatus(SearchIndex.Contacts, indexStatus(contacts, contactsAllowed) { it.names.size }),
                SearchIndexStatus(SearchIndex.Events, indexStatus(events, calendarAllowed) { it.occurrences.size }),
            )
        }
    }

    private suspend fun readAccess() = withContext(io) {
        contactAccess.value = deps.permissions.contactsGranted()
        calendarAccess.value = deps.permissions.calendarGranted()
    }

    /** Reads the indexes nothing has asked for yet, so their status says something; an out-of-date one is left. */
    suspend fun loadMissingIndexes() {
        readAccess()
        coroutineScope {
            if (shortcutIndex.peek() == null) launch { shortcutIndex.prefetch() }
            if (contactIndex.peek() == null) launch { contactIndex.prefetch() }
            if (eventIndex.peek() == null) launch { eventIndex.prefetch() }
        }
    }

    suspend fun rebuildSearchIndexes() {
        SearchIndex.entries.forEach(::invalidate)
        prefetchSearchIndexes()
    }

    /** Reads one index again, for the retry offered when it failed. */
    suspend fun retry(index: SearchIndex) {
        invalidate(index)
        when (index) {
            SearchIndex.Apps -> Unit
            SearchIndex.Shortcuts -> shortcutIndex.prefetch()
            SearchIndex.Contacts -> contactIndex.prefetch()
            SearchIndex.Events -> eventIndex.prefetch()
        }
    }

    private fun invalidate(index: SearchIndex) = when (index) {
        // The apps follow package changes themselves.
        SearchIndex.Apps -> Unit
        SearchIndex.Shortcuts -> shortcutIndex.invalidate()
        SearchIndex.Contacts -> contactIndex.invalidate()
        SearchIndex.Events -> eventIndex.invalidate()
    }

    /**
     * The shortcut index, read again while this is not the home app: becoming it is what grants the access,
     * and nothing reports that as a change.
     */
    suspend fun shortcuts(): ShortcutSnapshot {
        shortcutIndex.peek()?.let { if (it.access != ShortcutAccess.Granted) shortcutIndex.invalidate() }
        return shortcutIndex.get()
    }

    /** Search opening: reads whatever its indexes are missing. A failed read is logged and tried again later. */
    suspend fun prefetchSearchIndexes() = coroutineScope {
        launch {
            try {
                shortcuts()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Logged by the index's own read.
            }
        }
        launch {
            contactAccess.value = withContext(io) { deps.permissions.contactsGranted() }
            contactIndex.peek()?.let { if (it.granted != contactAccess.value) contactIndex.invalidate() }
            contactIndex.prefetch()
        }
        launch {
            calendarAccess.value = withContext(io) { deps.permissions.calendarGranted() }
            invalidateOutdatedEvents()
            eventIndex.prefetch()
        }
        Unit
    }

    private fun <T> logged(what: String, read: () -> T): T = try {
        read()
    } catch (e: Exception) {
        Log.w("ShellData", "$what failed", e)
        throw e
    }

    private fun setData(d: LauncherData) {
        _data.value = d
        refreshNamed()
    }

    private fun setApps(a: List<AppInfo>) {
        installedApps.value = a
        refreshNamed()
    }

    // What the last pass named from, so a write that cannot change a name (a settings toggle) skips the walk.
    private var namedFrom: Triple<Any, Any, Any>? = null
    private var namedFromApps: List<AppInfo>? = null

    /**
     * Data is published from whichever thread wrote it and apps from the shell's own scope, so two passes can
     * overlap. Reading both inputs and publishing under one lock means the pass that runs last has read the
     * newest of each, so an older pass can never publish over a newer one.
     */
    @Synchronized
    private fun refreshNamed() {
        val d = _data.value
        val apps = installedApps.value
        val key = Triple<Any, Any, Any>(d.appNames, d.favorites, d.folders)
        // Names depend on the apps, the per-app names and the entries a legacy name may still sit on, nothing else.
        if (apps === namedFromApps && key == namedFrom) return
        namedFromApps = apps
        namedFrom = key
        _namedApps.value = apps.map { app ->
            Renames.appNameOf(d, app.component)?.let { app.copy(label = it) } ?: app
        }
    }

    /** Set once the first-run check has run, so a screen lock does not bring setup back; lives with the process. */
    var setupPrompted = false

    /** Which hint search opens on next. */
    val hintCursor = HintCursor()

    private val _loadFailed = MutableStateFlow(false)

    /** True when a boot-time load failed and the shell is showing fallback data. */
    val loadFailed: StateFlow<Boolean> = _loadFailed.asStateFlow()

    // As the default home app a throw here would crash on boot and loop, so every step falls back.
    private suspend fun <T> guarded(what: String, fallback: T, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("ShellData", "$what failed", e)
        _loadFailed.value = true
        fallback
    }

    /** Runs for the life of the shell: first load, then follows package changes. */
    suspend fun run() = coroutineScope {
        // Changes are followed only while this runs, so one made before it started would be missed.
        launch {
            guarded("following shortcut changes", Unit) { deps.shortcuts.changes.collect { shortcutIndex.invalidate() } }
        }
        shortcutIndex.invalidate()
        calendarAccess.value = withContext(io) { deps.permissions.calendarGranted() }
        contactAccess.value = withContext(io) { deps.permissions.contactsGranted() }
        val providers = launch {
            launch {
                guarded("following contact changes", Unit) {
                    contactAccess.collectLatest { deps.contacts.changes.conflate().collect { contactIndex.invalidate() } }
                }
            }
            guarded("following calendar changes", Unit) {
                calendarAccess.collectLatest { deps.calendar.changes.conflate().collect { eventIndex.invalidate() } }
            }
        }
        eventIndex.invalidate()
        contactIndex.invalidate()
        // Not awaited: Home must not wait on the database. Set only once it finishes, so a run cancelled
        // part-way (the activity went away) leaves the next run to try again.
        if (!hydrated) {
            launch(io) {
                deps.usage.hydrate()
                hydrated = true
            }
        }
        // Held by the application: an activity that comes back (recreated) finds it loaded and only follows changes.
        if (!_ready.value) withContext(io) {
            setData(guarded("loading the store", LauncherData()) { deps.store.load() })
            setApps(guarded("loading apps", emptyList()) { deps.catalog.apps() })
        }
        _ready.value = true
        deps.packagesChanged()
        guarded("following app changes", Unit) {
            deps.catalog.changes.collect {
                deps.packagesChanged()
                // Fetched contact rows name the apps that open them.
                contactIndex.invalidate()
                setApps(guarded("reloading apps", installedApps.value) { withContext(io) { deps.catalog.apps() } })
            }
        }
        // Following the permission never ends by itself; it lasts as long as package changes are followed, which
        // in the app is as long as the shell.
        providers.cancel()
    }

    @Volatile private var hydrated = false

    // Writes and reloads share one fair lock taken before the hop to IO, so edits land in the order
    // they were made and a reload after the editor closes sees every one of them.
    private val storeLock = Mutex()

    /**
     * Picks up a write the shell did not make itself: a restore replaces the whole document behind
     * [update]'s back and must report whether the write failed, so it cannot go through [update].
     */
    suspend fun reloadData() {
        setData(
            guarded("reloading the store", _data.value) {
                storeLock.withLock { withContext(io) { deps.store.load() } }
            },
        )
    }

    /**
     * Reads the store again and says whether it really did. [reloadData] falls back to what it already
     * had, which is right for Home but wrong for the editor: an editor built on data it could not
     * refresh would write the older list back over newer edits.
     */
    suspend fun reloadDataStrictly(): Boolean = try {
        val fresh = storeLock.withLock { withContext(io) { deps.store.load() } }
        setData(fresh)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("ShellData", "reloading the store failed", e)
        false
    }

    /**
     * A partial write that survives its caller being cancelled (a screen lock while editing), so a
     * change the owner saw applied is never lost. The written data is published at once, so nothing
     * has to read the store again to see it. Failures are logged and flag [loadFailed]; the data
     * already shown stays.
     */
    suspend fun update(transform: (LauncherData) -> LauncherData): LauncherData {
        val written = withContext(NonCancellable) {
            guarded<LauncherData?>("saving", null) {
                storeLock.withLock { withContext(io) { deps.store.update(transform) } }
            }
        }
        return written?.also(::setData) ?: _data.value
    }
}
