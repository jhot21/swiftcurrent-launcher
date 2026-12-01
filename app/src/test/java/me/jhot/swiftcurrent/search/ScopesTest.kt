package me.jhot.swiftcurrent.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopesTest {
    private fun check(input: String, scope: Scope, text: String, vararg bangs: IntRange, onEnter: Boolean = false) {
        val found = Scopes.extract(input, onEnter)
        assertEquals(input, scope, found?.scope)
        assertEquals(input, text, found?.text)
        if (bangs.isNotEmpty()) assertEquals(input, bangs.toList(), found?.bangs)
    }

    @Test
    fun a_bang_followed_by_a_space_is_taken_out_of_the_text() {
        check("!c matt", Scopes.Contacts, "matt", 0..2)
        check("matt !c ", Scopes.Contacts, "matt ", 5..7)
        check("best !c pizza", Scopes.Contacts, "best pizza", 5..7)
        check("!c ", Scopes.Contacts, "", 0..2)
    }

    @Test
    fun a_bang_at_the_end_counts_only_on_the_search_key() {
        assertNull(Scopes.extract("matt !c", onEnter = false))
        check("matt !c", Scopes.Contacts, "matt", 5..6, onEnter = true)
    }

    @Test
    fun only_a_known_bang_that_is_its_own_word_counts() {
        for (input in listOf("hi!c x", "!zz x", "!cx y")) assertNull(input, Scopes.extract(input, onEnter = true))
    }

    @Test
    fun the_last_of_several_bangs_wins_and_all_are_removed() = check("!c !a x", Scopes.Apps, "x", 0..2, 3..5)

    @Test
    fun aliases_and_any_case_name_the_same_scope() {
        check("!cal dentist", Scopes.Events, "dentist")
        check("dentist !calendar ", Scopes.Events, "dentist ")
        check("!EVENTS x", Scopes.Events, "x")
    }

    @Test
    fun other_runs_of_spaces_are_left_as_typed() = check("matt  !c  x", Scopes.Contacts, "matt   x", 6..8)

    @Test
    fun bangs_and_aliases_are_unique() {
        val all = Scopes.all.flatMap { it.aliases + it.bang }.map { it.lowercase() }
        assertEquals(all.distinct(), all)
    }

    @Test
    fun the_web_bangs_name_their_engines() {
        check("!k best pizza", Scopes.Kagi, "best pizza")
        check("pizza !ddg ", Scopes.DuckDuckGo, "pizza ")
        assertNull(Scopes.extract("!kk x", onEnter = true))
    }

    @Test
    fun a_web_search_carries_the_text_unchanged() {
        val text = "a&b #1 50% c+d é ?x=y / 日本"
        for ((scope, address) in listOf(Scopes.Kagi to "https://kagi.com/search?q=", Scopes.DuckDuckGo to "https://duckduckgo.com/?q=")) {
            val url = scope.url(text)
            assertTrue(url, url.startsWith(address))
            val query = url.removePrefix(address)
            assertTrue("nothing left that would end or split the query: $query", query.none { it in "&#=?/ " })
            assertEquals(text, java.net.URLDecoder.decode(query, "UTF-8"))
        }
    }

    @Test
    fun a_space_in_the_path_is_not_a_plus() {
        // "+" means a space only in the query; in a path it is a plus sign.
        val url = Scope.Web("!w", "https://example.com/wiki/%s?from=%s#%s").url("New York+")
        assertEquals("https://example.com/wiki/New%20York%2B?from=New+York%2B#New%20York%2B", url)
    }

    @Test
    fun the_built_in_engines_have_suggestion_addresses() {
        assertEquals("https://kagi.com/api/autosuggest?q=a+%26+b", Scopes.Kagi.suggestionUrl("a & b"))
        assertEquals("https://duckduckgo.com/ac/?q=a+%26+b&type=list", Scopes.DuckDuckGo.suggestionUrl("a & b"))
    }

    @Test
    fun a_suggestion_address_is_filled_like_the_search_address() {
        val scope = Scope.Web("!x", "https://example.com/?q=%s", "https://example.com/s/%s")
        assertEquals("https://example.com/s/a%20b", scope.suggestionUrl("a b"))
        assertNull(Scope.Web("!y", "https://example.com/?q=%s").suggestionUrl("a"))
    }
}
