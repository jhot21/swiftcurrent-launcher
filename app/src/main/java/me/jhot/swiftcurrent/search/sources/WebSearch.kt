package me.jhot.swiftcurrent.search.sources

import me.jhot.swiftcurrent.search.Action
import me.jhot.swiftcurrent.search.Kind
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.search.Scope
import me.jhot.swiftcurrent.search.SearchResult

/**
 * The one row of a web scope. Not a [me.jhot.swiftcurrent.search.SearchSource]: nothing is looked up or ranked,
 * the row is what was typed. [text] goes into the label, the quoted part and the address as it stands.
 */
fun webSearchRow(scope: Scope.Web, text: String, rowLabel: (String) -> String, open: (url: String) -> LaunchOutcome): SearchResult {
    val label = rowLabel(text)
    return SearchResult(
        id = "web:${scope.bang}",
        label = label,
        sourceName = "Web",
        kind = Kind.Web,
        icon = null,
        primary = Action(label, null) { open(scope.url(text)) },
        quoted = text,
    )
}
