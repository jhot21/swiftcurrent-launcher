package me.jhot.swiftcurrent.ui.agenda

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import me.jhot.swiftcurrent.ui.ScreenshotBackdrop
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

// The alarm sheets' layout baselines: re-record only when the design is meant to change.
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class EventAlarmSheetsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.of("America/Denver")
    private fun at(d: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 11, d, h, m, 0, 0, zone).toInstant()
    private val now = at(8, 22, 23)

    private val standup = AgendaEvent("Standup", at(9, 11, 30), at(9, 12), false, null, 0x2E7D32, 1, eventId = 11)
    private val holiday = AgendaEvent("Holiday", at(12, 0), at(13, 0), true, null, 0x9C27B0, 2, eventId = 12)

    @Test
    fun eventMenu_alarm() {
        compose.setContent {
            ScreenshotBackdrop {
                EventMenuSheet(
                    "Standup", hasAlarm = true, onCreate = {}, onChange = {}, onRemove = {}, onDismiss = {},
                    extras = listOf("Create task", "Create memo", "Open link", "Open in maps", "Share").zip(EventMenuIcon.entries)
                        .map { (label, icon) -> EventMenuItem(label, label, icon) {} },
                )
            }
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/eventMenu_alarm.png")
    }

    @Test
    fun eventAlarm_timed() {
        compose.setContent {
            ScreenshotBackdrop {
                EventAlarmSheet(standup, now, zone, warnNotHome = true, onSave = {}, onDismiss = {}, pickTime = { _, _ -> })
            }
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/eventAlarm_timed.png")
    }

    @Test
    fun eventAlarm_allDay() {
        compose.setContent {
            ScreenshotBackdrop {
                EventAlarmSheet(holiday, now, zone, warnNotHome = false, onSave = {}, onDismiss = {}, pickTime = { _, _ -> })
            }
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/eventAlarm_allDay.png")
    }

    // A separate case so the picker's chosen time shows as the owner sees it.
    @Test
    fun eventAlarm_at_a_time() {
        val picks: (LocalTime, (LocalTime) -> Unit) -> Unit = { _, onPicked -> onPicked(LocalTime.of(9, 15)) }
        compose.setContent {
            ScreenshotBackdrop {
                EventAlarmSheet(standup, now, zone, warnNotHome = false, onSave = {}, onDismiss = {}, pickTime = picks)
            }
        }
        compose.onNodeWithText("At a time").performClick()
        compose.onRoot().captureRoboImage("src/test/snapshots/eventAlarm_at_a_time.png")
    }
}
