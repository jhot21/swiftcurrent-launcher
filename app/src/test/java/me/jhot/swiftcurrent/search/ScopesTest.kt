package me.jhot.swiftcurrent.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScopesTest {
    private fun check(input: String, scope: Scope, text: String, cursor: Int? = null, onEnter: Boolean = false) {
        val found = Scopes.extract(input, onEnter)
        assertEquals(input, scope, found?.scope)
        assertEquals(input, text, found?.text)
        if (cursor != null) assertEquals(input, cursor, found?.cursor)
    }

    @Test
    fun a_bang_followed_by_a_space_is_taken_out_of_the_text() {
        check("!c matt", Scopes.Contacts, "matt", 0)
        check("matt !c ", Scopes.Contacts, "matt ", 5)
        check("best !c pizza", Scopes.Contacts, "best pizza", 5)
        check("!c ", Scopes.Contacts, "", 0)
    }

    @Test
    fun a_bang_at_the_end_counts_only_on_the_search_key() {
        assertNull(Scopes.extract("matt !c", onEnter = false))
        check("matt !c", Scopes.Contacts, "matt", 4, onEnter = true)
    }

    @Test
    fun only_a_known_bang_that_is_its_own_word_counts() {
        for (input in listOf("hi!c x", "!zz x", "!cx y")) assertNull(input, Scopes.extract(input, onEnter = true))
    }

    @Test
    fun the_last_of_several_bangs_wins_and_all_are_removed() = check("!c !a x", Scopes.Apps, "x", 0)

    @Test
    fun aliases_and_any_case_name_the_same_scope() {
        check("!cal dentist", Scopes.Events, "dentist")
        check("dentist !calendar ", Scopes.Events, "dentist ")
        check("!EVENTS x", Scopes.Events, "x")
    }

    @Test
    fun other_runs_of_spaces_are_left_as_typed() = check("matt  !c  x", Scopes.Contacts, "matt   x", 6)

    @Test
    fun bangs_and_aliases_are_unique() {
        val all = Scopes.local.flatMap { it.aliases + it.bang }.map { it.lowercase() }
        assertEquals(all.distinct(), all)
    }
}
