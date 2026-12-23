package me.jhot.swiftcurrent.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executor
import kotlin.coroutines.resume

data class Fix(val lat: Double, val lon: Double, val time: Instant)

fun interface LocationSource {
    suspend fun current(): Fix?
}

class AndroidLocationSource(
    private val context: Context,
    private val clock: Clock = Clock.systemUTC(),
    private val timeoutMs: Long = 5_000,
) : LocationSource {
    override suspend fun current(): Fix? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val location = lastKnown(manager) ?: currentLocation(manager)
        // Android blurs positions only for an app without fine location, which Wi-Fi conditions ask for. Round
        // here, to the 1 km that is all weather ever sends, so nothing finer is held.
        val blur = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return location?.let {
            Fix(
                if (blur) roundCoordinate(it.latitude) else it.latitude,
                if (blur) roundCoordinate(it.longitude) else it.longitude,
                Instant.ofEpochMilli(it.time),
            )
        }
    }

    @SuppressLint("MissingPermission") // checked in current(); a revoke in between lands in the catch
    private fun lastKnown(manager: LocationManager): Location? {
        val cutoff = clock.instant().minus(LAST_KNOWN_MAX_AGE)
        return LAST_KNOWN_PROVIDERS
            .mapNotNull { provider ->
                try {
                    manager.getLastKnownLocation(provider)
                } catch (_: SecurityException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            .filter { Instant.ofEpochMilli(it.time).isAfter(cutoff) }
            .maxByOrNull { it.time }
    }

    @SuppressLint("MissingPermission") // checked in current(); a revoke in between lands in the catch
    private suspend fun currentLocation(manager: LocationManager): Location? =
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Location?> { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                try {
                    manager.getCurrentLocation(
                        LocationManager.NETWORK_PROVIDER,
                        signal,
                        Executor { command -> command.run() },
                    ) { location ->
                        if (continuation.isActive) continuation.resume(location)
                    }
                } catch (_: SecurityException) {
                    if (continuation.isActive) continuation.resume(null)
                } catch (_: IllegalArgumentException) {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        }

    private companion object {
        val LAST_KNOWN_MAX_AGE: Duration = Duration.ofMinutes(30)
        val LAST_KNOWN_PROVIDERS = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
    }
}

/** Two decimals, about 1 km: as precise as anything the app keeps or sends. */
internal fun roundCoordinate(value: Double): Double = Math.round(value * 100.0) / 100.0
