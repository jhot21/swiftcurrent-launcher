package me.jhot.swiftcurrent.clock.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import me.jhot.swiftcurrent.ui.ScreenshotBackdrop
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Rule as JUnitRule

/** Baselines of the alarm list and editor, laid out as Google Clock's (docs/scratch/clock/ref). Look-and-verify. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class AlarmScreenshotTest {
    @get:JUnitRule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneId.of("America/Denver")
    private val today = LocalDate.of(2026, 12, 7)
    private fun at(h: Int, m: Int, date: LocalDate = today) = ZonedDateTime.of(date, LocalTime.of(h, m), zone).toInstant()

    private val formats = AlarmFormats(
        time = DateTimeFormatter.ofPattern("h:mm a", Locale.US),
        date = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US),
        locale = Locale.US,
        zone = zone,
        digits = DateTimeFormatter.ofPattern("h:mm", Locale.US),
        meridiem = DateTimeFormatter.ofPattern("a", Locale.US),
        dayAndTime = DateTimeFormatter.ofPattern("EEE h:mm a", Locale.US),
        monthDay = DateTimeFormatter.ofPattern("MMMM d", Locale.US),
    )

    private val event = EventLink(OccurrenceKey(9, null), 1, "Standup", at(9, 0, today.plusDays(1)))

    private fun card(id: Long, rule: Rule, label: String, on: Boolean, day: Day, time: LocalTime) =
        AlarmCard(Alarm(id, rule, label, on), time, on, day, nextRing = if (on) at(time.hour, time.minute) else null)

    private val upcoming = card(1, Rule.Once(LocalTime.of(10, 30), today), "", true, Day.Today, LocalTime.of(10, 30))
        .let { it.copy(upcoming = Token(1, 0, it.nextRing!!)) }
    private val weekly = card(2, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY, WEDNESDAY, FRIDAY)), "Gym", true, Day.Weekly(setOf(MONDAY, WEDNESDAY, FRIDAY)), LocalTime.of(7, 0))
    private val snoozing = card(3, Rule.Once(LocalTime.of(9, 50), today), "Pills", true, Day.Today, LocalTime.of(9, 50))
        .copy(snoozedUntil = at(10, 0))
    private val paused = card(
        4, Rule.Weekly(LocalTime.of(6, 15), setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), today..today.plusDays(2)),
        "Work", true, Day.Resume(today.plusDays(3)), LocalTime.of(6, 15),
    )
    private val dated = card(5, Rule.Once(LocalTime.of(8, 0), today.plusDays(8)), "Flight", true, Day.On(today.plusDays(8)), LocalTime.of(8, 0))
    private val eventCard = card(6, Rule.EventOffset(10, event), "", true, Day.Event("Standup", 10, Day.Tomorrow), LocalTime.of(8, 50))

    // A title wider than the card: its ellipsis takes the comma, and the "60 min before" keeps its place.
    private val longEventTitle = "Leave for school pickup with the library books"
    private val longEvent = card(
        9,
        Rule.EventOffset(60, EventLink(OccurrenceKey(10, null), 1, longEventTitle, at(17, 30, today.plusDays(1)))),
        "", true, Day.Event(longEventTitle, 60, Day.Tomorrow), LocalTime.of(16, 30),
    )
    private val off = card(7, Rule.Weekly(LocalTime.of(9, 0), setOf(SUNDAY, SATURDAY)), "", false, Day.Weekly(setOf(SUNDAY, SATURDAY)), LocalTime.of(9, 0))
    private val offOnce = card(8, Rule.Once(LocalTime.of(5, 30), today), "", false, Day.NotScheduled, LocalTime.of(5, 30))

    private fun shoot(name: String, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { ScreenshotBackdrop(content) }
        // Past the sheet's slide and the snackbar's entry, short of the snackbar's timeout.
        compose.mainClock.advanceTimeBy(1_000)
        compose.onRoot().captureRoboImage("src/test/snapshots/$name.png")
    }

    private fun list(name: String, cards: List<AlarmCard>, snack: AlarmSnack? = null) = shoot(name) {
        AlarmListScreen(cards, formats, onToggle = { _, _ -> }, onOpen = {}, onAdd = {}, onClose = {}, snack = snack, onSettings = {})
    }

    @Test
    fun list_empty() = list("alarmList_empty", emptyList())

    @Test
    fun list_upcomingWeeklySnoozingPaused() = list("alarmList_upcoming_weekly_snoozing_paused", listOf(upcoming, weekly, snoozing, paused))

    @Test
    fun list_datedEventOff() = list("alarmList_dated_event_off", listOf(dated, eventCard, off, offOnce))

    @Test
    fun list_longEventTitle() = list("alarmList_long_event_title", listOf(longEvent, eventCard))

    @Test
    fun list_snackbar() = list("alarmList_snackbar", listOf(weekly, off), AlarmSnack("Alarm deleted", 1, "Undo") {})

    // Review 10b: the presenter puts cards in Clock's order, by time of day whether on or off, whatever order they were
    // made in.
    @Test
    fun list_inClockOrder() {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), ClockDatabase::class.java)
            .allowMainThreadQueries().build()
        val store = RoomAlarmStore(db)
        val cards = runBlocking {
            store.save(Alarm(0, Rule.Weekly(LocalTime.of(21, 30), setOf(SUNDAY, SATURDAY)), "Late", true))
            store.save(Alarm(0, Rule.Once(LocalTime.of(5, 30), today), "", false))
            store.save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY, WEDNESDAY, FRIDAY)), "Gym", true))
            store.save(Alarm(0, Rule.Once(LocalTime.of(6, 45), today.plusDays(1)), "", true))
            AlarmsPresenter(store, {}, { at(5, 0) }, { zone }).cards.first()
        }
        db.close()
        list("alarmList_clock_order", cards)
    }

    // Review 10b: at twice the font size the cards grow rather than clip, and the long snoozing text gives way.
    @Test
    fun list_atTwiceTheFontSize() = shoot("alarmList_font_2x") {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
            AlarmListScreen(listOf(snoozing, paused, dated, off, longEvent), formats, onToggle = { _, _ -> }, onOpen = {}, onAdd = {}, onClose = {}, onSettings = {})
        }
    }

    private fun editor(name: String, draft: AlarmDraft, upcomingDate: LocalDate?) = shoot(name) {
        AlarmEditorSheet(
            initial = draft, formats = formats, today = today,
            scheduleDate = { d, _ -> d }, pause = { d, _, _ -> d },
            onSave = {}, onDelete = if (draft.id == 0L) null else ({}), onDismiss = {},
            upcoming = { upcomingDate },
            pickTime = { _, _ -> }, pickDate = { _, _, _ -> }, pickRange = { _, _, _ -> }, pickSound = { _, _ -> },
        )
    }

    @Test
    fun editor_new() = editor("alarmEditor_new", AlarmDraft(time = LocalTime.of(10, 30)), today)

    @Test
    fun editor_weekly() = editor(
        "alarmEditor_weekly",
        AlarmDraft(id = 2, time = LocalTime.of(7, 0), days = setOf(MONDAY, WEDNESDAY, FRIDAY), label = "Gym"),
        today.plusDays(2),
    )

    @Test
    fun editor_paused() = editor(
        "alarmEditor_paused",
        AlarmDraft(id = 4, time = LocalTime.of(6, 15), days = setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), pause = today..today.plusDays(2), label = "Work"),
        today.plusDays(3),
    )

    @Test
    fun editor_event() = editor(
        "alarmEditor_event",
        AlarmDraft(id = 6, time = LocalTime.of(8, 50), event = Rule.EventOffset(10, event), ringtone = null),
        today.plusDays(1),
    )

    private fun ring(name: String, label: String, stage: RingStage = RingStage.RINGING) = shoot(name) {
        RingingScreen("02:01", "2:01 AM", label, stage, buttonsEnabled = true, onSnooze = {}, onStop = {}, onLeft = {})
    }

    @Test
    fun ring_named() = ring("ringing_named", "Ring")

    @Test
    fun ring_longName() = ring("ringing_long_name", "Leave for school pickup with the library books")

    @Test
    fun ring_alarmOff() = ring("ringing_alarm_off", "Ring", RingStage.ALARM_OFF)

    // Review 11a: at twice the font size the time stays whole (it does not scale), the name and pills grow.
    @Test
    fun ring_atTwiceTheFontSize() = shoot("ringing_font_2x") {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
            RingingScreen("12:59", "12:59 PM", "Pickup", RingStage.RINGING, buttonsEnabled = true, onSnooze = {}, onStop = {}, onLeft = {})
        }
    }
}
