package me.jhot.swiftcurrent.clock.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.ui.ScreenshotBackdrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Rule as JUnitRule

/**
 * The card's layout, measured with real text metrics: where the name sits, and that the second line leaves the card
 * as tall as Clock's. Robolectric needs [GraphicsMode.Mode.NATIVE] for text widths to mean anything.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class AlarmCardLayoutTest {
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

    private fun card(id: Long, rule: Rule, label: String, day: Day, time: LocalTime) =
        AlarmCard(Alarm(id, rule, label, true), time, true, day, nextRing = at(time.hour, time.minute))

    private fun weekly(label: String) = card(
        2, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY, WEDNESDAY, FRIDAY)), label,
        Day.Weekly(setOf(MONDAY, WEDNESDAY, FRIDAY)), LocalTime.of(7, 0),
    )

    private fun event(title: String, minutes: Int) = card(
        6, Rule.EventOffset(minutes, EventLink(OccurrenceKey(9, null), 1, title, at(17, 30, today.plusDays(1)))), "",
        Day.Event(title, minutes, Day.Tomorrow), LocalTime.of(16, 30),
    )

    private fun show(card: AlarmCard) {
        compose.setContent {
            ScreenshotBackdrop {
                Column(Modifier.fillMaxSize().background(AlarmLook.background).padding(AlarmLook.side)) {
                    AlarmCardView(card, formats, onToggle = {}, onOpen = {})
                }
            }
        }
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    // The name gets a line of its own at the card's inset, so the day no longer eats the width a long title needs.
    @Test
    fun card_putsTheNameOnItsOwnRowUnderTheDay() {
        val id = 2L
        show(weekly("Gym"))
        val card = bounds("alarm-card-$id")
        val day = bounds("alarm-day-$id")
        val name = bounds("alarm-name-$id")
        assertEquals(card.left + AlarmLook.cardInset, name.left)
        assertTrue("the name ($name) is not below the day ($day)", name.top >= day.bottom)
    }

    // The second line must not make the card taller than Clock's 155dp.
    @Test
    fun card_keepsItsHeightWithTheSecondLine() {
        show(weekly("Gym"))
        compose.onNodeWithTag("alarm-card-2").assertHeightIsEqualTo(AlarmLook.cardHeight)
    }

    // Dismiss's touch target reaches outside its line; that must not push the card taller.
    @Test
    fun card_withDismiss_keepsItsHeight() {
        val card = weekly("Gym").let { it.copy(upcoming = Token(1, 0, at(17, 0))) }
        show(card)
        compose.onNodeWithTag("alarm-card-2").assertHeightIsEqualTo(AlarmLook.cardHeight)
    }

    // A title too long for the row truncates; "60 min before" keeps its place, and the title keeps more than a share.
    @Test
    fun eventCard_keepsTheMinutesBeforeWhenTheTitleIsLong() {
        val id = 6L
        show(event("Leave for school pickup with the library books", 60))
        val card = bounds("alarm-card-$id")
        val name = bounds("alarm-name-$id")
        val offset = bounds("alarm-offset-$id")
        compose.onNodeWithTag("alarm-offset-$id", useUnmergedTree = true).assertIsDisplayed()
        assertTrue("the title ($name) overlaps the suffix ($offset)", name.right <= offset.left)
        assertTrue("the suffix ($offset) runs past the card ($card)", offset.right <= card.right)
        // Half the row (the old equal weights' share) would leave the title narrower than the minutes it never showed.
        assertTrue("the title ($name) gets no more room than the suffix ($offset)", name.right - name.left > offset.right - offset.left)
        // The suffix is measured first, so the title takes everything the card has left for it.
        assertEquals(offset.left - 4.dp, name.right)
    }
}
