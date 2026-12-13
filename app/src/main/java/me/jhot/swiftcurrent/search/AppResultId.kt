package me.jhot.swiftcurrent.search

/**
 * The id of an app's search result, and the only place that knows its form. Usage is stored under these
 * ids, so the prefix must never change.
 */
object AppResultId {
    private const val PREFIX = "app:"

    fun of(component: String): String = PREFIX + component

    fun componentOf(id: String): String? = if (id.startsWith(PREFIX)) id.removePrefix(PREFIX) else null
}
