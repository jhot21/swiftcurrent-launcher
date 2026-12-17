package me.jhot.swiftcurrent.ui.design

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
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
class WeatherGlyphDrawingTest {
    @get:Rule
    val compose = createComposeRule()

    private val home = 32.dp to 2.dp
    private val agenda = 20.dp to 1.5.dp

    /** Every glyph at both sizes, white on black, keyed "<size>-<NAME>". */
    private fun renderAll(): Map<String, Bitmap> {
        compose.setContent {
            Column {
                WeatherGlyph.entries.forEach { glyph ->
                    Row {
                        listOf(home, agenda).forEach { (size, stroke) ->
                            Box(
                                Modifier
                                    .testTag("${size.value.toInt()}-${glyph.name}")
                                    .size(size)
                                    .background(Color.Black)
                                    .weatherGlyph(glyph, Color.White, stroke),
                            )
                        }
                    }
                }
            }
        }
        return listOf(home, agenda).flatMap { (size, _) ->
            WeatherGlyph.entries.map { glyph ->
                val key = "${size.value.toInt()}-${glyph.name}"
                key to compose.onNodeWithTag(key).captureToImage().asAndroidBitmap()
            }
        }.toMap()
    }

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    private fun Int.isInk() = (this shr 16 and 0xFF) > 40

    @Test
    fun every_glyph_draws_something_at_both_sizes() {
        renderAll().forEach { (key, bitmap) ->
            val ink = bitmap.pixels().count { it.isInk() }
            assertTrue("$key drew only $ink pixels", ink >= 20)
        }
    }

    @Test
    fun no_glyph_touches_the_edge() {
        renderAll().forEach { (key, bitmap) ->
            val w = bitmap.width
            val h = bitmap.height
            val border = (0 until w).flatMap { listOf(bitmap.getPixel(it, 0), bitmap.getPixel(it, h - 1)) } +
                (0 until h).flatMap { listOf(bitmap.getPixel(0, it), bitmap.getPixel(w - 1, it)) }
            assertEquals("$key is clipped at the edge", 0, border.count { it.isInk() })
        }
    }

    @Test
    fun no_glyph_touches_the_edge_at_the_gallery_size() {
        // Rays and tips reach furthest at the largest size, where a few pixels of overshoot are not rounding noise.
        compose.setContent {
            Column {
                WeatherGlyph.entries.chunked(4).forEach { line ->
                    Row {
                        line.forEach { glyph ->
                            Box(
                                Modifier.testTag("96-${glyph.name}").size(96.dp).background(Color.Black)
                                    .weatherGlyph(glyph, Color.White, 3.dp),
                            )
                        }
                    }
                }
            }
        }
        WeatherGlyph.entries.forEach { glyph ->
            val bitmap = compose.onNodeWithTag("96-${glyph.name}").captureToImage().asAndroidBitmap()
            val w = bitmap.width
            val h = bitmap.height
            val border = (0 until w).flatMap { listOf(bitmap.getPixel(it, 0), bitmap.getPixel(it, h - 1)) } +
                (0 until h).flatMap { listOf(bitmap.getPixel(0, it), bitmap.getPixel(w - 1, it)) }
            assertEquals("${glyph.name} is clipped at the edge", 0, border.count { it.isInk() })
        }
    }

    @Test
    fun cold_is_a_thermometer_with_its_mercury_low() {
        compose.setContent {
            Row {
                listOf(WeatherGlyph.HOT, WeatherGlyph.COLD).forEach {
                    Box(Modifier.testTag(it.name).size(96.dp).background(Color.Black).weatherGlyph(it, Color.White, 2.dp))
                }
            }
        }
        val hot = compose.onNodeWithTag("HOT").captureToImage().asAndroidBitmap()
        val cold = compose.onNodeWithTag("COLD").captureToImage().asAndroidBitmap()
        // The stem's centre line (0.40 across the frame), high up and just above the bulb.
        val x = 116
        assertTrue("hot's mercury reaches high", hot.getPixel(x, 130).isInk())
        assertTrue("cold's mercury does not", !cold.getPixel(x, 130).isInk())
        assertTrue("cold has some mercury above the bulb", cold.getPixel(x, 194).isInk())
    }

    @Test
    fun all_glyphs_look_different() {
        val shots = renderAll().filterKeys { it.startsWith("32-") }
        val keys = shots.keys.toList()
        for (i in keys.indices) {
            for (j in i + 1 until keys.size) {
                assertTrue(
                    "${keys[i]} and ${keys[j]} are drawn identically",
                    !shots.getValue(keys[i]).pixels().contentEquals(shots.getValue(keys[j]).pixels()),
                )
            }
        }
    }

    @Test
    fun glyph_stays_centred_in_a_wide_box() {
        compose.setContent {
            Box(
                Modifier.testTag("wide").size(width = 80.dp, height = 32.dp).background(Color.Black)
                    .weatherGlyph(WeatherGlyph.CLOUDY, Color.White, 2.dp),
            )
        }
        val bitmap = compose.onNodeWithTag("wide").captureToImage().asAndroidBitmap()
        val density = 3
        val leftBand = (0 until 20 * density).flatMap { x -> (0 until bitmap.height).map { y -> bitmap.getPixel(x, y) } }
        val rightBand = (60 * density until bitmap.width).flatMap { x -> (0 until bitmap.height).map { y -> bitmap.getPixel(x, y) } }
        assertEquals(0, leftBand.count { it.isInk() })
        assertEquals(0, rightBand.count { it.isInk() })
        assertTrue(bitmap.pixels().count { it.isInk() } >= 20)
    }

    @Test
    fun zero_size_box_does_not_crash() {
        compose.setContent {
            Box(Modifier.size(0.dp).weatherGlyph(WeatherGlyph.RAIN, Color.White, 2.dp))
        }
        compose.waitForIdle()
    }
}
