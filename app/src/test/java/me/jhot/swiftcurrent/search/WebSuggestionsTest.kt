package me.jhot.swiftcurrent.search

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.search.sources.webSearchRow
import me.jhot.swiftcurrent.search.sources.webSuggestionRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WebSuggestionsTest {
    private val typed = "web:!k"
    private var on = true
    private var answerAfterMs = 0L
    private val asked = mutableListOf<String>()

    /** What the client answers for a text; a text not named here has no usable answer. */
    private val answers = HashMap<String, List<String>>()

    private val client = SuggestionClient { url ->
        asked += url
        delay(answerAfterMs)
        answers.entries.firstOrNull { (text, _) -> url == Scopes.Kagi.suggestionUrl(text) || url == Scopes.DuckDuckGo.suggestionUrl(text) }?.value
    }

    private val opened = mutableListOf<String>()

    private val engine = SearchEngine(
        emptyList(),
        webRow = { scope, text -> webSearchRow(scope, text, { "Search for $it." }) { LaunchOutcome.Launched } },
        suggestions = WebSuggestions(client, { on }),
        suggestionRow = { scope, s -> webSuggestionRow(scope, s) { url -> opened += url; LaunchOutcome.Launched } },
    )

    /** One keystroke's collection: the row labels of each list it emits ("*" for the typed row). */
    private inner class Asking(test: TestScope, text: String, scope: Scope?) {
        val lists = mutableListOf<List<String>>()
        val job: Job = test.launch {
            engine.results(text, scope).collect { rows -> lists += rows.map { if (it.id.endsWith(":suggest:${it.label}")) it.label else "*" } }
        }
    }

    private fun TestScope.ask(text: String, scope: Scope? = Scopes.Kagi) = Asking(this, text, scope).also { runCurrent() }

    /** Types [text] and lets everything it causes happen. */
    private fun TestScope.settle(text: String, scope: Scope? = Scopes.Kagi) = ask(text, scope).also { advanceUntilIdle() }

    @Test
    fun nothing_is_sent_with_the_toggle_off() = runTest {
        on = false
        val lists = settle("py").lists
        assertEquals(listOf(listOf("*")), lists)
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun nothing_is_sent_without_a_web_engine_that_has_an_address() = runTest {
        settle("py", null)
        settle("py", Scopes.Apps)
        assertEquals(listOf(listOf("*")), settle("py", Scope.Web("!x", "https://example.com/?q=%s")).lists)
        settle("")
        settle("   ")
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun the_typed_row_comes_first_at_once_and_suggestions_after_the_pause() = runTest {
        answers["py"] = listOf("python", "pytest")
        val asking = ask("py")
        assertEquals(listOf(listOf("*")), asking.lists)
        advanceTimeBy(249)
        runCurrent()
        assertEquals(0, asked.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(Scopes.Kagi.suggestionUrl("py")), asked)
        assertEquals(listOf("*", "python", "pytest"), asking.lists.last())
    }

    @Test
    fun typing_again_within_the_pause_sends_only_the_last_text() = runTest {
        val first = ask("py")
        advanceTimeBy(100)
        first.job.cancel()
        settle("pyt")
        assertEquals(listOf(Scopes.Kagi.suggestionUrl("pyt")), asked)
    }

    @Test
    fun a_request_in_flight_is_cancelled_and_its_answer_never_shown() = runTest {
        answers["py"] = listOf("pyold")
        answerAfterMs = 500
        val first = ask("py")
        advanceTimeBy(300)
        first.job.cancel()
        val second = settle("pyt")
        assertEquals(listOf(listOf("*")), first.lists)
        assertEquals(listOf(listOf("*")), second.lists)
        settle("py")
        assertEquals(listOf("py", "pyt", "py").map { Scopes.Kagi.suggestionUrl(it) }, asked)
    }

    @Test
    fun an_answer_is_reused_without_a_request_or_pause() = runTest {
        answers["py"] = listOf("python")
        answers["pyt"] = listOf("pytest")
        settle("py")
        settle("pyt")
        val back = ask("py")
        assertEquals(listOf(listOf("*", "python")), back.lists)
        advanceUntilIdle()
        assertEquals(1, back.lists.size)
        assertEquals(2, asked.size)
    }

    @Test
    fun old_suggestions_stay_while_they_still_start_with_the_text() = runTest {
        answers["py"] = listOf("Python", "pytest", "ruby")
        settle("py")
        assertEquals(listOf("*", "Python", "pytest"), ask("PYT").lists.first())
    }

    @Test
    fun a_fresh_answer_is_shown_as_sent() = runTest {
        answers["pyhton"] = listOf("python", "pyhton docs", "monty")
        assertEquals(listOf("*", "python", "pyhton docs", "monty"), settle("pyhton").lists.last())
    }

    @Test
    fun the_typed_text_blanks_and_duplicates_are_left_out_before_the_cap() = runTest {
        answers["py"] = listOf("py", " ", "Python", "python ", "a", "b", "c", "d", "e")
        assertEquals(listOf("*", "Python", "a", "b", "c", "d"), settle("py").lists.last())
    }

    @Test
    fun a_suggestion_is_one_line() = runTest {
        answers["py"] = listOf("py\n  thon\t docs")
        assertEquals(listOf("*", "py thon docs"), settle("py").lists.last())
    }

    @Test
    fun a_failure_keeps_matching_old_rows_and_is_not_cached() = runTest {
        answers["py"] = listOf("python", "pyramid")
        settle("py")
        assertEquals(listOf(listOf("*", "python")), settle("pyt").lists)
        assertEquals(listOf(listOf("*", "python")), settle("pyt").lists)
        assertEquals(3, asked.size)
    }

    @Test
    fun an_empty_answer_clears_the_suggestions() = runTest {
        answers["py"] = listOf("python")
        answers["pyt"] = emptyList()
        settle("py")
        assertEquals(listOf("*"), settle("pyt").lists.last())
        assertEquals(listOf("*"), ask("pyth").lists.first())
    }

    @Test
    fun blank_text_clears_the_list_and_old_rows_do_not_come_back() = runTest {
        answers["py"] = listOf("python")
        settle("py")
        assertEquals(listOf(emptyList<String>()), settle("").lists)
        assertEquals(listOf("*"), ask("p").lists.first())
    }

    @Test
    fun old_rows_do_not_carry_to_another_engine_or_past_the_pill() = runTest {
        answers["py"] = listOf("python")
        settle("py")
        assertEquals(listOf("*"), ask("pyt", Scopes.DuckDuckGo).lists.first())
        advanceUntilIdle()
        settle("py")
        settle("py", null)
        assertEquals(listOf("*"), ask("pyt").lists.first())
    }

    @Test
    fun each_engine_has_its_own_answers() = runTest {
        answers["py"] = listOf("python")
        settle("py")
        settle("py", Scopes.DuckDuckGo)
        assertEquals(listOf(Scopes.Kagi.suggestionUrl("py"), Scopes.DuckDuckGo.suggestionUrl("py")), asked)
    }

    @Test
    fun a_suggestion_row_searches_the_suggestion() {
        val row = webSuggestionRow(Scopes.Kagi, "a & b") { url -> opened += url; LaunchOutcome.Launched }
        assertEquals("web:!k:suggest:a & b", row.id)
        assertEquals("a & b", row.label)
        assertEquals(Kind.Web, row.kind)
        assertNull(row.icon)
        assertNull(row.quoted)
        row.primary.perform()
        assertEquals(listOf(Scopes.Kagi.url("a & b")), opened)
    }
}
