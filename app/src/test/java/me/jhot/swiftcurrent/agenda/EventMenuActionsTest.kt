package me.jhot.swiftcurrent.agenda

import org.junit.Assert.assertEquals
import org.junit.Test

class EventMenuActionsTest {
    @Test
    fun a_plain_location_offers_maps() {
        val links = EventMenuActions.links("123 Main St", null)
        assertEquals(listOf(EventLink.Kind.MAPS), links.map { it.kind })
        assertEquals(LocationIntents.specs("123 Main St"), links.single().specs)
    }

    @Test
    fun a_location_that_is_a_link_offers_that_link() {
        val links = EventMenuActions.links("https://example.com/r", null)
        assertEquals(listOf(EventLink.Kind.LINK), links.map { it.kind })
        assertEquals(LocationIntents.specs("https://example.com/r"), links.single().specs)
    }

    @Test
    fun a_meeting_link_in_the_description_comes_before_the_maps_link() {
        val links = EventMenuActions.links("123 Main St", "zoom.us/j/1")
        assertEquals(listOf(EventLink.Kind.LINK, EventLink.Kind.MAPS), links.map { it.kind })
        assertEquals("https://zoom.us/j/1", links.first().specs.single().uri)
        assertEquals(LocationIntents.specs("123 Main St"), links.last().specs)
    }

    @Test
    fun a_location_link_wins_over_a_meeting_link_in_the_description() {
        val links = EventMenuActions.links("https://example.com/r", "zoom.us/j/1")
        assertEquals(listOf(EventLink.Kind.LINK), links.map { it.kind })
        assertEquals(LocationIntents.specs("https://example.com/r"), links.single().specs)
    }

    @Test
    fun a_description_meeting_link_alone_offers_a_link() {
        val links = EventMenuActions.links(null, "https://zoom.us/j/1")
        assertEquals(listOf(EventLink.Kind.LINK), links.map { it.kind })
        assertEquals("https://zoom.us/j/1", links.single().specs.single().uri)
    }

    @Test
    fun a_blank_location_without_a_meeting_link_offers_nothing() {
        assertEquals(emptyList<EventLink>(), EventMenuActions.links("  ", "see https://example.com"))
    }
}
