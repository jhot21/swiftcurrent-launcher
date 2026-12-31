package me.jhot.swiftcurrent.shell

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.view.ViewConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.BuildConfig
import me.jhot.swiftcurrent.HomeActivity
import me.jhot.swiftcurrent.Look
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.AgendaFormatter
import me.jhot.swiftcurrent.agenda.AgendaHiding
import me.jhot.swiftcurrent.agenda.AgendaIntents
import me.jhot.swiftcurrent.agenda.EventSnapshot
import me.jhot.swiftcurrent.agenda.LocationIntentSpec
import me.jhot.swiftcurrent.agenda.rememberAgendaFormatter
import me.jhot.swiftcurrent.agenda.send.EventSendActions
import me.jhot.swiftcurrent.catalog.AppInfo
import me.jhot.swiftcurrent.catalog.AppSections
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.events.EventTiming
import me.jhot.swiftcurrent.context.DefaultMeldModes
import me.jhot.swiftcurrent.core.ComponentKey
import me.jhot.swiftcurrent.core.ConditionEval
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.Favorites
import me.jhot.swiftcurrent.core.HiddenContactAction
import me.jhot.swiftcurrent.core.HomeSpacing
import me.jhot.swiftcurrent.core.LabelFallbacks
import me.jhot.swiftcurrent.core.Labels
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Popup
import me.jhot.swiftcurrent.core.PopupRow
import me.jhot.swiftcurrent.core.Renames
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.core.UserShortcut
import me.jhot.swiftcurrent.core.orElse
import me.jhot.swiftcurrent.lock.DoubleTapDetector
import me.jhot.swiftcurrent.lock.LockResult
import me.jhot.swiftcurrent.lock.Screen
import me.jhot.swiftcurrent.lock.ScrubTapHandler
import me.jhot.swiftcurrent.lock.SetupOrigin
import me.jhot.swiftcurrent.lock.accessibilitySettingsIntent
import me.jhot.swiftcurrent.search.ContactHiding
import me.jhot.swiftcurrent.search.Engines
import me.jhot.swiftcurrent.search.IndexStatus
import me.jhot.swiftcurrent.search.Kind
import me.jhot.swiftcurrent.search.LaunchGate
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.search.RankingOptions
import me.jhot.swiftcurrent.search.ResultPayload
import me.jhot.swiftcurrent.search.Scope
import me.jhot.swiftcurrent.search.SearchEngine
import me.jhot.swiftcurrent.search.SearchSource
import me.jhot.swiftcurrent.search.WebSuggestions
import me.jhot.swiftcurrent.search.sources.AppSource
import me.jhot.swiftcurrent.search.sources.ContactActionFactory
import me.jhot.swiftcurrent.search.sources.ContactIntentSpec
import me.jhot.swiftcurrent.search.sources.ContactSnapshot
import me.jhot.swiftcurrent.search.sources.ContactSource
import me.jhot.swiftcurrent.search.sources.EventActions
import me.jhot.swiftcurrent.search.sources.EventSource
import me.jhot.swiftcurrent.search.sources.ResourceSearchStrings
import me.jhot.swiftcurrent.search.sources.SearchStrings
import me.jhot.swiftcurrent.search.sources.ShortcutSource
import me.jhot.swiftcurrent.search.sources.UserShortcutSource
import me.jhot.swiftcurrent.search.sources.webSearchRow
import me.jhot.swiftcurrent.search.sources.webSuggestionRow
import me.jhot.swiftcurrent.shell.overlays.ActionSheetOverlay
import me.jhot.swiftcurrent.shell.overlays.AlarmsOverlay
import me.jhot.swiftcurrent.shell.overlays.ChangeIconOverlay
import me.jhot.swiftcurrent.shell.overlays.EventAlarmOverlay
import me.jhot.swiftcurrent.shell.overlays.EventExpansion
import me.jhot.swiftcurrent.shell.overlays.EventHideOverlay
import me.jhot.swiftcurrent.shell.overlays.PopupOverlay
import me.jhot.swiftcurrent.shell.overlays.RenameOverlay
import me.jhot.swiftcurrent.shell.overlays.WeatherOverlay
import me.jhot.swiftcurrent.shortcuts.Creator
import me.jhot.swiftcurrent.shortcuts.ShortcutAccess
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import me.jhot.swiftcurrent.shortcuts.ShortcutFilter
import me.jhot.swiftcurrent.shortcuts.ShortcutSnapshot
import me.jhot.swiftcurrent.shortcuts.userShortcutAppLabel
import me.jhot.swiftcurrent.shortcuts.userShortcutKey
import me.jhot.swiftcurrent.shortcuts.webLinkDisplay
import me.jhot.swiftcurrent.showStatusBar
import me.jhot.swiftcurrent.ui.agenda.AgendaSheet
import me.jhot.swiftcurrent.ui.agenda.alarmItems
import me.jhot.swiftcurrent.ui.agenda.alarmMarks
import me.jhot.swiftcurrent.ui.applist.AppListScreen
import me.jhot.swiftcurrent.ui.applist.EdgeScrub
import me.jhot.swiftcurrent.ui.design.Backgrounds
import me.jhot.swiftcurrent.ui.design.HomeCover
import me.jhot.swiftcurrent.ui.design.IconChoice
import me.jhot.swiftcurrent.ui.design.LocalHomeCover
import me.jhot.swiftcurrent.ui.design.LocalRowIcons
import me.jhot.swiftcurrent.ui.design.LocalSheetPush
import me.jhot.swiftcurrent.ui.design.MIN_SHEET_ROOM_DP
import me.jhot.swiftcurrent.ui.design.OverWallpaper
import me.jhot.swiftcurrent.ui.design.RowIconStyle
import me.jhot.swiftcurrent.ui.design.RowIcons
import me.jhot.swiftcurrent.ui.design.SheetPush
import me.jhot.swiftcurrent.ui.design.SteadyInsets
import me.jhot.swiftcurrent.ui.design.Themes
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.editor.Candidates
import me.jhot.swiftcurrent.ui.editor.CreatorPicker
import me.jhot.swiftcurrent.ui.editor.ItemEditor
import me.jhot.swiftcurrent.ui.editor.ItemEditorState
import me.jhot.swiftcurrent.ui.editor.Mode
import me.jhot.swiftcurrent.ui.editor.ShortcutCandidate
import me.jhot.swiftcurrent.ui.editor.rememberEditorStrings
import me.jhot.swiftcurrent.ui.home.ActionSheet
import me.jhot.swiftcurrent.ui.home.HomeGestureHost
import me.jhot.swiftcurrent.ui.home.HomeGestureTargets
import me.jhot.swiftcurrent.ui.home.HomeRows
import me.jhot.swiftcurrent.ui.home.HomeScreen
import me.jhot.swiftcurrent.ui.home.HomeUiState
import me.jhot.swiftcurrent.ui.home.RenameSheet
import me.jhot.swiftcurrent.ui.home.TapAction
import me.jhot.swiftcurrent.ui.home.WifiChoices
import me.jhot.swiftcurrent.ui.home.homeMetrics
import me.jhot.swiftcurrent.ui.home.tapAction
import me.jhot.swiftcurrent.ui.search.SearchScreen
import me.jhot.swiftcurrent.ui.search.labelOf
import me.jhot.swiftcurrent.ui.settings.SettingsEdits
import me.jhot.swiftcurrent.ui.settings.SettingsRoute
import me.jhot.swiftcurrent.ui.settings.SetupChecklist
import me.jhot.swiftcurrent.weather.Units
import me.jhot.swiftcurrent.weather.WeatherState
import me.jhot.swiftcurrent.weather.homeWeather
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The launcher: composes Home, the app list, search and settings over the session's current
 * screen. Blocking work (catalog, shortcuts, contacts, store, launches) runs on [ioDispatcher].
 * A screen lock bumps the session's reset token, which re-creates everything below the data
 * layer, so list scroll, sheets, pop-ups and typed queries are discarded, not just hidden.
 */
