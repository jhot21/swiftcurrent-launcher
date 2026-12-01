package me.jhot.swiftcurrent.search

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

private const val SHOWN = 5

private val SPACES = Regex("\\s+")

/**
 * The suggestions listed under a web search, for one opening of search: when to ask for them, which answers are
 * reused, and which old ones stay while new ones are on their way. This is the only thing that sends what is typed
 * anywhere, and only while [enabled].
 */
class WebSuggestions(
    private val client: SuggestionClient,
    private val enabled: () -> Boolean,
    /** How long typing has to stop before anything is asked. */
    private val pauseMs: Long = 250,
) {
    // Collections overlap (a keystroke cancels one while the next starts), so both are touched only under the lock.
    private val lock = Any()
    private val answers = HashMap<Pair<String, String>, List<String>>()

    /** The list last shown and the engine it came from. */
    private var shownBang: String? = null
    private var shown = emptyList<String>()

    /** Drops the old rows, so nothing carries over once the web search is gone. Answers already had are kept. */
    fun forget() = synchronized(lock) {
        shownBang = null
        shown = emptyList()
    }

    /**
     * Calls [show] with the suggestions for [text] (trimmed, not blank) under [scope]: at once with what can be had
     * without asking, and again if an answer arrives. Cancel it on the next keystroke.
     */
    suspend fun follow(scope: Scope.Web, text: String, show: suspend (List<String>) -> Unit) {
        val url = if (enabled()) scope.suggestionUrl(text) else null
        if (url == null) {
            forget()
            show(emptyList())
            return
        }
        val key = scope.bang to text
        val cached = synchronized(lock) { answers[key] }
        if (cached != null) {
            show(keep(scope.bang, tidy(cached, text)))
            return
        }
        // Old rows are only ever narrowed; none are added to fill the list up again.
        val old = synchronized(lock) { if (shownBang == scope.bang) shown else emptyList() }
        show(keep(scope.bang, tidy(old, text).filter { it.startsWith(text, ignoreCase = true) }))
        delay(pauseMs)
        val answer = client.fetch(url) ?: return
        // An answer to text the owner has typed past is neither shown nor kept.
        currentCoroutineContext().ensureActive()
        synchronized(lock) { answers[key] = answer }
        show(keep(scope.bang, tidy(answer, text)))
    }

    private fun keep(bang: String, rows: List<String>): List<String> = synchronized(lock) {
        shownBang = bang
        shown = rows
        rows
    }

    /** One line each; no blanks, repeats or the typed text itself, which its own row already searches. */
    private fun tidy(suggestions: List<String>, text: String): List<String> {
        val typed = text.replace(SPACES, " ")
        return suggestions.map { it.replace(SPACES, " ").trim() }
            .filter { it.isNotEmpty() && !it.equals(typed, ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .take(SHOWN)
    }
}
