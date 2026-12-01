package me.jhot.swiftcurrent.search

import me.jhot.swiftcurrent.core.CustomEngine
import me.jhot.swiftcurrent.core.Settings
import java.net.URI
import java.net.URISyntaxException

/** What is wrong with an engine as typed. */
sealed interface Problem {
    data object Name : Problem
    data object BangShape : Problem

    /** [bang], as typed, already asks for something else. */
    data class BangTaken(val bang: String) : Problem
    data object SearchUrl : Problem
    data object SuggestUrl : Problem
}

/** The search engines in force: which scopes there are, and whether an engine may be one of them. */
object Engines {
    private const val PLACE = "%s"

    // Reserved even while switched off, so switching one back on can never clash.
    private val builtIn: Set<String> = Scopes.all.flatMapTo(HashSet()) { scope -> (scope.aliases + scope.bang).map(String::lowercase) }

    /** The local scopes, the built-in engines left on, then the owner's. A stored engine with a problem is left out. */
    fun scopes(settings: Settings): List<Scope> {
        val accepted = usableOwn(settings)
        return Scopes.local +
            Scopes.web.filterNot { it.bang in settings.disabledEngines } +
            accepted.map { Scope.Web(it.bang, it.searchUrl, it.suggestUrl, it.aliases.toSet(), name = it.label) }
    }

    /** The package of the browser chosen for the engine asked for by [bang], or null for the default browser. */
    fun browser(settings: Settings, bang: String): String? =
        if (Scopes.web.any { it.bang == bang }) settings.engineBrowsers[bang]
        else usableOwn(settings).firstOrNull { it.bang == bang }?.browser

    private fun usableOwn(settings: Settings): List<CustomEngine> {
        val accepted = mutableListOf<CustomEngine>()
        for (engine in settings.customEngines) {
            if (accepted.none { it.id == engine.id } && problems(engine, accepted).isEmpty()) accepted += engine
        }
        return accepted
    }

    /** [others] are the owner's other engines; one with the draft's id is the draft as it was, and is passed over. */
    fun problems(draft: CustomEngine, others: List<CustomEngine>): Set<Problem> = buildSet {
        if (draft.label.isBlank()) add(Problem.Name)
        val taken = HashSet(builtIn)
        others.filter { it.id != draft.id }.forEach { other -> (other.aliases + other.bang).forEach { taken += it.lowercase() } }
        for (bang in listOf(draft.bang) + draft.aliases) {
            when {
                bang.length < 2 || !bang.startsWith('!') || bang.any(Char::isWhitespace) -> add(Problem.BangShape)
                // Adding as it goes catches a bang given twice in the one engine.
                !taken.add(bang.lowercase()) -> add(Problem.BangTaken(bang))
            }
        }
        if (!usable(draft.searchUrl)) add(Problem.SearchUrl)
        if (draft.suggestUrl != null && !usable(draft.suggestUrl)) add(Problem.SuggestUrl)
    }

    private fun usable(template: String): Boolean {
        if (!template.startsWith("https://", ignoreCase = true) || PLACE !in template) return false
        return try {
            // With the places filled, what is left has to be an address with a host.
            !URI(template.replace(PLACE, "x")).host.isNullOrEmpty()
        } catch (_: URISyntaxException) {
            false
        }
    }
}