@Composable
fun LauncherShell(
    deps: LauncherDependencies,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    permissions: PermissionRequesterFactory = { onResult -> rememberActivityPermissionRequester(onResult) },
    state: ShellState = remember { ShellState() },
    model: ShellData = remember(deps, ioDispatcher) { ShellData(deps, ioDispatcher) },
    /** Told once the start-time notification check has decided, with whether it asked; for tests. */
    onStartChecked: (asked: Boolean) -> Unit = {},
) {
    LaunchedEffect(model) { model.run() }
    // The session tells the state about a screen-off at the moment it happens; attaching also catches up on
    // anything that happened while no shell was showing.
    DisposableEffect(state, deps.session) {
        val attached = state.attach(deps.session)
        onDispose { state.detach(deps.session, attached) }
    }
    val ready by model.ready.collectAsState()
    ApplyTheme(model, ready)
    val token by deps.session.resetToken.collectAsState()
    // Outside the token's key: a screen-off throws the screens away, not icons already loaded.
    val rowIcons = rememberRowIcons(deps, model, ioDispatcher)
    if (!ready) {
        Box(Modifier.fillMaxSize().background(Tokens.homeFill))
    } else {
        key(token) {
            // One instance for the life of the content, so a sheet stays known to it across screens.
            val density = LocalDensity.current
            val sheetPush = remember(density) {
                with(density) { SheetPush(SHEET_PUSH_GAP.toPx(), MIN_SHEET_ROOM_DP.dp.toPx()) }
            }
            CompositionLocalProvider(LocalSheetPush provides sheetPush, LocalRowIcons provides rowIcons) {
                ShellContent(deps, model, state, ioDispatcher, permissions, onStartChecked, sheetPush)
            }
        }
    }
}

/**
 * The sources search ships with; a new integration adds one here. [data] is read on every query, so
 * hidden apps, the owner's own shortcuts and the switched-off shortcuts are always current.
 */
internal fun searchSources(
    deps: LauncherDependencies,
    data: () -> LauncherData,
    apps: () -> List<AppInfo>,
    strings: SearchStrings,
    io: CoroutineDispatcher,
    agenda: AgendaFormatter,
    shortcuts: suspend () -> ShortcutSnapshot,
    events: suspend () -> EventSnapshot,
    contacts: suspend () -> ContactSnapshot,
    picked: (id: String, foldedQuery: String) -> Double = { _, _ -> 0.0 },
    askPermission: (String) -> Boolean = { false },
): List<SearchSource> {
    // One predicate for both shortcut sources, so a switch hides a shortcut wherever it would show.
    val filter = ShortcutFilter { it !in data().settings.disabledShortcuts }
    return listOf(
        AppSource(apps, { data().hiddenApps }, deps.appLauncher, strings),
        ShortcutSource(shortcuts, deps.shortcuts::launch, filter),
        UserShortcutSource(
            shortcuts = { data().userShortcuts },
            appLabel = { pkg -> apps().firstOrNull { it.packageName == pkg }?.label ?: deps.packageLabel(pkg) },
            launch = deps.userShortcuts::launch,
            filter = filter,
            // The shell publishes a new list when the installed apps or their names change.
            labelsVersion = apps,
            // A web link is also found by its address.
            addressOf = ::webLinkDisplay,
            appNameFor = ::userShortcutAppLabel,
        ),
        ContactSource(deps.contacts, contacts, deps.permissions::contactsGranted, strings, io, ContactActionFactory { launchContactAction(deps, it, askPermission) }, picked, ::readableNumber),
        EventSource(
            events, deps.permissions::calendarGranted, { data().settings.searchCalendars },
            { Instant.ofEpochMilli(deps.clock.nowMs()) }, deps.clock::zone, agenda, calendarEventActions(deps),
        ),
    )
}

/** Debug builds only. The query's length and never its text, which can be a contact's name. */
private fun logSourceTiming(name: String, ms: Long, count: Int?, query: String) {
    if (BuildConfig.DEBUG) android.util.Log.d("SearchTiming", "$name ms=$ms count=${count ?: "timeout"} qlen=${query.length}")
}

/** Opening an event is the calendar app's job, and so is any location that is a link or a place. */
private fun calendarEventActions(deps: LauncherDependencies) = object : EventActions {
    override fun open(event: AgendaEvent): LaunchOutcome = deps.startActivity(AgendaIntents.view(event, deps.clock.zone()))

    override fun launch(spec: LocationIntentSpec): LaunchOutcome = deps.startActivity(Intent(spec.action, Uri.parse(spec.uri)))
}

/**
 * Opens a contact's action. A connected app can guard the activity behind a permission this app lacks (Meet, Signal
 * and WhatsApp want CALL_PHONE for their call rows); it is asked for here, at the tap, and a refusal still launches so the
 * system's own denial becomes the usual "not allowed" message. Runs off the main thread: [askPermission] blocks.
 */
internal fun launchContactAction(deps: LauncherDependencies, spec: ContactIntentSpec, askPermission: (String) -> Boolean): LaunchOutcome {
    val intent = spec.toIntent()
    deps.permissions.permissionNeededToStart(intent)?.let { askPermission(it) }
    return deps.startActivity(intent)
}

private fun ContactIntentSpec.toIntent(): Intent {
    val uri = Uri.parse(uri)
    return Intent(action).apply {
        if (mimetype != null) setDataAndType(uri, mimetype) else data = uri
        packageName?.let { setPackage(it) }
    }
}

