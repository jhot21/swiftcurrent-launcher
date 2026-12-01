package me.jhot.swiftcurrent.search

import java.net.URLEncoder

/** What a search is limited to: which sources are asked, and which of their rows are kept. */
sealed interface Scope {
    /** What is typed to ask for it, and what the menu and the hint show. */
    val bang: String

    /** Other words that ask for it; never listed, to keep the menu and the hint short. */
    val aliases: Set<String>

    /** [SearchSource.name]s asked. */
    val sources: Set<String>
    val kinds: Set<Kind>

    data class Local(
        override val bang: String,
        override val sources: Set<String>,
        override val kinds: Set<Kind>,
        override val aliases: Set<String> = emptySet(),
    ) : Scope

    /** A search the browser runs: no source is asked, and what is typed goes to [template]. */
    data class Web(
        override val bang: String,
        /** The results page, with %s where the text goes. */
        val template: String,
        /** Where completions are asked for, the same way; null for an engine without one. */
        val suggestionTemplate: String? = null,
        override val aliases: Set<String> = emptySet(),
        /** What the owner called it; null for a built-in, whose name is a string resource. */
        val name: String? = null,
    ) : Scope {
        override val sources: Set<String> get() = emptySet()
        override val kinds: Set<Kind> get() = setOf(Kind.Web)

        fun url(text: String): String = fill(template, text)

        /** Where to ask for completions of [text]; null for an engine with nowhere to ask. */
        fun suggestionUrl(text: String): String? = suggestionTemplate?.let { fill(it, text) }

        private fun fill(template: String, text: String): String {
            val inQuery = URLEncoder.encode(text, "UTF-8")
            // "+" is a space only in the query. A "+" that was typed is %2B by now, so this changes spaces alone.
            val elsewhere = inQuery.replace("+", "%20")
            val query = template.indexOf('?')
            val fragment = template.indexOf('#').takeIf { it >= 0 } ?: template.length
            var at = -1
            return PLACE.replace(template) {
                at = it.range.first
                if (query >= 0 && at > query && at < fragment) inQuery else elsewhere
            }
        }
    }
}

/**
 * A scope found in the field. [bangs] are the stretches of the field to take out (each bang and the space after
 * it), and [text] is what is left once they and the outer spaces are gone.
 */
data class Extracted(val scope: Scope, val text: String, val bangs: List<IntRange>)

private val PLACE = Regex("%s")

object Scopes {
    val Apps = Scope.Local("!a", setOf("Apps"), setOf(Kind.App))
    val Shortcuts = Scope.Local("!s", setOf("Shortcuts"), setOf(Kind.Shortcut))

    // Shortcuts are asked too, so a contact's app shortcuts can still fold onto it as buttons.
    val Contacts = Scope.Local("!c", setOf("Contacts", "Shortcuts"), setOf(Kind.Contact))
    val Events = Scope.Local("!e", setOf("Events"), setOf(Kind.Event), aliases = setOf("!cal", "!calendar", "!events"))

    val Kagi = Scope.Web("!k", "https://kagi.com/search?q=%s", "https://kagi.com/api/autosuggest?q=%s")
    val DuckDuckGo = Scope.Web("!ddg", "https://duckduckgo.com/?q=%s", "https://duckduckgo.com/ac/?q=%s&type=list")

    val local: List<Scope> = listOf(Apps, Shortcuts, Contacts, Events)
    val web: List<Scope.Web> = listOf(Kagi, DuckDuckGo)

    /** In the order the menu and the hint show them. */
    val all: List<Scope> = local + web

    fun byBang(bang: String, known: List<Scope> = all): Scope? =
        known.firstOrNull { scope -> bang.equals(scope.bang, ignoreCase = true) || scope.aliases.any { bang.equals(it, ignoreCase = true) } }

    /**
     * The scope [text] asks for, or null. A bang counts as its own word followed by a space; at the very end it
     * counts only [onEnter], so that typing "!cal" is not taken as "!c" on the way. The last bang wins.
     */
    fun extract(text: String, onEnter: Boolean, known: List<Scope> = all): Extracted? {
        val kept = StringBuilder()
        var scope: Scope? = null
        val bangs = mutableListOf<IntRange>()
        var start = 0
        while (start <= text.length) {
            val space = text.indexOf(' ', start)
            val end = if (space < 0) text.length else space
            val word = text.substring(start, end)
            val found = known.firstOrNull { s -> word.equals(s.bang, true) || s.aliases.any { word.equals(it, true) } }
            if (found != null && (space >= 0 || onEnter)) {
                scope = found
                bangs += start until if (space >= 0) end + 1 else end
            } else {
                kept.append(word)
                if (space >= 0) kept.append(' ')
            }
            start = end + 1
        }
        if (scope == null) return null
        val rest = kept.toString().trimStart().let { if (onEnter) it.trimEnd() else it }
        return Extracted(scope, rest, bangs)
    }
}
