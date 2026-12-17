package me.jhot.swiftcurrent.clock.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.AlarmVolume
import me.jhot.swiftcurrent.clock.Problem
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.ui.ScreenshotBackdrop
import me.jhot.swiftcurrent.ui.settings.AlarmsSettings
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Rule as JUnitRule

/** Baselines of the list's warning card and the alarm settings page with its choice sheets. Look-and-verify. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class AlarmHealthScreenshotTest {
    @get:JUnitRule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneId.of("America/Denver")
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
    private val days = setOf(MONDAY, WEDNESDAY, FRIDAY)
    private val weekly = AlarmCard(
        Alarm(2, Rule.Weekly(LocalTime.of(7, 0), days), "Gym", true), LocalTime.of(7, 0), true, Day.Weekly(days),
        nextRing = ZonedDateTime.of(2026, 12, 9, 7, 0, 0, 0, zone).toInstant(),
    )

    private fun setUp(content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { ScreenshotBackdrop(content) }
        compose.mainClock.advanceTimeBy(1_000)
    }

    private fun list(name: String, problems: List<Problem>, allow: Boolean = true, expand: Boolean = false) {
        setUp {
            AlarmListScreen(
                listOf(weekly), formats, onToggle = { _, _ -> }, onOpen = {}, onAdd = {}, onClose = {}, onSettings = {},
                problems = problems, allowNotifications = allow,
            )
        }
        if (expand) {
            compose.onNodeWithTag("health-more", useUnmergedTree = true).performClick()
            compose.mainClock.advanceTimeBy(500)
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/$name.png")
    }

    @Test
    fun health_notificationsOff_oneMore() = list("alarmList_health_notifications", listOf(Problem.NOTIFICATIONS, Problem.NOT_HOME_APP))

    @Test
    fun health_dndSilence_alone() = list("alarmList_health_dnd", listOf(Problem.DND_SILENCE))

    @Test
    fun health_expanded() = list(
        "alarmList_health_expanded",
        listOf(Problem.NOT_SCHEDULED, Problem.VOLUME_ZERO, Problem.NOTIFICATIONS),
        allow = false,
        expand = true,
    )

    private val volume = object : AlarmVolume {
        override val min = 1
        override val max = 7
        override fun get() = 5
        override fun set(index: Int) = Unit
    }

    private fun settings(name: String, open: String? = null) {
        setUp { AlarmsSettings(Settings(), volume, onChange = {}) }
        if (open == null) {
            compose.onRoot().captureRoboImage("src/test/snapshots/$name.png")
            return
        }
        compose.onNodeWithTag(open, useUnmergedTree = true).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        captureScreenRoboImage("src/test/snapshots/$name.png")
    }

    @Test
    fun settings_page() = settings("alarmSettings_page")

    @Test
    fun settings_silenceAfterSheet() = settings("alarmSettings_silence_after", "setting-silence")

    @Test
    fun settings_snoozeLengthSheet() = settings("alarmSettings_snooze_length", "setting-snooze")

    @Test
    fun settings_crescendoSheet() = settings("alarmSettings_crescendo", "setting-crescendo")

    @Test
    fun settings_volumeButtonsSheet() = settings("alarmSettings_volume_buttons", "setting-volume-buttons")

    @Test
    fun settings_weekStartSheet() = settings("alarmSettings_week_start", "setting-week-start")
}
