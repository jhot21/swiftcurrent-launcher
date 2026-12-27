package me.jhot.swiftcurrent.shell.overlays

import android.content.Intent
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.clock.AlarmSystem
import me.jhot.swiftcurrent.clock.Health
import me.jhot.swiftcurrent.clock.Problem
import me.jhot.swiftcurrent.clock.ui.AlarmEditorSheet
import me.jhot.swiftcurrent.clock.ui.AlarmFormats
import me.jhot.swiftcurrent.clock.ui.AlarmListScreen
import me.jhot.swiftcurrent.clock.ui.AlarmSnack
import me.jhot.swiftcurrent.clock.ui.AlarmsPresenter
import me.jhot.swiftcurrent.clock.ui.PickDate
import me.jhot.swiftcurrent.clock.ui.PickRange
import me.jhot.swiftcurrent.clock.ui.PickSound
import me.jhot.swiftcurrent.clock.ui.PickTime
import me.jhot.swiftcurrent.clock.ui.SaveResult
import me.jhot.swiftcurrent.clock.ui.ToggleResult
import me.jhot.swiftcurrent.clock.ui.alarmSetText
import me.jhot.swiftcurrent.clock.ui.nextWholeHour
import me.jhot.swiftcurrent.clock.ui.rememberDatePicker
import me.jhot.swiftcurrent.clock.ui.rememberRangePicker
import me.jhot.swiftcurrent.clock.ui.rememberSoundPicker
import me.jhot.swiftcurrent.clock.ui.rememberTimePicker
import me.jhot.swiftcurrent.shell.NotificationAsk
import me.jhot.swiftcurrent.shell.Overlay
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * The alarm list over Home, with the editor over it while one alarm is open. Writes run on [scope], the shell's, so
 * closing the list does not cancel a save; a lock does. Back closes the editor first, then the list. Errors go to
 * [onMessage] (the shell's bar, above the editor); the list's own confirmations and Undo to its snackbar.
 */
@Composable
internal fun AlarmsOverlay(
    overlay: Overlay.Alarms,
    presenter: AlarmsPresenter,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
    now: () -> Instant,
    zone: ZoneId,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit,
    onEditorClosed: () -> Unit = {},
    /** The list menu's Settings. */
    onSettings: () -> Unit = {},
    /** The system state behind the warning card; null shows none. */
    system: AlarmSystem? = null,
    /** Asks for the notification permission after a save and from the warning; null never asks. */
    notifications: NotificationAsk? = null,
    /** Opens a system settings page (a warning's fix). */
    openSettings: (Intent) -> Unit = {},
    /** One tick of haptic feedback, as the alphabet strip gives per letter; the time picker's dial uses it. */
    onTick: () -> Unit = {},
    pickTime: PickTime = rememberTimePicker(onTick),
    /** Null is Clock's date picker, its weeks starting as the settings say. */
    pickDate: PickDate? = null,
    /** Null is Clock's range picker for a pause, its weeks starting as the settings say. */
    pickRange: PickRange? = null,
    pickSound: PickSound = rememberSoundPicker(),
) {
    val res = LocalContext.current.resources
    val weekStart by produceState(DayOfWeek.SUNDAY, presenter, io) {
        presenter.weekStart.flowOn(io).collect { value = it }
    }
    val formats = rememberAlarmFormats(zone).withWeekStart(weekStart)
    val dates = pickDate ?: rememberDatePicker(weekStart)
    val ranges = pickRange ?: rememberRangePicker(weekStart)
    // Cards are worked out again on each tick: every minute, so Today/Tomorrow and Dismiss follow the clock, and on
    // each return to the screen, since a minute's wait does not run while the phone sleeps.
    val ticks = remember { MutableStateFlow(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) ticks.value++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Only while the list is in front: no open-ended work with the screen off or another app over it.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(untilNextMinute(now()).toMillis())
                ticks.value++
            }
        }
    }
    val cards by produceState(emptyList(), presenter, io) {
        presenter.cards(ticks).flowOn(io).collect { value = it }
    }
    // Read again on each tick (each return to the list, so a fix made in settings shows at once), on each answer to
    // the notification permission, and on each write to the alarms, so a retried set shows once the engine wrote it.
    val health by produceState(HealthView(emptyList(), true), presenter, system, notifications, io) {
        system ?: return@produceState
        combine(ticks, notifications?.answers ?: flowOf(0), presenter.changes) { _, _, _ -> }.collect {
            value = withContext(io) {
                // "Allow" only where the system dialog can still come up: granted with the app's notifications off,
                // or refused for good, the fix is in settings.
                HealthView(Health.problems(system.health()), notifications?.canAsk() == true)
            }
        }
    }
    var editing by remember(overlay) { mutableStateOf(overlay.draft) }
    // The last draft shown, kept while the sheet slides away.
    var sheetDraft by remember { mutableStateOf(overlay.draft) }
    editing?.let { sheetDraft = it }
    LaunchedEffect(overlay) {
        val id = overlay.editId ?: return@LaunchedEffect
        editing = withContext(io) { presenter.draftFor(id) }
    }
    val past = stringResource(R.string.alarm_past)
    val tooMany = stringResource(R.string.alarm_too_many)
    val gone = stringResource(R.string.alarm_gone)
    val deleted = stringResource(R.string.alarm_deleted)
    val undo = stringResource(R.string.alarm_undo)
    val cannotRing = stringResource(R.string.alarm_cannot_ring)
    val busy = stringResource(R.string.alarm_busy)
    // One save at a time: a second tap while the first is written would add a second alarm.
    var saving by remember { mutableStateOf(false) }
    // The save under way, which a Delete waits for.
    var saveJob by remember { mutableStateOf<Job?>(null) }
    var deleting by remember { mutableStateOf(false) }
    // Likewise for the time picker's OK, which makes an alarm at once.
    var creating by remember { mutableStateOf(false) }
    var snack by remember { mutableStateOf<AlarmSnack?>(null) }
    var serial by remember { mutableIntStateOf(0) }

    fun showSnack(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
        snack = AlarmSnack(text, ++serial, action, onAction)
    }

    fun alarmSet(ringsAt: Instant?) {
        if (ringsAt != null) showSnack(alarmSetText(res, now(), ringsAt))
    }

    // The shell's overlay forgets the draft or alarm it was opened with, so a recreated activity does not reopen it.
    fun closeEditor() {
        editing = null
        onEditorClosed()
    }

    // Past date, too many and busy keep the editor open with the owner's edits.
    fun report(result: SaveResult) {
        when (result) {
            is SaveResult.Saved -> {
                closeEditor()
                alarmSet(result.ringsAt)
                notifications?.afterSave()
            }
            SaveResult.PastDate -> onMessage(past)
            SaveResult.TooMany -> onMessage(tooMany)
            SaveResult.Busy -> onMessage(busy)
            SaveResult.Gone -> {
                closeEditor()
                onMessage(gone)
            }
        }
    }

    // Cleared only while an editor stays open, or when another one opens: a save or delete that closed the editor keeps
    // its flag set, so a tap that lands before the sheet has gone cannot save the same draft twice, or one just deleted.
    LaunchedEffect(editing) {
        if (editing != null) {
            saving = false
            deleting = false
        }
    }

    fun save(write: suspend () -> SaveResult) {
        if (saving || deleting) return
        saving = true
        saveJob = scope.launch {
            var result: SaveResult? = null
            try {
                result = withContext(io) { write() }
                report(result)
            } finally {
                if (result !is SaveResult.Saved && result != SaveResult.Gone) saving = false
            }
        }
    }

    fun create(time: LocalTime) {
        if (creating) return
        creating = true
        scope.launch {
            try {
                report(withContext(io) { presenter.create(time) })
            } finally {
                creating = false
            }
        }
    }

    fun delete(id: Long) {
        // The sheet takes taps while it slides away. A Delete after Save still deletes, but not the other way round: a
        // Save of a deleted alarm would add it back.
        if (deleting) return
        deleting = true
        val inFlight = saveJob
        closeEditor()
        scope.launch {
            // Ahead of the save, the delete would leave it to add the alarm back.
            inFlight?.join()
            val removed = withContext(io) { presenter.delete(id) } ?: return@launch
            showSnack(deleted, undo) {
                scope.launch {
                    if (!withContext(io) { presenter.restore(removed) }) onMessage(tooMany)
                }
            }
        }
    }

    AlarmListScreen(
        cards = cards,
        formats = formats,
        onToggle = { id, on ->
            scope.launch {
                when (withContext(io) { presenter.toggle(id, on) }) {
                    // Clock confirms switching on, and says nothing for off.
                    ToggleResult.Done -> if (on) alarmSet(withContext(io) { presenter.nextRingOf(id) })
                    ToggleResult.CannotRing -> onMessage(cannotRing)
                    ToggleResult.Gone -> onMessage(gone)
                    ToggleResult.Busy -> onMessage(busy)
                }
            }
        },
        onOpen = { id -> scope.launch { editing = withContext(io) { presenter.draftFor(id) } } },
        onAdd = {
            pickTime(nextWholeHour(now().atZone(zone).toLocalTime())) { time ->
                create(time)
            }
        },
        onClose = onDismiss,
        onDismissUpcoming = presenter::dismiss,
        snack = snack,
        onSnackGone = { snack = null },
        onSettings = onSettings,
        problems = health.problems,
        allowNotifications = health.allowNotifications,
        onFix = { problem ->
            val page = problem.fix
            when {
                // Read again at once: a failed set that now works leaves no warning standing until the next minute.
                page == null -> {
                    presenter.retry()
                    ticks.value++
                }
                problem == Problem.NOTIFICATIONS && notifications != null -> notifications.fix()
                system != null -> openSettings(system.fixIntent(page))
            }
        },
    )
    sheetDraft?.let { draft ->
        AlarmEditorSheet(
            initial = draft,
            formats = formats,
            today = now().atZone(zone).toLocalDate(),
            scheduleDate = presenter::scheduleDate,
            pause = presenter::pause,
            onSave = { changed -> save { presenter.save(changed) } },
            onDelete = if (draft.id == 0L) null else ({ delete(draft.id) }),
            onDismiss = ::closeEditor,
            upcoming = presenter::upcomingDate,
            visible = editing != null,
            pickTime = pickTime,
            pickDate = dates,
            pickRange = ranges,
            pickSound = pickSound,
        )
    }
}