@Composable
private fun ShellContent(
    deps: LauncherDependencies,
    model: ShellData,
    state: ShellState,
    io: CoroutineDispatcher,
    permissions: PermissionRequesterFactory,
    onStartChecked: (Boolean) -> Unit,
    sheetPush: SheetPush,
) {
    val session = deps.session
    val screen by session.screen.collectAsState()
    val overlay by state.overlay.collectAsState()
    // The alarm list is a page of its own; only sheets over Home push the clock.
    SideEffect { sheetPush.enabled = screen == Screen.Home && overlay !is Overlay.Alarms }
    val message by state.message.collectAsState()
    val serial by state.messageSerial.collectAsState()
    val data by model.data.collectAsState()
    // With the owner's names applied: every screen below shows, sorts and searches by them.
    val apps by model.namedApps.collectAsState()
    val scope = rememberCoroutineScope()
    val failedText = stringResource(R.string.search_launch_failed)
    val noClockApp = stringResource(R.string.home_clock_no_app)
    val weatherRefreshing = stringResource(R.string.home_weather_refreshing)
    val weatherRefreshFailed = stringResource(R.string.home_weather_refresh_failed)
    val packageName = LocalContext.current.packageName
    val openSettingsPage = rememberSettingsLauncher(deps, io, state::showMessage)
    val notificationAsk = rememberNotificationAsk(deps, permissions, openSettingsPage)
    // Once per process start, with an alarm on and the permission missing: the update from a build that never
    // declared it leaves it denied, and rings then show nothing to stop them by.
    LaunchedEffect(notificationAsk) {
        val alarms = deps.alarms ?: return@LaunchedEffect
        val ask = notificationAsk ?: return@LaunchedEffect
        onStartChecked(ask.atStart { withContext(io) { alarms.anyEnabled() } })
    }

    val loadFailed by model.loadFailed.collectAsState()
    val loadFailedText = stringResource(R.string.load_failed)
    LaunchedEffect(loadFailed) { if (loadFailed) state.showMessage(ShellMessage.Error(loadFailedText)) }

    // First run: once per process, on Home, when setup was never seen and a step is still open.
    LaunchedEffect(model) {
        if (model.setupPrompted) return@LaunchedEffect
        model.setupPrompted = true
        if (model.data.value.settings.setupSeen) return@LaunchedEffect
        val open = orElse(false) {
            withContext(io) { SetupChecklist(deps.setupEnv).steps().any { !it.done } }
        }
        if (open && session.screen.value == Screen.Home) {
            session.openSetup(SetupOrigin.FirstRun)
        }
    }

    val appsByComponent = remember(apps) { apps.associateBy { it.component } }
    // The system's shortcut labels, read off the main thread and again whenever Home is shown, so a
    // favorite saved without a label (older data) still gets a real name instead of its key.
    val systemLabels by produceState(emptyMap<String, String>(), screen) {
        if (screen != Screen.Home) return@produceState
        value = orElse(value) {
            model.shortcuts().entries.associate { it.key to it.label }
        }
    }
    val unknownShortcut = stringResource(R.string.label_unknown_shortcut)
    val unknownApp = stringResource(R.string.label_unknown_app)
    val newFolder = stringResource(R.string.editor_new_folder)

    val fallbacks = LabelFallbacks(unknownApp, unknownShortcut, newFolder)
    val labels = remember(data, appsByComponent, systemLabels, fallbacks) { Labels(data, appsByComponent, systemLabels, fallbacks) }

    // Remembered here, so it is dropped with the rest of the shell's state on a lock. The agenda is refreshed whenever
    // the launcher is shown and then every minute; stored alarms are followed for as long as the shell is composed.
    val agendaController = remember(deps) { AgendaController(deps, io) }
    val agenda by agendaController.state.collectAsState()
    val enabledCalendars = data.settings.enabledCalendars
    WhileStarted(deps, enabledCalendars) { agendaController.refreshOnTicks(enabledCalendars) }
    LaunchedEffect(agendaController) { agendaController.followAlarms() }
    val weatherState by model.weather.collectAsState()
    // An unmounted overlay cannot see weather go away, so the shell closes the sheet.
    LaunchedEffect(overlay, weatherState) {
        if (overlay == Overlay.Weather && weatherState !is WeatherState.Showing) state.dismissOverlay()
    }
    // On every start, read the stored choice and the permission again: both can change in system settings while stopped.
    WhileStarted(deps) {
        val (enabled, granted) = orElse(false to false) {
            withContext(io) {
                val enabled = deps.store.load().settings.weatherEnabled
                val granted = deps.permissions.permissionGranted(Manifest.permission.ACCESS_COARSE_LOCATION)
                enabled to granted
            }
        }
        if (enabled && granted) model.refreshWeather() else model.clearWeather()
    }
    // Plain locals, so a callback keeps the values of the composition it was made in.
    // Filtered here, not in the controller, so a hide shows at once instead of at the next tick.
    val hiddenEvents = data.settings.hiddenEvents
    val agendaEvents = remember(agenda.events, hiddenEvents) { AgendaHiding.apply(agenda.events, hiddenEvents) }
    val agendaNow = agenda.now
    val agendaZone = agenda.zone
    val alarmRows = agenda.alarmRows
    val agendaFormatter = rememberAgendaFormatter()
    val locale = LocalLocale.current.platformLocale
    // Read every minute tick (the agenda state changes) and remembered on the date, so midnight updates Home.
    val weatherToday = (weatherState as? WeatherState.Showing)?.let { LocalDate.now(it.forecast.zone) }
    val weatherForHome = remember(weatherState, locale, weatherToday) {
        val showing = weatherState as? WeatherState.Showing
        if (showing != null && weatherToday != null) homeWeather(showing, weatherToday, Units.of(locale)) else null
    }
    val alarmTimeFormat = remember(locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
    val marks = remember(alarmRows, agendaZone, alarmTimeFormat) { alarmMarks(alarmRows, agendaZone, alarmTimeFormat) }
    val alarmDateFormat = remember(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale)
    }
    val eventAlarmItems = remember(alarmRows, agendaZone, alarmTimeFormat, alarmDateFormat) {
        alarmItems(alarmRows, agendaZone, alarmTimeFormat, alarmDateFormat)
    }
    // One pass gives the whole line and the part after the title, so Home can cut only the title.
    val nextLine = remember(agendaFormatter, agendaEvents, agendaNow, agendaZone, agenda.calendarGranted) {
        if (agenda.calendarGranted) agendaFormatter.nextLineParts(agendaEvents, agendaNow, agendaZone) else null
    }
    val nextEvent = nextLine?.text
    val nextEventTail = nextLine?.tail.orEmpty()

    // Read by the gate at each launch, which can outlive the composition it was made in.
    val currentFailedText by rememberUpdatedState(failedText)
    val currentIo by rememberUpdatedState(io)
    val currentState by rememberUpdatedState(state)
    // Unkeyed: nothing may open a second gate while a launch is in flight.
    val gate = remember {
        LaunchGate(scope, { currentIo }, { currentFailedText }, { currentState.showMessage(ShellMessage.Error(it)) })
    }
    val launcher = remember(deps, model) {
        Launcher(deps, gate, { model.data.value.userShortcuts }, { model.data.value.settings.learnFromPicks }, { currentFailedText })
    }

    val itemActions = remember(deps, model) {
        ItemActions(
            scope = scope,
            io = { currentIo },
            update = model::update,
            userShortcuts = deps.userShortcuts,
            shortcuts = deps.shortcuts,
            readShortcuts = { model.shortcuts().entries },
            invalidateShortcuts = { model.shortcutIndex.invalidate() },
            onNotice = { currentState.showMessage(ShellMessage.Notice(it)) },
        )
    }
    val eventActions = remember(deps, model, launcher, notificationAsk) {
        EventOverlayActions(
            scope = scope,
            io = { currentIo },
            alarms = deps.eventAlarms,
            launcher = launcher,
            description = { deps.calendar.description(it) },
            startActivity = { deps.startActivity(it) },
            onNotice = { currentState.showMessage(ShellMessage.Notice(it)) },
            afterSave = { notificationAsk?.afterSave() },
        )
    }

    val gestureTargets = remember { HomeGestureTargets() }

    // The card opens beside the row it came from; an entry that is not a Home row (a folder inside a pop-up) has no anchor.
    // One short tick when a gesture or a tapped folder opens something, at the owner's chosen strength.
    fun gestureTick() {
        if (data.settings.haptics) deps.haptics.gesture(data.settings.gestureHaptic)
    }

    fun openPopup(entry: Entry) = state.openPopup(entry, gestureTargets.boundsOf(entry))

    // The menu of an app seen anywhere (app list, search, inside another sheet): its own pop-up if it is a favorite, else its shortcuts.
    fun openAppMenu(entry: Entry, bounds: Rect?) {
        val component = (entry.target as? Target.App)?.component ?: return
        state.openPopup(Favorites.menuEntry(data, component), bounds)
    }

    // Launching from a menu opened over Search ends the search; anywhere else this does nothing.
    fun leaveSearch() {
        if (session.screen.value == Screen.Search) session.navigate(Screen.Home)
    }

    fun activate(entry: Entry) {
        when (val action = tapAction(entry)) {
            // A menu opened over Search ends the search, but only once the launch worked: a failed one keeps the query.
            is TapAction.Launch -> { state.dismissOverlay(); launcher.app(action.component, ::leaveSearch) }
            is TapAction.LaunchShortcut -> { state.dismissOverlay(); launcher.run(::leaveSearch) { launcher.shortcut(action.key) } }
            TapAction.OpenPopup -> { gestureTick(); openPopup(entry) }
        }
    }

    // The editor reloads the store once when it opens, so its first edit already writes the current
    // list; opening only has to remember what is being edited.
    fun openEditor(target: EditorTarget) {
        state.openEditor(target)
        session.navigate(Screen.Editor)
    }

    fun appDetails(pkg: String = packageName) = appDetailsIntent(pkg)

    // The list keeps its scroll across a trip to Settings; a new visit from Home starts at the top.
    val listState = remember(state.listVisit) { LazyListState() }

    val scrubTaps = remember {
        ScrubTapHandler(
            detector = DoubleTapDetector(ViewConfiguration.getDoubleTapTimeout().toLong()),
            lock = deps.lock,
            session = session,
            nowMs = deps.clock::nowMs,
            onLockResult = {
                when (it) {
                    LockResult.ServiceDisabled -> state.showMessage(ShellMessage.LockNeedsService)
                    LockResult.Failed -> state.showMessage(ShellMessage.LockFailed)
                    LockResult.Locked -> Unit
                }
            },
        )
    }

    // Keyed under the reset token with the rest of ShellContent, so a lock drops a scrub in progress.
    val edgeScrub = remember { EdgeScrub() }
    val edgeSwipe = remember { EdgeSwipe(edgeScrub, session) }

    val clockFlow = remember(deps) { deps.clock.clockText() }
    val dateFlow = remember(deps) { deps.clock.dateText() }
    val clock = lifecycleText(clockFlow)
    val date = lifecycleText(dateFlow)

    val ctx by deps.contextState.collectAsState()
    val rows = remember(data.favorites, data.userShortcuts, appsByComponent, systemLabels, ctx) {
        HomeRows.build(
            data.favorites.filter { ConditionEval.shown(it, ctx) }, installed = { it in appsByComponent }, labelFor = labels::of,
            archived = { appsByComponent[it]?.archived == true },
        )
    }

    val cover = remember { HomeCover() }
    // A see-through page shows the wallpaper itself, so nothing solid may lie under the whole shell.
    Box(Modifier.fillMaxSize().then(if (Tokens.wallpaper == null) Modifier.background(Tokens.background) else Modifier)) {
        // Home stays composed under the other screens so a closing list slides off it, but it is
        // hidden from accessibility and its gestures are off while anything covers it.
        val hidden = Modifier.clearAndSetSemantics { }
        val faded = Modifier.graphicsLayer {
            alpha = if (Tokens.wallpaper == null || screen == Screen.Home) 1f else 1f - cover.amount()
        }
        Box(faded.then(if (screen == Screen.Home) Modifier else hidden)) {
            HomeGestureHost(
                // The tick marks the drag becoming one that opens search or the shade; they open on the lift.
                onArmed = { gestureTick() },
                onSearch = { session.navigate(Screen.Search) },
                onAppList = { state.nextListVisit(); session.navigate(Screen.AppList) },
                onItemPopup = { entry -> gestureTick(); openPopup(entry) },
                targets = gestureTargets,
                // The tick is the moment the long press registers, before the sheet has drawn.
                onItemLongPress = { entry -> gestureTick(); state.openActionSheet(entry) },
                enabled = ShellState.gesturesEnabled(screen, overlay),
                edge = edgeSwipe,
                // Best effort: the call can do nothing, and the tick has already played when the pull armed.
                onShade = { deps.expandNotifications() },
            ) {
                HomeScreen(
                    state = HomeUiState(clock = clock, date = date, nextEvent = nextEvent, favorites = rows, anyStored = data.favorites.isNotEmpty(), nextEventTail = nextEventTail, weather = weatherForHome),
                    // Without the alarm logic (a fake with none) there is no list to open.
                    onClock = { if (deps.alarms != null) state.openAlarms() },
                    onClockHold = {
                        gestureTick()
                        launcher.run { deps.clockApp()?.let(deps::startActivity) ?: LaunchOutcome.Failed(noClockApp) }
                    },
                    // Without calendar access there is no agenda to show, so the tap offers to grant it.
                    onAgenda = { if (agenda.calendarGranted) state.openAgenda() else state.showMessage(ShellMessage.CalendarNeedsAccess) },
                    onWeather = { if (weatherState is WeatherState.Showing) state.openWeather() },
                    onWeatherHold = {
                        gestureTick()
                        state.showMessage(ShellMessage.Notice(weatherRefreshing))
                        scope.launch {
                            // Null: overtaken or switched off, so there is nothing to report. Stale is the old forecast served after a failed fetch.
                            val result = model.refreshWeather(force = true)
                            val failed = result is WeatherState.Unavailable || (result is WeatherState.Showing && result.stale)
                            if (failed) state.showMessage(ShellMessage.Notice(weatherRefreshFailed))
                        }
                    },
                    onItem = ::activate,
                    onAddFavorites = { openEditor(EditorTarget.Favorites) },
                    bottomGapDp = HomeSpacing.clamp(data.settings.bottomGapDp).toFloat(),
                    sheetPush = sheetPush,
                )
            }
        }
        // Home swallows Back: a launcher has nowhere to go back to.
        BackHandler(enabled = screen == Screen.Home && overlay == Overlay.None) {}

        CompositionLocalProvider(LocalHomeCover provides cover) {
            when (screen) {
                Screen.Home -> Unit
                Screen.AppList -> Layer {
                    val sections = remember(apps, data.hiddenApps, data.settings.sortByUsage) {
                        AppSections.build(apps, data.hiddenApps, deps.usage.counts(), data.settings.sortByUsage)
                    }
                    OverWallpaper {
                        AppListScreen(
                            sections = sections,
                            onLaunch = {
                                // Marked on success only: a failed or dropped launch leaves nothing to come back from.
                                launcher.app(it.component) { session.markListLaunch(SystemClock.elapsedRealtime()) }
                                session.navigate(Screen.Home)
                            },
                            onSearch = { session.navigate(Screen.Search) },
                            onSettings = { state.openSettings(SettingsRoute.Root); session.navigate(Screen.Settings) },
                            onScrubTap = scrubTaps::onScrubTap,
                            // Navigating away removes the screen from composition, so a list slid off to the right does not linger over Home.
                            onClose = { session.navigate(Screen.Home) },
                            // The sheet for this app: the same one a favorite has, with add/remove favorite in place of editing them all.
                            onLongPress = { app ->
                                gestureTick()
                                state.openActionSheet(Entry(app.component, Target.App(app.component)), fromList = true)
                            },
                            // A swipe right shows the app's menu, as in search, lined up with the row.
                            onSwipeRight = { app, bounds ->
                                gestureTick()
                                openAppMenu(Entry(app.component, Target.App(app.component)), bounds)
                            },
                            state = listState,
                            haptics = data.settings.haptics,
                            onTick = { deps.haptics.scrub(data.settings.scrubHaptic) },
                            edgeScrub = edgeScrub,
                        )
                    }
                }
                Screen.Search -> Layer(enter = true) {
                    OverWallpaper {
                        SearchHost(
                            deps = deps, model = model, io = io, permissions = permissions,
                            // The app's menu over the search: its own pop-up if it is a favorite, else its shortcuts.
                            onAppMenu = { component, bounds ->
                                gestureTick()
                                openAppMenu(Entry(component, Target.App(component)), bounds)
                            },
                            onClose = { session.navigate(Screen.Home) },
                            onCloseArmed = { gestureTick() },
                            onOpenSettings = { launcher.intent(appDetails()) },
                            onSettings = { state.openSettings(SettingsRoute.Search, fromSearch = true); session.navigate(Screen.Settings) },
                            contactsDenied = !agenda.contactsGranted,
                        )
                    }
                }
                Screen.Editor -> {
                    val target by state.editorTarget.collectAsState()
                    val t = target
                    if (t == null) {
                        // Nothing to edit (the state was lost): leave rather than show a layer that eats every touch.
                        LaunchedEffect(Unit) { session.navigate(Screen.Home) }
                    } else Layer {
                        EditorHost(
                            deps = deps, model = model, io = io, target = t, apps = apps, permissions = permissions,
                            labelFor = labels::of,
                            onMessage = state::showMessage,
                            openSettings = openSettingsPage,
                            onSelectHiddenApps = {
                                state.closeEditor()
                                state.openSettings(SettingsRoute.HiddenApps)
                                session.navigate(Screen.Settings)
                            },
                            onClose = { state.closeEditor(); session.navigate(Screen.Home) },
                        )
                    }
                }
                Screen.Setup -> Layer {
                    SetupHost(
                        deps = deps, io = io, permissions = permissions, onMessage = state::showMessage,
                        onFinish = {
                            if (session.setupOrigin == SetupOrigin.FirstRun) {
                                // Done and Skip both mean the owner has seen it, so it is not offered again.
                                scope.launch { model.update { it.copy(settings = it.settings.copy(setupSeen = true)) } }
                                session.navigate(Screen.Home)
                            } else {
                                state.openSettings(SettingsRoute.Advanced)
                                session.navigate(Screen.Settings)
                            }
                        },
                    )
                }
                Screen.Settings -> Layer {
                    val nav = remember { state.settingsNav() }
                    SettingsHost(
                        deps = deps, model = model, io = io, nav = nav, permissions = permissions,
                        appearanceScroll = state.appearanceScroll,
                        onExit = { state.leaveSettings(session) },
                        onFavorites = { openEditor(EditorTarget.Favorites) },
                        onSetup = { state.openSettings(SettingsRoute.Advanced); session.openSetup(SetupOrigin.Settings) },
                        onMessage = state::showMessage,
                        homePreview = HomeUiState(clock = clock, date = date, nextEvent = nextEvent, favorites = rows, anyStored = data.favorites.isNotEmpty(), nextEventTail = nextEventTail, weather = weatherForHome),
                    )
                }
            }
        }

        val agendaUp = overlay == Overlay.Agenda || overlay is Overlay.EventAlarm ||
            overlay is Overlay.EventHide
        // Asked as the agenda opens, so an open event has all its app chips from the start.
        val sendTargets by produceIo(emptySet<String>(), io, agendaUp) {
            if (!agendaUp) {
                emptySet()
            } else {
                EventSendActions.all.mapNotNull { it.packageName }.filter(deps::isInstalled).toSet()
            }
        }
        // One call for the agenda and the sheets opened from it, so it stays visible under them and keeps its scroll.
        if (agendaUp) {
            val days = remember(agendaFormatter, agendaEvents, agendaNow, agendaZone) {
                agendaFormatter.days(agendaEvents, agendaNow, agendaZone)
            }
            AgendaSheet(
                days = days,
                onNewEvent = { date -> state.dismissOverlay(); launcher.intent(AgendaIntents.newEvent(date, agendaZone)) },
                onDismiss = state::dismissOverlay,
                now = agendaNow,
                zone = agendaZone,
                alarms = marks,
            ) { event ->
                EventExpansion(
                    event = event,
                    io = io,
                    readDescription = { deps.calendar.description(it) },
                    actions = eventActions,
                    sendTargets = sendTargets,
                    title = agendaFormatter.title(event),
                    alarms = eventAlarmItems[event.key].orEmpty(),
                    // Without the alarm logic (a fake with no clock) there is nothing to make one with.
                    canAlarm = deps.eventAlarms != null,
                    zone = agendaZone,
                    locale = locale,
                    onOpenInCalendar = { state.dismissOverlay(); launcher.intent(AgendaIntents.view(event, agendaZone)) },
                    onLaunching = state::dismissOverlay,
                    onAddAlarm = { state.openEventAlarm(event) },
                    onEditAlarm = { id ->
                        val timing = when (val rule = alarmRows.firstOrNull { it.id == id }?.rule) {
                            is Rule.EventOffset -> EventTiming.BeforeStart(rule.minutes)
                            is Rule.EventFixed -> EventTiming.At(rule.at)
                            else -> null
                        }
                        if (timing != null) state.openEventAlarm(event, id, timing)
                    },
                    onHide = { state.openEventHide(event) },
                )
            }
        }
        when (val o = overlay) {
            Overlay.None -> Unit
            is Overlay.Popup -> PopupOverlay(
                overlay = o,
                data = data,
                io = io,
                readShortcuts = { model.shortcuts().entries },
                labelOf = labels::of,
                onDismiss = state::dismissTop,
                // A folder opens over this sheet, lined up with its line; anything else launches.
                // A folder ticks on a tap as it does on a swipe.
                onEntry = { e, bounds -> if (e.target is Target.Folder) { gestureTick(); state.openPopup(e, bounds) } else activate(e) },
                // An app's own menu over this one: its pop-up if it is a favorite, else its shortcuts.
                onEntrySwipe = { e, bounds -> gestureTick(); openAppMenu(e, bounds) },
                onShortcut = { shortcut -> state.dismissOverlay(); launcher.run(::leaveSearch) { launcher.shortcut(shortcut.id) } },
                onEdit = ::openEditor,
                // A line in a menu may exist nowhere else, so its icon is changed from here.
                onLongPress = { e -> gestureTick(); state.openChangeIcon(e) },
            )
            // Drawn above, under whatever is opened from it.
            Overlay.Agenda -> Unit
            // Only while weather is showing; the effect above closes the sheet when it stops.
            Overlay.Weather -> (weatherState as? WeatherState.Showing)?.let { showing ->
                // Taken once as the sheet opens, so the rows do not shift on a minute tick.
                val openedAt = remember(overlay) { Instant.ofEpochMilli(deps.clock.nowMs()) }
                WeatherOverlay(
                    state = showing,
                    units = Units.of(locale),
                    now = openedAt,
                    loadSeries = { forecast -> withContext(io) { deps.weather.series(forecast) } },
                    onDismiss = state::dismissOverlay,
                )
            }
            is Overlay.EventHide -> EventHideOverlay(
                overlay = o,
                title = agendaFormatter.title(o.event),
                onHide = { hidden ->
                    // The edit suspends and the sheet's callbacks do not; the agenda is back as the choice is made.
                    scope.launch { model.update { SettingsEdits.hideEvent(it, hidden) } }
                    state.openAgenda()
                },
                onCancel = state::openAgenda,
            )
            is Overlay.EventAlarm -> EventAlarmOverlay(
                overlay = o,
                actions = eventActions,
                now = agendaNow,
                zone = agendaZone,
                onShowAgenda = state::openAgenda,
            )
            is Overlay.Alarms -> deps.alarms?.let { alarms ->
                AlarmsOverlay(
                    overlay = o,
                    presenter = alarms,
                    scope = scope,
                    io = io,
                    now = { Instant.ofEpochMilli(deps.clock.nowMs()) },
                    zone = deps.clock.zone(),
                    onMessage = { state.showMessage(ShellMessage.Notice(it)) },
                    onDismiss = state::dismissOverlay,
                    onEditorClosed = { state.openAlarms() },
                    onSettings = {
                        state.openSettings(SettingsRoute.Alarms, fromAlarms = true)
                        session.navigate(Screen.Settings)
                    },
                    system = deps.alarmSystem,
                    notifications = notificationAsk,
                    openSettings = openSettingsPage,
                    onTick = { if (data.settings.haptics) deps.haptics.scrub(data.settings.scrubHaptic) },
                )
            }
            is Overlay.Rename -> RenameOverlay(
                overlay = o,
                data = data,
                default = labels.defaultOf(o.entry),
                actions = itemActions,
                context = ctx,
                deps = deps,
                io = io,
                requestPermission = rememberConditionPermission(deps, permissions, state::showMessage),
                openSettings = openSettingsPage,
                onDismiss = state::dismissOverlay,
            )
            is Overlay.ChangeIcon -> ChangeIconOverlay(
                overlay = o,
                data = data,
                label = labels.of(o.entry),
                actions = itemActions,
                deps = deps,
                io = io,
                onDismiss = state::dismissTop,
            )
            is Overlay.ActionSheet -> ActionSheetOverlay(
                overlay = o,
                data = data,
                label = labels.of(o.entry),
                actions = itemActions,
                io = io,
                onDismiss = state::dismissOverlay,
                onEditFavorites = { openEditor(EditorTarget.Favorites) },
                onRename = { state.openRename(it) },
                onChangeIcon = { state.openChangeIcon(it) },
                onAppInfo = { launcher.intent(appDetails(ComponentKey(it).packageName)) },
            )
        }

        message?.let { m ->
            ShellMessageBar(
                message = m,
                serial = serial,
                onAction = {
                    if (m == ShellMessage.LockNeedsService) launcher.intent(accessibilitySettingsIntent())
                    if (m == ShellMessage.CalendarNeedsAccess) launcher.intent(appDetails())
                    state.dismissMessage()
                },
                onDismiss = state::dismissMessage,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(SteadyInsets.systemBars)
                    .padding(Tokens.pageGutter),
            )
        }
    }
}

