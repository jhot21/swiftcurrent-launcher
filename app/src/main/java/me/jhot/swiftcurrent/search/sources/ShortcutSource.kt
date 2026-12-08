package me.jhot.swiftcurrent.search.sources

import me.jhot.swiftcurrent.context.BlockedApps
import me.jhot.swiftcurrent.search.Action
import me.jhot.swiftcurrent.search.IconRef
import me.jhot.swiftcurrent.search.Kind
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.search.QueryWords
import me.jhot.swiftcurrent.search.SearchResult
import me.jhot.swiftcurrent.search.SearchSource
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import me.jhot.swiftcurrent.shortcuts.ShortcutFilter
import me.jhot.swiftcurrent.shortcuts.ShortcutSnapshot

/**
 * Searches the system's shortcuts as [snapshot] last read them: the process keeps that index, so nothing here
 * is binder IPC once it is warm. [filter] drops shortcuts the owner switched off, and [blocked] those whose
 * app Meld hides; both are read per query, so a change shows without waiting for a new snapshot.
 */
class ShortcutSource(
    private val snapshot: suspend () -> ShortcutSnapshot,
    private val launch: (String) -> LaunchOutcome,
    private val filter: ShortcutFilter = ShortcutFilter.All,
    private val blocked: () -> Set<String> = { emptySet() },
) : SearchSource {
    override val name = "Shortcuts"

    private class Rows(val source: ShortcutSnapshot, val rows: List<SearchResult>)

    @Volatile private var memo: Rows? = null

    override suspend fun search(query: String): List<SearchResult> {
        val words = QueryWords.of(query)
        if (words.isEmpty) return emptyList()
        val blockedNow = blocked()
        return rows().filter {
            filter.enabled(keyOf(it)) && !BlockedApps.isBlocked(it.packageName, blockedNow) && words.matches(it.foldedLabel)
        }
    }

    override suspend fun resolve(ids: Set<String>): List<SearchResult> {
        val blockedNow = blocked()
        val byId = rows().associateBy { it.id }
        return ids.mapNotNull { id -> byId[id]?.takeIf { filter.enabled(keyOf(it)) && !BlockedApps.isBlocked(it.packageName, blockedNow) } }
    }

    // Built once per snapshot, so a label is not rebuilt and folded again per keystroke. The owner's switches
    // are applied per query, since they change without a new snapshot.
    private suspend fun rows(): List<SearchResult> {
        val now = snapshot()
        memo?.takeIf { it.source === now }?.let { return it.rows }
        return now.entries.mapNotNull(::row).also { memo = Rows(now, it) }
    }

    private fun keyOf(row: SearchResult) = row.id.removePrefix("shortcut:")

    private fun row(e: ShortcutEntry): SearchResult? {
        if (e.label.isBlank()) return null
        val label = "${e.appLabel}: ${e.label}"
        return SearchResult(
            id = "shortcut:${e.key}",
            label = label,
            sourceName = name,
            kind = Kind.Shortcut,
            icon = IconRef.ShortcutId(e.packageName, e.id),
            primary = Action(label, IconRef.ShortcutId(e.packageName, e.id)) { launch(e.key) },
            appLabel = e.appLabel,
            entryLabel = e.label,
            packageName = e.packageName,
        )
    }
}
