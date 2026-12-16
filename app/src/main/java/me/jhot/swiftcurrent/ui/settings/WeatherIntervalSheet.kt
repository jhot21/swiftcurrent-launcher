package me.jhot.swiftcurrent.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.SheetScaffold
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.checkGlyph

/** "30 minutes", "1 hour": the interval as the row and the sheet name it. */
@Composable
internal fun weatherIntervalLabel(minutes: Int): String {
    val resources = LocalResources.current
    return if (minutes % 60 == 0) {
        resources.getQuantityString(R.plurals.settings_weather_interval_hours, minutes / 60, minutes / 60)
    } else {
        resources.getQuantityString(R.plurals.settings_weather_interval_minutes, minutes, minutes)
    }
}

/** How old the forecast may get before Home fetches it again. */
@Composable
internal fun WeatherIntervalSheet(selected: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    SheetScaffold(title = stringResource(R.string.settings_weather_interval), onDismiss = onDismiss) {
        WEATHER_INTERVAL_CHOICES.forEach { minutes ->
            SheetCard(
                icon = {},
                title = weatherIntervalLabel(minutes),
                onClick = { onPick(minutes) },
                modifier = Modifier.testTag("weather-interval-$minutes").semantics { this.selected = minutes == selected },
                trailing = if (minutes == selected) ({ Box(Modifier.size(20.dp).checkGlyph(Tokens.text, 2.dp)) }) else null,
            )
        }
    }
}