/**
 * A full-screen layer that takes every touch, so nothing under it (Home's rows) can be tapped through it.
 * With [enter] it eases in (fade and a short rise) instead of appearing in one frame.
 */
@Composable
private fun Layer(enter: Boolean = false, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(!enter) }
    LaunchedEffect(Unit) { shown = true }
    val progress by animateFloatAsState(if (shown) 1f else 0f, tween(LAYER_ENTER_MS), label = "layer-enter")
    LocalHomeCover.current.Report(remember { { progress } })
    // No rise over a wallpaper: it would show the top edge of the dimming.
    val rise = if (Tokens.wallpaper != null) 0f else with(LocalDensity.current) { LAYER_RISE.toPx() }
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = progress; translationY = (1f - progress) * rise }
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
    ) {
        content()
    }
}

private const val LOOK_SETTLE_MS = 300L
private val SHEET_PUSH_GAP = 8.dp
private const val LAYER_ENTER_MS = 180
private val LAYER_RISE = 32.dp

@Composable
private fun SearchHost(
    deps: LauncherDependencies,
    model: ShellData,
    io: CoroutineDispatcher,
    permissions: PermissionRequesterFactory,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onSettings: () -> Unit,
    contactsDenied: Boolean,
    onAppMenu: (component: String, bounds: Rect) -> Unit = { _, _ -> },
    onCloseArmed: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val resources = LocalContext.current.resources
    val askPermission = rememberBlockingPermission(permissions)
    val agenda = rememberAgendaFormatter()
    // Taken once each time search opens, so no keystroke waits on a read and a pick made now
    // reorders the next search, not this one. Reading the in-memory picks is no I/O.
    val settings = remember(deps) { model.data.value.settings }
    val options = remember(deps) {
        RankingOptions(
            settings.appsFirst,
            settings.contactsFirst,
            if (settings.learnFromPicks) deps.usage.picks().at(deps.clock.nowMs()) else null,
        )
    }
    val sources = remember(deps, io, resources, askPermission, agenda, options) {
        searchSources(deps, { model.data.value }, { model.namedApps.value }, ResourceSearchStrings(resources), io, agenda, model.shortcutIndex::get, model.eventIndex::get, model.contactIndex::get, { id, q -> options.learned?.score(id, q) ?: 0.0 }, askPermission)
    }
    // Taken with the options and for the same reason: a pick made now shows in the next open's list, not this one's.
    val recentIds = remember(deps) { if (settings.learnFromPicks) deps.usage.recents() else emptyList() }
    val recentOwnerIds = remember(deps) { if (settings.learnFromPicks) deps.usage.recentOwners() else emptyMap() }
    val context = LocalContext.current

    // Opens a web search in the engine's browser. Performed off the main thread, so the package lookup may block.
    fun openInEngine(webScope: Scope.Web, url: String) = openWeb(
        url,
        Engines.browser(model.data.value.settings, webScope.bang),
        deps::startActivity,
        installed = { deps.packageLabel(it) != null },
        // Undispatched, so search closing cannot cancel the write before update() shields it.
        forget = { gone ->
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                model.update { SettingsEdits.forgetBrowser(it, webScope.bang, gone) }
            }
        },
    )
    val engine = remember(sources, options, recentIds) {
        SearchEngine(
            sources, options = { options }, recents = { recentIds }, recentOwners = { recentOwnerIds }, defaultApps = { systemDefaultApps(context) },
            hidden = { model.data.value.settings.hiddenContactActions.mapTo(HashSet()) { ContactHiding.key(it.contact, it.action) } },
            compute = Dispatchers.Default,
            onSourceTiming = ::logSourceTiming,
            webRow = { webScope, text ->
                val engineName = webScope.name ?: resources.getString(labelOf(webScope))
                webSearchRow(webScope, text, { resources.getString(R.string.search_web_row, engineName, it) }) { openInEngine(webScope, it) }
            },
            suggestions = WebSuggestions(deps.suggestions, enabled = { model.data.value.settings.webSuggestions }),
            suggestionRow = { webScope, suggestion -> webSuggestionRow(webScope, suggestion) { openInEngine(webScope, it) } },
        )
    }
    // The banner follows the shortcut index. Until its first read it is not shown, which is the common case.
    val shortcutState by model.shortcutIndex.state.collectAsState()
    val access = remember(shortcutState) { model.shortcutIndex.peek()?.access ?: ShortcutAccess.Granted }

    fun reload() {
        scope.launch {
            model.prefetchSearchIndexes()
        }
    }
    val indexes by remember(model) { model.searchStatus }.collectAsState(emptyList())
    SearchScreen(
        loadingIndexes = indexes.filter { it.status == IndexStatus.Loading }.map { it.index },
        failedIndexes = indexes.filter { it.status == IndexStatus.Failed(hasPrevious = false) }.map { it.index },
        onRetryIndex = { scope.launch { model.retry(it) } },
        engine = engine,
        scopes = remember(settings) { Engines.scopes(settings) },
        hintCursor = model.hintCursor,
        access = access,
        onClose = onClose,
        onCloseArmed = onCloseArmed,
        contactsDenied = contactsDenied,
        refresh = ::reload,
        dispatcher = io,
        onOpenSettings = onOpenSettings,
        onSettings = onSettings,
        onResultMenu = { r, bounds -> (r.payload as? ResultPayload.App)?.let { onAppMenu(it.component, bounds) } },
        onHideAction = { owner, action ->
            // The label and name are kept as they read now: a hidden way is in no result to read them from later.
            val hide = HiddenContactAction(owner.id, action.recentId ?: return@SearchScreen, owner.label, action.label)
            model.update { SettingsEdits.hideContactAction(it, hide) }
        },
        onPicked = { r, action, q ->
            // What was searched on the web is neither kept in recents nor learned from.
            if (r.kind == Kind.Web) return@SearchScreen
            when {
                // Ranking learns the row's owner; the action is kept beside it so recents can offer it again.
                // A row that has an owner is itself the action's identity when the action names none (a shortcut
                // tapped in recents), or recents would swap it for its owner.
                settings.learnFromPicks ->
                    deps.usage.recordPick(r.ownerId ?: r.id, r.kind, q, action.recentId ?: r.id.takeIf { r.ownerId != null })
                // Still counted for the app list's order, without being kept as a pick.
                r.kind == Kind.App -> (r.payload as? ResultPayload.App)?.let { deps.usage.record(it.component, learn = false) }
            }
        },
    )
}

