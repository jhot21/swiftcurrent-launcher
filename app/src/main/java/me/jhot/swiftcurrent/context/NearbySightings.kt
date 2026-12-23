package me.jhot.swiftcurrent.context

/** An access point in a scan: [level] is its signal in dBm and [seenAt] is milliseconds since boot. */
data class Sighting(val ssid: String, val bssid: String, val level: Int, val seenAt: Long)

internal const val NEARBY_WINDOW_MS = 10 * 60_000L

/**
 * Remembers each access point for ten minutes, because a single scan often misses one that is still there.
 * In memory only. Not thread-safe: the caller reads one at a time.
 */
class NearbySightings {
    private val latest = HashMap<Pair<String, String>, Sighting>()

    /** Everything seen in the window, strongest first; null when there is nothing recent enough to say. */
    fun update(read: List<Sighting>, now: Long): List<Sighting>? {
        for (s in read) {
            val key = s.ssid to s.bssid
            val old = latest[key]
            if (old == null || s.seenAt >= old.seenAt) latest[key] = s
        }
        latest.values.removeAll { now - it.seenAt > NEARBY_WINDOW_MS }
        return latest.values.sortedByDescending { it.level }.takeIf { it.isNotEmpty() }
    }
}
