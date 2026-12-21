package me.jhot.swiftcurrent.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import me.jhot.swiftcurrent.weather.HomeWind
import me.jhot.swiftcurrent.weather.WindUnit
import me.jhot.swiftcurrent.weather.windArrow

private val MAX_GLYPH_DP = 48.dp
private val MIN_GLYPH_DP = 32.dp
private val MAX_GLYPH_STROKE = 2.dp
private val MIN_GLYPH_STROKE = 1.5.dp
private val GLYPH_GAP = 8.dp

// Two lines of text are 48 dp at font scale 1; a smaller scale must not shrink the tap target below it.
private val MIN_TAP_DP = 48.dp

/** What fits: whether the wind stays, and the glyph's side and stroke before the font scale. A null glyph draws none. */
private data class Fit(val wind: Boolean, val glyph: Dp?, val stroke: Dp)

/**
 * The glyph takes whatever the text leaves, between its two sizes, so the readout never competes with the clock. Below
 * the small size the wind goes first, then the glyph; null when even the temperature does not fit.
 */
private fun fit(room: Dp, tempWidth: Dp, windWidth: Dp?, fontScale: Float): Fit? {
    fun sized(wind: Boolean, textWidth: Dp): Fit? {
        val side = (room - textWidth - GLYPH_GAP) / fontScale
        if (side < MIN_GLYPH_DP) return null
        val glyph = minOf(side, MAX_GLYPH_DP)
        val grown = (glyph - MIN_GLYPH_DP) / (MAX_GLYPH_DP - MIN_GLYPH_DP)
        return Fit(wind, glyph, MIN_GLYPH_STROKE + (MAX_GLYPH_STROKE - MIN_GLYPH_STROKE) * grown)
    }
    return windWidth?.let { sized(wind = true, maxOf(tempWidth, it)) }
        ?: sized(wind = false, tempWidth)
        ?: Fit(wind = false, glyph = null, stroke = 0.dp).takeIf { tempWidth <= room }
}

/**
 * The weather to the right of the clock: a glyph, the current temperature and the wind under it, always two lines
 * tall so the clock block never changes height. It fills the width the clock leaves ([modifier] carries the weight)
 * and draws nothing when even the temperature does not fit. When it draws, the whole block is a button that calls
 * [onClick]; a plain click, so Home's swipes that start on it still reach the gesture handling. Holding it calls
 * [onLongClick].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeWeatherBlock(weather: HomeWeather, modifier: Modifier = Modifier, onLongClick: () -> Unit = {}, onClick: () -> Unit = {}) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val lineHeight = with(density) { AppType.body.lineHeight.toDp() }
    val tempText = stringResource(R.string.home_weather_temp, weather.temp)
    val windText = weather.wind?.let { windText(it) }
    val spokenFormat = stringResource(R.string.home_weather_spoken, "%s")
    val textColor = if (weather.stale) Tokens.dimText else Tokens.text

    BoxWithConstraints(modifier.height(maxOf(lineHeight * 2, MIN_TAP_DP)), contentAlignment = Alignment.CenterStart) {
        fun textWidth(text: String?): Dp = text?.let { with(density) { measurer.measure(it, AppType.body).size.width.toDp() } } ?: 0.dp

        val fit = fit(maxWidth, textWidth(tempText), windText?.let { textWidth(it) }, density.fontScale)
            ?: return@BoxWithConstraints
        val showWind = fit.wind && windText != null
        // Only what is drawn is announced: a wind line that did not fit is not read out.
        val spoken = spokenFormat.replace("%s", listOfNotNull(tempText, windText.takeIf { showWind }).joinToString(", "))

        Row(
            Modifier.fillMaxSize().testTag("home-weather")
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.home_weather_opens_forecast),
                    onLongClickLabel = stringResource(R.string.home_weather_refreshes),
                    onLongClick = onLongClick,
                    onClick = onClick,
                )
                .semantics(mergeDescendants = true) { contentDescription = spoken },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            fit.glyph?.let { glyph ->
                val side = glyph * density.fontScale
                Box(Modifier.size(side).testTag("home-weather-glyph").weatherGlyph(weather.glyph, textColor, fit.stroke * density.fontScale))
                Spacer(Modifier.width(GLYPH_GAP))
            }
            Column(horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.Center) {
                AppText(tempText, AppType.body, color = textColor, maxLines = 1)
                if (showWind) AppText(windText!!, AppType.body, Modifier.testTag("home-weather-wind"), color = Tokens.dimText, maxLines = 1)
            }
        }
    }
}

@Composable
private fun windText(wind: HomeWind): String {
    val speed = stringResource(
        if (wind.unit == WindUnit.MPH) R.string.home_weather_wind_mph else R.string.home_weather_wind_kmh,
        wind.speed,
    )
    return wind.toDegrees?.let { "$speed ${windArrow(it)}" } ?: speed
}
