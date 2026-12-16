package me.jhot.swiftcurrent.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.weatherGlyph
import me.jhot.swiftcurrent.weather.HomeWeather
import me.jhot.swiftcurrent.weather.WeatherNote
import me.jhot.swiftcurrent.weather.WindUnit
import me.jhot.swiftcurrent.weather.windArrow

private val GLYPH_DP = 48.dp
private val SMALL_GLYPH_DP = 32.dp
private val GLYPH_STROKE = 2.dp
private val SMALL_GLYPH_STROKE = 1.5.dp
private val GLYPH_GAP = 8.dp

/** What fits: the note and glyph shed in the order the spec gives, so the readout never competes with the clock. */
private data class Tier(val note: Boolean, val glyph: Dp?, val stroke: Dp)

private val TIERS = listOf(
    Tier(note = true, glyph = GLYPH_DP, stroke = GLYPH_STROKE),
    // A smaller glyph keeps a significant note on screen a little longer; the note is the first thing dropped after that.
    Tier(note = true, glyph = SMALL_GLYPH_DP, stroke = SMALL_GLYPH_STROKE),
    Tier(note = false, glyph = GLYPH_DP, stroke = GLYPH_STROKE),
    Tier(note = false, glyph = SMALL_GLYPH_DP, stroke = SMALL_GLYPH_STROKE),
    Tier(note = false, glyph = null, stroke = 0.dp),
)

/**
 * The weather to the right of the clock: a glyph and two lines of text, always two lines tall so the clock block
 * never changes height. It fills the width the clock leaves ([modifier] carries the weight) and draws nothing when
 * even the temperatures do not fit.
 */
@Composable
fun HomeWeatherBlock(weather: HomeWeather, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val lineHeight = with(density) { AppType.body.lineHeight.toDp() }
    val highText = weather.high?.let { stringResource(R.string.home_weather_temp, it) }
    val lowText = weather.low?.let { stringResource(R.string.home_weather_temp, it) }
    val separator = stringResource(R.string.home_weather_separator)
    val noteText = weather.note?.let { noteText(it) }
    val spokenFormat = stringResource(R.string.home_weather_spoken, "%s")
    val hasTemps = highText != null || lowText != null
    val textColor = if (weather.stale) Tokens.dimText else Tokens.text
    val dimColor = Tokens.dimText

    BoxWithConstraints(modifier.height(lineHeight * 2), contentAlignment = Alignment.CenterEnd) {
        fun textWidth(text: String?): Dp = text?.let { with(density) { measurer.measure(it, AppType.body).size.width.toDp() } } ?: 0.dp

        val together = listOfNotNull(highText, lowText).joinToString(separator)
        val stackedWidth = maxOf(textWidth(highText), textWidth(lowText))
        val tier = TIERS.firstOrNull { tier ->
            val note = tier.note && noteText != null && hasTemps
            val widest = if (note) maxOf(textWidth(together), textWidth(noteText)) else stackedWidth
            val glyph = tier.glyph?.let { it * density.fontScale + (if (hasTemps) GLYPH_GAP else 0.dp) } ?: 0.dp
            // A readout with neither temperature is the glyph alone.
            (if (hasTemps) widest else 0.dp) + glyph <= maxWidth && (tier.glyph != null || hasTemps)
        } ?: return@BoxWithConstraints
        val showNote = tier.note && noteText != null && hasTemps
        // Only what is drawn is announced: a note the tier dropped is not read out.
        val spoken = spokenFormat.replace("%s", listOfNotNull(highText, lowText, noteText.takeIf { showNote }).joinToString(", "))

        Row(
            Modifier.testTag("home-weather").semantics(mergeDescendants = true) { contentDescription = spoken },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tier.glyph?.let { glyph ->
                val side = glyph * density.fontScale
                Box(Modifier.size(side).weatherGlyph(weather.glyph, textColor, tier.stroke * density.fontScale))
                if (hasTemps) Spacer(Modifier.width(GLYPH_GAP))
            }
            if (hasTemps) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
                    if (showNote) {
                        Row {
                            if (highText != null) AppText(highText, AppType.body, color = textColor, maxLines = 1)
                            if (highText != null && lowText != null) AppText(separator, AppType.body, color = dimColor, maxLines = 1)
                            if (lowText != null) AppText(lowText, AppType.body, color = if (highText == null) textColor else dimColor, maxLines = 1)
                        }
                        AppText(noteText, AppType.body, Modifier.testTag("home-weather-note"), color = dimColor, maxLines = 1)
                    } else {
                        // One temperature sits on the top line; the second line stays so the height does not change.
                        if (highText != null) AppText(highText, AppType.body, color = textColor, maxLines = 1)
                        if (lowText != null) {
                            AppText(lowText, AppType.body, color = if (highText == null) textColor else dimColor, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun noteText(note: WeatherNote): String = when (note) {
    is WeatherNote.Precip -> stringResource(
        if (note.snow) R.string.home_weather_precip_snow else R.string.home_weather_precip_rain,
        note.percent,
    )
    is WeatherNote.Wind -> {
        val speed = stringResource(
            if (note.unit == WindUnit.MPH) R.string.home_weather_wind_mph else R.string.home_weather_wind_kmh,
            note.speed,
        )
        note.toDegrees?.let { "$speed ${windArrow(it)}" } ?: speed
    }
}
