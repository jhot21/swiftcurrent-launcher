package me.jhot.swiftcurrent.agenda

import me.jhot.swiftcurrent.search.LaunchOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocationIntentsTest {
    private val view = "android.intent.action.VIEW"

    @Test
    fun a_bare_https_url_opens_as_a_link() {
        assertEquals(listOf(LocationIntentSpec(view, "https://zoom.example/j/123")), LocationIntents.specs("https://zoom.example/j/123"))
    }

    @Test
    fun a_url_inside_other_text_opens_the_url() {
        assertEquals(
            listOf(LocationIntentSpec(view, "https://zoom.example/j/1?pwd=x")),
            LocationIntents.specs("Zoom: https://zoom.example/j/1?pwd=x (passcode in invite)"),
        )
    }

    @Test
    fun trailing_punctuation_is_trimmed_from_the_url() {
        assertEquals("https://example.com/room", LocationIntents.specs("Join at https://example.com/room.").single().uri)
        assertEquals("https://example.com/room", LocationIntents.specs("(https://example.com/room)").single().uri)
    }

    @Test
    fun the_scheme_may_be_in_capitals_and_is_opened_in_lower_case() {
        assertEquals("https://zoom.us/j/1", LocationIntents.specs("HTTPS://zoom.us/j/1").single().uri)
        assertEquals("http://example.com/x", LocationIntents.specs("Http://example.com/x").single().uri)
    }

    @Test
    fun angle_brackets_and_quotes_around_a_url_are_not_part_of_it() {
        assertEquals("https://zoom.us/j/123", LocationIntents.specs("Zoom <https://zoom.us/j/123>").single().uri)
        assertEquals("https://zoom.us/j/123", LocationIntents.specs("Zoom \"https://zoom.us/j/123\" today").single().uri)
        assertEquals("https://zoom.us/j/123", LocationIntents.specs("'https://zoom.us/j/123'").single().uri)
    }

    @Test
    fun a_meeting_link_without_a_scheme_opens_as_https() {
        assertEquals("https://meet.google.com/abc-defg-hij", LocationIntents.specs("meet.google.com/abc-defg-hij").single().uri)
        assertEquals("https://zoom.us/j/123", LocationIntents.specs("zoom.us/j/123").single().uri)
        assertEquals("https://us06web.zoom.us/j/123?pwd=x", LocationIntents.specs("us06web.zoom.us/j/123?pwd=x").single().uri)
        assertEquals("https://teams.microsoft.com/l/meetup-join/1", LocationIntents.specs("teams.microsoft.com/l/meetup-join/1").single().uri)
    }

    @Test
    fun a_meeting_link_inside_other_text_is_found_whatever_its_case() {
        assertEquals("https://join.me/room", LocationIntents.specs("join.me/room, +1 555 0100 Access Code: 123").single().uri)
        assertEquals("https://join.me", LocationIntents.specs("Join.Me and Conf room").single().uri)
        assertEquals("https://join.me/Room", LocationIntents.specs("Call: JOIN.ME/Room.").single().uri)
    }

    @Test
    fun a_meeting_host_inside_a_longer_name_is_not_a_link() {
        for (text in listOf("Cafe zoom.us.example.com", "bob@zoom.us", "myzoom.us/j/1", "join.menu", "Suite 4.5/Bldg 2", "Dallas/Fort Worth Airport")) {
            assertEquals(text, true, LocationIntents.specs(text).first().uri.startsWith("geo:"))
        }
    }

    @Test
    fun a_bare_site_name_is_still_searched_for_on_the_map() {
        assertEquals(true, LocationIntents.specs("Example.com").first().uri.startsWith("geo:"))
    }

    @Test
    fun a_full_url_wins_over_a_meeting_host_named_earlier() {
        assertEquals("https://example.com/room", LocationIntents.specs("Not zoom.us, use https://example.com/room").single().uri)
    }

    @Test
    fun a_street_address_becomes_a_geo_query_then_a_web_maps_url() {
        assertEquals(
            listOf(
                LocationIntentSpec(view, "geo:0,0?q=Osteria%20Rosa%2C%20120%20Main%20St"),
                LocationIntentSpec(view, "https://www.google.com/maps/search/?api=1&query=Osteria%20Rosa%2C%20120%20Main%20St"),
            ),
            LocationIntents.specs("Osteria Rosa, 120 Main St"),
        )
    }

    @Test
    fun blank_location_yields_nothing() {
        assertEquals(emptyList<LocationIntentSpec>(), LocationIntents.specs("  \n "))
    }

    @Test
    fun newlines_collapse_to_spaces() {
        assertEquals("geo:0,0?q=Osteria%20Rosa%20120%20Main%20St", LocationIntents.specs("Osteria Rosa\n120 Main St").first().uri)
    }

    @Test
    fun a_meeting_link_is_found_in_a_description() {
        assertEquals("https://us06web.zoom.us/j/1?pwd=x", LocationIntents.meetingLink("Join: https://us06web.zoom.us/j/1?pwd=x."))
        assertEquals("https://meet.google.com/abc-defg", LocationIntents.meetingLink("meet.google.com/abc-defg"))
        assertEquals(
            "https://zoom.us/j/1?a=1&b=2",
            LocationIntents.meetingLink("""<a href="https://zoom.us/j/1?a=1&amp;b=2">Join</a>"""),
        )
        assertEquals("https://zoom.us/j/2", LocationIntents.meetingLink("https://example.com/a then https://zoom.us/j/2"))
        assertEquals("https://zoom.us/j/1?a=1&", LocationIntents.meetingLink("https://zoom.us/j/1?a=1&amp;"))
    }

    @Test
    fun a_description_link_needs_a_meeting_host_with_a_path() {
        assertNull(LocationIntents.meetingLink("https://evil.example/zoom.us/j/1"))
        assertNull(LocationIntents.meetingLink("Agenda: https://docs.example.com/x"))
        assertNull(LocationIntents.meetingLink("Powered by zoom.us"))
        assertNull(LocationIntents.meetingLink("evil.example/zoom.us/j/1"))
        // A browser reads "\" as "/", so these would open evil.example.
        assertNull(LocationIntents.meetingLink("""https://evil.example\.zoom.us/j/1"""))
        assertNull(LocationIntents.meetingLink("""https://evil.example\@zoom.us/j/1"""))
        assertNull(LocationIntents.meetingLink("""evil.example\zoom.us/j/1"""))
    }

    @Test
    fun perform_falls_back_to_the_next_spec_when_the_first_fails() {
        val tried = mutableListOf<String>()
        val outcome = LocationIntents.perform(LocationIntents.specs("12 Elm St")) { spec ->
            tried += spec.uri.substringBefore(':')
            if (spec.uri.startsWith("geo:")) LaunchOutcome.Failed("none") else LaunchOutcome.Launched
        }
        assertEquals(LaunchOutcome.Launched, outcome)
        assertEquals(listOf("geo", "https"), tried)
    }

    @Test
    fun perform_reports_failure_when_none_launch() {
        val outcome = LocationIntents.perform(LocationIntents.specs("12 Elm St")) { LaunchOutcome.Failed("no app") }
        assertEquals(LaunchOutcome.Failed("no app"), outcome)
    }

    @Test
    fun perform_stops_at_the_first_launch() {
        var calls = 0
        LocationIntents.perform(LocationIntents.specs("12 Elm St")) { calls++; LaunchOutcome.Launched }
        assertEquals(1, calls)
    }

    @Test
    fun perform_with_nothing_to_try_is_not_a_failure() {
        assertEquals(LaunchOutcome.Launched, LocationIntents.perform(emptyList()) { LaunchOutcome.Failed("x") })
    }
}
