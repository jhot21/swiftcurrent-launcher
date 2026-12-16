package me.jhot.swiftcurrent.ui.settings

import me.jhot.swiftcurrent.weather.WeatherState

/** What the Weather section tells the owner under its switch. */
enum class WeatherStatus { Ok, PermissionDenied, PermissionBlocked, OutOfCoverage }

/** The refresh intervals the owner can pick, in minutes; the data layer allows 10 minutes to 3 hours. */
val WEATHER_INTERVAL_CHOICES: List<Int> = listOf(10, 15, 30, 60, 120, 180)

/**
 * The line under the switch. [enabled] is the stored choice, so a restored backup that has it on without the location
 * permission reads as denied rather than silently doing nothing. [canAskAgain] is false once the system will no longer
 * show the permission dialog, which is when the line becomes a way into the app's system settings instead.
 */
fun weatherStatus(
    enabled: Boolean,
    permissionGranted: Boolean,
    askedAndDenied: Boolean,
    canAskAgain: Boolean,
    state: WeatherState?,
): WeatherStatus = when {
    !enabled -> WeatherStatus.Ok
    !permissionGranted -> if (askedAndDenied && !canAskAgain) WeatherStatus.PermissionBlocked else WeatherStatus.PermissionDenied
    state == WeatherState.OutOfCoverage -> WeatherStatus.OutOfCoverage
    else -> WeatherStatus.Ok
}
