package me.jhot.swiftcurrent.ui.agenda

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import me.jhot.swiftcurrent.ui.ScreenshotBackdrop
import me.jhot.swiftcurrent.ui.design.Tokens
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class ExpandedEventScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = listOf(
        "Open in calendar" to EventMenuIcon.CALENDAR,
        "Open link" to EventMenuIcon.LINK,
        "Create task" to EventMenuIcon.TASK,
        "Create memo" to EventMenuIcon.MEMO,
        "Share" to EventMenuIcon.SHARE,
        "Hide" to EventMenuIcon.HIDE,
    ).map { (label, icon) -> EventMenuItem("a-$label", label, icon) {} }

    private fun capture(name: String, alarms: List<EventAlarmItem>) {
        compose.setContent {
            ScreenshotBackdrop {
                // As on the open row's card.
                Box(Modifier.padding(16.dp).background(Tokens.card, Tokens.cardShape).padding(12.dp)) {
                    ExpandedEvent("Weekly planning. Bring the numbers from last week.", actions, alarms, true, {}, {}, {})
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/$name.png")
    }

    @Test
    fun expandedEvent_noAlarm() = capture("expandedEvent_noAlarm", emptyList())

    @Test
    fun expandedEvent_alarms() = capture(
        "expandedEvent_alarms",
        listOf(
            EventAlarmItem(1, "5:00 PM", null, "Sun, Nov 8", off = false, dropped = false),
            EventAlarmItem(2, "5:30 PM", 30, "Mon, Nov 9", off = true, dropped = false),
            EventAlarmItem(3, "5:45 PM", 15, "Mon, Nov 9", off = false, dropped = true),
        ),
    )
}
