package me.jhot.swiftcurrent.search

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
}

/** A scope found in the field, and the field without it. */
data class Extracted(val scope: Scope, val text: String, val cursor: Int)

object Scopes {
    val Apps = Scope.Local("!a", setOf("Apps"), setOf(Kind.App))
    val Shortcuts = Scope.Local("!s", setOf("Shortcuts"), setOf(Kind.Shortcut))

    // Shortcuts are asked too, so a contact's app shortcuts can still fold onto it as buttons.
    val Contacts = Scope.Local("!c", setOf("Contacts", "Shortcuts"), setOf(Kind.Contact))
    val Events = Scope.Local("!e", setOf("Events"), setOf(Kind.Event), aliases = setOf("!cal", "!calendar", "!events"))

    /** In the order the menu and the hint show them. */
    val local: List<Scope> = listOf(Apps, Shortcuts, Contacts, Events)

    fun byBang(bang: String): Scope? =
        local.firstOrNull { scope -> bang.equals(scope.bang, ignoreCase = true) || scope.aliases.any { bang.equals(it, ignoreCase = true) } }

    /**
     * The scope [text] asks for, or null. A bang counts as its own word followed by a space; at the very end it
     * counts only [onEnter], so that typing "!cal" is not taken as "!c" on the way. The last bang wins.
     */
    fun extract(text: String, onEnter: Boolean, known: List<Scope> = local): Extracted? {
        val kept = StringBuilder()
        var scope: Scope? = null
        var cursor = 0
        var start = 0
        while (start <= text.length) {
            val space = text.indexOf(' ', start)
            val end = if (space < 0) text.length else space
            val word = text.substring(start, end)
            val found = known.firstOrNull { s -> word.equals(s.bang, true) || s.aliases.any { word.equals(it, true) } }
            if (found != null && (space >= 0 || onEnter)) {
                scope = found
                cursor = kept.length
            } else {
                kept.append(word)
                if (space >= 0) kept.append(' ')
            }
            start = end + 1
        }
        if (scope == null) return null
        val rest = kept.toString().trimStart().let { if (onEnter) it.trimEnd() else it }
        return Extracted(scope, rest, cursor.coerceAtMost(rest.length))
    }
}
