package me.jhot.swiftcurrent.clock.ui

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class RingingScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    // Review 11a: a newer alarm taking over while the screen fades out must leave it fully visible, not part-faded.
    @Test
    fun takeoverDuringTheExitFade_isFullyVisibleAgain() {
        var stage by mutableStateOf(RingStage.RINGING)
        var left = 0
        val alpha = Animatable(0f)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            RingingScreen("07:30", "7:30 AM", "Gym", stage, buttonsEnabled = true, onSnooze = {}, onStop = {}, onLeft = { left++ }, alpha = alpha)
        }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(1f, alpha.value)

        compose.runOnUiThread { stage = RingStage.LEAVING; Snapshot.sendApplyNotifications() }
        // Halfway through the 110 ms fade (a capture cannot be taken mid-animation), the newer alarm arrives.
        compose.mainClock.advanceTimeBy(60)
        assertTrue("half faded: ${alpha.value}", alpha.value in 0.1f..0.9f)
        compose.runOnUiThread { stage = RingStage.RINGING; Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(500)

        assertEquals(1f, alpha.value)
        assertEquals(0, left)
    }
}