/** What the warning card shows: the problems, and whether a tap on the notifications one still brings the dialog. */
private data class HealthView(val problems: List<Problem>, val allowNotifications: Boolean)

/** How long until the clock next reads a new minute. */
internal fun untilNextMinute(now: Instant): Duration =
    Duration.between(now, now.truncatedTo(ChronoUnit.MINUTES).plus(Duration.ofMinutes(1)))

/** Times in the phone's 12 or 24 hour format, dates as "Tue, Dec 15" in its language. */
@Composable
internal fun rememberAlarmFormats(zone: ZoneId): AlarmFormats {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    val is24Hour = DateFormat.is24HourFormat(context)
    return remember(locale, is24Hour, zone) {
        val time = DateFormat.getBestDateTimePattern(locale, if (is24Hour) "Hm" else "hma")
        AlarmFormats(
            time = DateTimeFormatter.ofPattern(time, locale),
            date = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale),
            locale = locale,
            zone = zone,
            // The pattern without its AM/PM; that is drawn apart, smaller, after the digits.
            digits = DateTimeFormatter.ofPattern(time.replace(MERIDIEM, "").trim(), locale),
            meridiem = if (time.contains('a')) DateTimeFormatter.ofPattern("a", locale) else null,
            dayAndTime = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (is24Hour) "EEEHm" else "EEEhma"), locale),
            monthDay = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMMd"), locale),
        )
    }
}

// "a" with the spaces around it, narrow and no-break ones included.
private val MERIDIEM = Regex("""[\s\u202f\u00a0]*a[\s\u202f\u00a0]*""")
