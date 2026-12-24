package me.jhot.swiftcurrent.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every weather glyph, labelled, at three sizes: one to inspect, the Home size and the agenda date-line size. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class WeatherGlyphGalleryTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun weatherGlyphs_gallery() {
        compose.setContent {
            Column(
                Modifier.fillMaxSize().background(Tokens.background).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Provisional sizes and strokes for Home and the agenda; #113 and #114 settle their own.
                // The large row is labelled; the two small rows repeat its order without labels, which would not fit.
                listOf(Triple(96, 3f, 4), Triple(32, 2f, 5), Triple(20, 1.5f, 5)).forEach { (size, stroke, perLine) ->
                    WeatherGlyph.entries.chunked(perLine).forEach { line ->
                        Row(horizontalArrangement = Arrangement.spacedBy(if (size == 96) 8.dp else 16.dp)) {
                            line.forEach { glyph ->
                                Column(Modifier.width(if (size == 96) 92.dp else 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(Modifier.size(size.dp).weatherGlyph(glyph, Tokens.text, stroke.dp))
                                    if (size == 96) {
                                        AppText(glyph.name.lowercase().replace('_', ' '), AppType.caption, color = Tokens.dimText)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/weatherGlyphs_gallery.png")
    }
}
