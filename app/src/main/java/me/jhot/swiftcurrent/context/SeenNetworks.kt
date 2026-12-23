package me.jhot.swiftcurrent.context

import android.content.SharedPreferences
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Wi-Fi names the phone has been seen connected to, for the picker: apps cannot list saved networks. It is
 * a record of places, so it stays on the device and outside the backup. Blocking: call off the main thread.
 */
interface SeenNetworks {
    /** Most recent first. */
    fun names(): List<String>
    fun record(name: String)
    fun forget(name: String)
}

object NoSeenNetworks : SeenNetworks {
    override fun names(): List<String> = emptyList()
    override fun record(name: String) = Unit
    override fun forget(name: String) = Unit
}

private const val KEY = "names"
private val NAMES = ListSerializer(String.serializer())

class PrefsSeenNetworks(private val prefs: SharedPreferences, private val max: Int = 50) : SeenNetworks {
    @Synchronized
    override fun names(): List<String> = try {
        prefs.getString(KEY, null)?.let { Json.decodeFromString(NAMES, it) }.orEmpty()
    } catch (e: RuntimeException) {
        // Not a string, or not a list: start over.
        emptyList()
    }

    @Synchronized
    override fun record(name: String) {
        val names = names()
        // Every refresh records, so the usual case must not rewrite the file.
        if (names.firstOrNull() == name) return
        save((listOf(name) + (names - name)).take(max))
    }

    @Synchronized
    override fun forget(name: String) = save(names() - name)

    private fun save(names: List<String>) = prefs.edit().putString(KEY, Json.encodeToString(NAMES, names)).apply()
}
