package me.jhot.swiftcurrent.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.core.HomeSpacing
import me.jhot.swiftcurrent.ui.design.SettingsPage
import me.jhot.swiftcurrent.ui.design.Toggle

/**
 * Home: the entry to the favorites editor (the only way to start one with no favorites) and the
 * agenda's calendar filter. Without calendar access the filter is replaced by a prompt to grant it.
 */
@Composable
fun HomeSettings(
    calendarGranted: Boolean,
    onFavorites: () -> Unit,
    onCalendars: () -> Unit,
    onGrantCalendar: () -> Unit,
    gapDp: Int = HomeSpacing.DEFAULT,
    onSpacing: () -> Unit = {},
    weatherEnabled: Boolean = false,
    weatherStatus: WeatherStatus = WeatherStatus.Ok,
    weatherRefreshMinutes: Int = 30,
    onWeatherToggle: (Boolean) -> Unit = {},
    onWeatherInterval: (Int) -> Unit = {},
    onWeatherSystemSettings: () -> Unit = {},
) {
    val favorites = stringResource(R.string.settings_home_favorites)
    val favoritesDesc = stringResource(R.string.settings_home_favorites_desc)
    val spacing = stringResource(R.string.settings_home_spacing)
    val spacingDesc = stringResource(R.string.settings_home_spacing_desc, gapDp)
    val agendaSection = stringResource(R.string.settings_home_agenda_section)
    val calendars = stringResource(R.string.settings_home_calendars)
    val calendarsDesc = stringResource(R.string.settings_home_calendars_desc)
    val access = stringResource(R.string.settings_home_calendar_access)
    val accessDesc = stringResource(R.string.settings_home_calendar_access_desc)
    val weatherSection = stringResource(R.string.settings_weather_section)
    val weatherTitle = stringResource(R.string.settings_weather_show)
    val weatherDesc = stringResource(R.string.settings_weather_show_desc)
    val weatherInterval = stringResource(R.string.settings_weather_interval)
    val weatherDenied = stringResource(R.string.settings_weather_denied)
    val weatherOpenSettings = stringResource(R.string.settings_weather_open_settings)
    val weatherNoCoverage = stringResource(R.string.settings_weather_no_coverage)
    val weatherIntervalDesc = weatherIntervalLabel(weatherRefreshMinutes)
    var choosingInterval by rememberSaveable { mutableStateOf(false) }
    // The switch shows what is really in effect: the stored choice only counts while the permission is there.
    val weatherOn = weatherEnabled && weatherStatus != WeatherStatus.PermissionDenied && weatherStatus != WeatherStatus.PermissionBlocked
    Box(Modifier.fillMaxSize().testTag("settings-home")) {
        SettingsPage(title = stringResource(R.string.settings_home)) {
            row(icon = {}, title = favorites, description = favoritesDesc, onClick = onFavorites)
            row(icon = {}, title = spacing, description = spacingDesc, onClick = onSpacing, modifierTag = "row-spacing")
            section(agendaSection)
            if (calendarGranted) {
                row(icon = {}, title = calendars, description = calendarsDesc, onClick = onCalendars)
            } else {
                row(icon = {}, title = access, description = accessDesc, onClick = onGrantCalendar)
            }
            section(weatherSection)
            row(
                icon = {}, title = weatherTitle, description = weatherDesc,
                trailing = { Toggle(weatherOn, weatherTitle, "toggle-weather", onWeatherToggle) },
            )
            when (weatherStatus) {
                WeatherStatus.PermissionDenied ->
                    row(icon = {}, title = weatherDenied, modifierTag = "weather-status")
                WeatherStatus.PermissionBlocked -> {
                    row(icon = {}, title = weatherDenied, modifierTag = "weather-status")
                    row(
                        icon = {}, title = weatherOpenSettings,
                        onClick = onWeatherSystemSettings, modifierTag = "row-weather-system-settings",
                    )
                }
                WeatherStatus.OutOfCoverage ->
                    row(icon = {}, title = weatherNoCoverage, modifierTag = "weather-status")
                WeatherStatus.Ok -> {}
            }
            if (weatherOn) {
                row(
                    icon = {}, title = weatherInterval, description = weatherIntervalDesc,
                    onClick = { choosingInterval = true }, modifierTag = "row-weather-interval",
                )
            }
        }
        if (choosingInterval) {
            WeatherIntervalSheet(
                selected = weatherRefreshMinutes,
                onPick = { minutes -> choosingInterval = false; onWeatherInterval(minutes) },
                onDismiss = { choosingInterval = false },
            )
        }
    }
}
