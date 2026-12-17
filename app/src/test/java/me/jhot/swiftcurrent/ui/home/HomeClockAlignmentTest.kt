package me.jhot.swiftcurrent.ui.home

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.ui.design.Tokens
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class HomeClockAlignmentTest {
    @get:Rule
    val compose = createComposeRule()

    private var clock by mutableStateOf("12:08")

    /** The first column with lit pixels among the rows the tagged node covers. */
    private fun ImageBitmap.inkLeft(tag: String): Int {
        val bounds = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val pixels = toPixelMap()
        return (0 until width).first { x ->
            (bounds.top.toInt() until bounds.bottom.toInt()).any { y -> pixels[x, y].luminance() > 0.3f }
        }
    }

    @Test
    fun the_first_digit_starts_where_the_date_starts_at_every_hour() {
        compose.setContent {
            HomeScreen(
                HomeUiState(clock = clock, date = "Thu, Dec 17", nextEvent = null, favorites = emptyList(), anyStored = false),
                onClock = {}, onAgenda = {}, onItem = {},
                insets = WindowInsets(top = 0.dp, bottom = 0.dp),
            )
        }
        for (time in listOf("12:08", "1:00", "2:00", "4:45", "7:20", "9:59", "00:15", "23:30")) {
            compose.runOnUiThread { clock = time }
            compose.waitForIdle()
            val image = compose.onRoot().captureToImage()
            val date = image.inkLeft("date")
            val digit = image.inkLeft("clock")
            val gutter = with(compose.density) { Tokens.homeGutter.roundToPx() }
            assert(abs(date - gutter) <= TOLERANCE_PX) { "$time: the date starts at $date, the gutter is $gutter" }
            assert(abs(digit - date) <= TOLERANCE_PX) { "$time: the clock starts at $digit, the date at $date" }
        }
    }

    private companion object {
        // 1 dp at xxhdpi: the date's own first letter has a small side bearing.
        const val TOLERANCE_PX = 3
    }
}
