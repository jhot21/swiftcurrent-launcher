package me.jhot.swiftcurrent.weather

import me.jhot.swiftcurrent.core.LauncherStore
import java.time.Duration

/** Reads the latest persisted opt-in, so turning weather off takes effect without rebuilding dependencies. */
fun weatherEnabledFrom(store: LauncherStore): suspend () -> Boolean = { store.load().settings.weatherEnabled }

/** Reads the latest persisted refresh interval; the repository clamps it to a sane range. */
fun weatherMaxAgeFrom(store: LauncherStore): suspend () -> Duration =
    { Duration.ofMinutes(store.load().settings.weatherRefreshMinutes.toLong()) }