/**
 * Hosts the shared editor over favorites or one favorite's pop-up. Edits are written as they are
 * made (through [ShellData.update], in order); closing returns Home, which reloads the store.
 */
@Composable
private fun EditorHost(
    deps: LauncherDependencies,
    model: ShellData,
    io: CoroutineDispatcher,
    target: EditorTarget,
    apps: List<AppInfo>,
    permissions: PermissionRequesterFactory,
    labelFor: (Entry) -> String,
    onMessage: (ShellMessage) -> Unit,
    openSettings: (Intent) -> Unit,
    onSelectHiddenApps: () -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val shortcuts by produceState<List<ShortcutEntry>?>(null) {
        value = orElse(emptyList()) {
            model.shortcuts().entries
        }
    }
    val loaded = shortcuts
    val strings = rememberEditorStrings()
    // What the shell handed down can predate edits made before an activity recreation. Reload the
    // store once on entry and build from the result, so the first edit cannot write the old list back.
    var restored by remember(target) { mutableStateOf<LauncherData?>(null) }
    val unreadable = stringResource(R.string.editor_load_failed)
    LaunchedEffect(target) {
        // One retry; if the store still cannot be read the editor stays shut, since building it on the
        // data Home already had would let its first edit overwrite anything saved since.
        if (model.reloadDataStrictly() || model.reloadDataStrictly()) {
            restored = model.data.value
        } else {
            onMessage(ShellMessage.Notice(unreadable))
            onClose()
        }
    }
    // Read at call time: the editor state is built once, but dimming must follow the live context.
    val ctx by deps.contextState.collectAsState()
    val data = restored
    if (loaded == null || data == null) {
        // The shortcuts and the store are read off the main thread; nothing is editable until both are in.
        Box(Modifier.fillMaxSize().background(Tokens.surface))
        return
    }
    // A user shortcut whose app is gone can only be named by the package manager.
    val goneShortcutLabels by rememberPackageLabels(
        deps, io,
        data.userShortcuts.map { it.appPackage }.filter { p -> apps.none { it.packageName == p } },
    )
    // The shortcuts the owner made; one made while the editor is open is added to the live state instead.
    val userCandidates = remember(data.userShortcuts, apps, goneShortcutLabels) {
        data.userShortcuts.filter { userShortcutKey(it.id) !in data.settings.disabledShortcuts }
            .mapNotNull { u ->
                val app = apps.firstOrNull { it.packageName == u.appPackage }?.label ?: goneShortcutLabels[u.appPackage]
                    ?: return@mapNotNull null
                ShortcutCandidate(userShortcutKey(u.id), u.label, userShortcutAppLabel(u, app))
            }
    }
    val popupEntry = EditorSession.popupEntry(data, apps, target)
    if (target is EditorTarget.Popup && popupEntry == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val density = LocalDensity.current
    val insets = SteadyInsets.systemBars
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val capacity = homeMetrics(
            heightDp = maxHeight.value,
            topInsetDp = with(density) { insets.getTop(density).toDp().value },
            bottomInsetDp = with(density) { insets.getBottom(density).toDp().value },
            fontScale = density.fontScale,
            bottomGapDp = HomeSpacing.clamp(data.settings.bottomGapDp).toFloat(),
        ).let { me.jhot.swiftcurrent.ui.home.FavoritesCapacity.maxRows(it) }

        // Built once from the data reloaded on entry and kept: a handled configuration change must
        // not rebuild it from older data.
        val session = remember(target, loaded, data) {
            EditorSession(
                scope, model::update, data, apps, loaded, userCandidates, deps.usage.counts(), popupEntry, capacity, strings,
                isInactive = { !ConditionEval.shown(it, ctx) },
            )
        }
        val state = session.state
        var picking by remember { mutableStateOf(false) }
        var pickable by remember { mutableStateOf<List<Creator>?>(null) }
        val onMade: suspend (UserShortcut) -> Unit = { made ->
            val app = apps.firstOrNull { it.packageName == made.appPackage }?.label
                ?: withContext(io) { deps.packageLabel(made.appPackage) } ?: made.appPackage
            state.addShortcutCandidate(ShortcutCandidate(userShortcutKey(made.id), made.label, userShortcutAppLabel(made, app)), select = popupEntry != null)
        }
        val create = rememberShortcutCreator(deps, model, io, onMessage, onMade)
        var webLinkFor by rememberSaveable(stateSaver = WebLinkCreatorSaver) { mutableStateOf<Creator?>(null) }
        LaunchedEffect(picking) {
            if (picking && pickable == null) {
                pickable = orElse(emptyList()) {
                    withContext(io) { deps.creators.creators() }
                }
            }
        }
        // Held by id (savable): the row is looked up in the live state, which is rebuilt after a recreation.
        var renameId by rememberSaveable { mutableStateOf<String?>(null) }
        val askPermission = rememberConditionPermission(deps, permissions, onMessage)
        ItemEditor(
            state = state,
            mode = if (popupEntry == null) Mode.Favorites else Mode.Popup,
            onDone = onClose,
            title = if (popupEntry == null) strings.titleFavorites else strings.titlePopupFor(labelFor(popupEntry)),
            ownShortcutsSubtitle = { pkg ->
                loaded.filter { it.packageName == pkg }.joinToString(", ") { it.label }.ifEmpty { null }
            },
            onAddShortcut = { picking = true },
            // A new folder asks for its name at once; dismissing keeps the default.
            onCreateFolder = { renameId = it.id },
            onRename = { renameId = it.id },
            onSelectHiddenApps = onSelectHiddenApps,
        )
        renameId?.let { id ->
            val entry = state.entries.firstOrNull { it.id == id }
            if (entry == null) {
                // The reloaded store no longer has the row: close rather than ask to name nothing.
                LaunchedEffect(id) { renameId = null }
            } else {
                val default = state.defaultLabelOf(entry)
                fun rename(text: String) {
                    renameId = null
                    session.rename(entry, text)
                }
                RenameSheet(
                    currentLabel = state.labelOf(entry),
                    defaultLabel = default,
                    onSave = { rename(ItemActions.savedText(it, default)) },
                    onReset = { rename("") },
                    onDismiss = { renameId = null },
                    // Only the favorites list holds top-level favorites; a pop-up's rows cannot carry conditions.
                    conditions = entry.conditions.takeIf { popupEntry == null },
                    context = ctx,
                    onConditionsChange = { list ->
                        renameId = null
                        session.setConditions(id, list)
                    },
                    loadPairedDevices = { deps.bluetooth.paired() },
                    loadModes = { deps.meldModes.modes() },
                    loadWifi = { WifiChoices(deps.wifi.current(), deps.seenNetworks.names(), deps.wifi.problem()) },
                    forgetNetwork = deps.seenNetworks::forget,
                    wifiProblem = deps.wifi::problem,
                    onRefresh = deps::refreshContext,
                    onOpenLocationSettings = { openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
                    requestPermission = askPermission,
                    io = io,
                )
            }
        }
        if (picking) {
            CreatorPicker(
                creators = pickable,
                onPick = { picking = false; if (it.isLink) webLinkFor = it else create(it) },
                onDismiss = { picking = false },
                iconFor = { c -> withContext(io) { deps.creators.icon(c) } },
            )
        }
        WebLinkHost(webLinkFor, deps, model, io, onMessage, onMade, onDismiss = { webLinkFor = null })
    }
}

/**
 * What the edit sheet calls before offering a condition kind: answers true at once when the permission
 * is already held, else asks the system. A grant re-reads the context, so the new kind's state is known
 * before the favorite is saved; a denial says why nothing was added.
 */
@Composable
internal fun rememberConditionPermission(
    deps: LauncherDependencies,
    permissions: PermissionRequesterFactory,
    onMessage: (ShellMessage) -> Unit,
): (String, (Boolean) -> Unit) -> Unit {
    val pending = remember { mutableMapOf<String, (Boolean) -> Unit>() }
    val bluetoothDenied = stringResource(R.string.conditions_bluetooth_denied)
    val meldDenied = stringResource(R.string.conditions_meld_denied)
    val wifiDenied = stringResource(R.string.conditions_wifi_denied)
    val requester = permissions { permission, granted ->
        val answer = pending.remove(permission)
        if (answer != null) {
            if (granted) {
                deps.refreshContext()
            } else {
                val notice = when (permission) {
                    DefaultMeldModes.PERMISSION -> meldDenied
                    Manifest.permission.ACCESS_FINE_LOCATION -> wifiDenied
                    else -> bluetoothDenied
                }
                onMessage(ShellMessage.Notice(notice))
            }
            answer(granted)
        }
    }
    return remember(requester) {
        { permission, answer ->
            if (deps.permissions.permissionGranted(permission)) {
                // Meld announces no new, renamed or deleted inactive mode, so the known set may be stale.
                deps.refreshContext()
                answer(true)
            } else {
                pending[permission] = answer
                if (permission == Manifest.permission.ACCESS_FINE_LOCATION) {
                    requester.request(permission, Manifest.permission.ACCESS_COARSE_LOCATION)
                } else {
                    requester.request(permission)
                }
            }
        }
    }
}

/**
 * Asks for a permission and waits for the answer, for a caller that is already off the main thread and has to know
 * before it goes on (a launch that fails without it). The dialog is shown from the main thread; with no answer in
 * [ANSWER_WAIT_MS] (the screen went away) the wait ends as a refusal.
 */
@Composable
private fun rememberBlockingPermission(permissions: PermissionRequesterFactory): (String) -> Boolean {
    val waiting = remember { java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CompletableFuture<Boolean>>() }
    val requester = permissions { permission, granted -> waiting.remove(permission)?.complete(granted) }
    return remember(requester) {
        { permission ->
            val answer = java.util.concurrent.CompletableFuture<Boolean>()
            waiting[permission] = answer
            android.os.Handler(android.os.Looper.getMainLooper()).post { requester.request(permission) }
            try {
                answer.get(ANSWER_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (e: java.util.concurrent.TimeoutException) {
                waiting.remove(permission)
                false
            }
        }
    }
}

private const val ANSWER_WAIT_MS = 120_000L

/** Latest value of a text flow, collected only while the activity is at least started. */
@Composable
private fun lifecycleText(flow: Flow<String>): String {
    var text by remember { mutableStateOf("") }
    WhileStarted(flow) { flow.collect { text = it } }
    return text
}

/** The icons for the chosen style, emptied by making a new one whenever something installed or stored changes. */
@Composable
private fun rememberRowIcons(deps: LauncherDependencies, model: ShellData, io: CoroutineDispatcher): RowIcons {
    val data by model.data.collectAsState()
    // An update can change an app's icon and nothing else about it.
    // A broken change flow only costs the refresh, as it does for the app list itself.
    val installs by produceState(0, deps) { deps.catalog.changes.catch {}.collect { value++ } }
    val republished by produceState(0, deps) { deps.shortcuts.changes.catch {}.collect { value++ } }
    val size = with(LocalDensity.current) { Tokens.rowIconSize.roundToPx() }
    val settings = data.settings
    val choice = IconChoice(RowIconStyle.of(settings.rowIcons), settings.iconPack, settings.tintIconPack)
    return remember(deps, choice, size, installs, republished, data.userShortcuts, data.icons) {
        RowIcons(choice, deps.rowIcons, size, io, data.icons, data.userShortcuts)
    }
}

/** Puts the chosen colors in use, before anything under the shell reads them. */
@Composable
private fun ApplyTheme(model: ShellData, ready: Boolean) {
    val settings = model.data.collectAsState().value.settings
    val context = LocalContext.current
    // A new wallpaper recreates the activity, so reading the system colors once per context is enough.
    val palette = remember(settings.theme, settings.dot, context) {
        Themes.palette(settings.theme, settings.dot) { Themes.materialYou(context) }
    }
    val shown = remember(palette, settings.background, settings.darkText) {
        Backgrounds.apply(palette, settings.background, settings.darkText)
    }
    val dim = if (settings.darkText) settings.veil else settings.dim
    val wallpaper = remember(settings.background, dim, settings.pageDim) {
        Backgrounds.wallpaper(settings.background, dim, settings.pageDim)
    }
    // Until the settings are read these are only the defaults, which would paint over the stored look the activity set.
    if (ready) {
        if (Tokens.palette != shown) Tokens.palette = shown
        if (Tokens.wallpaper != wallpaper) Tokens.wallpaper = wallpaper
    }
    // The bars' icons have to contrast with whatever is under them.
    val window = (context as? Activity)?.window
    LaunchedEffect(window, ready, settings.darkText) {
        if (!ready) return@LaunchedEffect
        window?.let {
            WindowCompat.getInsetsController(it, it.decorView).apply {
                isAppearanceLightStatusBars = settings.darkText
                isAppearanceLightNavigationBars = settings.darkText
            }
        }
    }
    LaunchedEffect(window, ready, settings.hideStatusBar) {
        if (ready) (context as? Activity)?.showStatusBar(!settings.hideStatusBar)
    }
    // Only once the settings are read, or the defaults would switch a wallpaper window back.
    val activity = context as? HomeActivity
    val look = Look.of(settings)
    LaunchedEffect(activity, ready, look) {
        if (!ready || activity == null) return@LaunchedEffect
        // A darkness slider changes the look at every step; only where it comes to rest is worth writing.
        if (activity.showsWallpaper == look.wallpaper) delay(LOOK_SETTLE_MS)
        activity.matchWallpaper(look)
    }
}
