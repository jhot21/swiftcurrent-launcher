package me.jhot.swiftcurrent.agenda

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class EventMenuActionsTest {
    private val zone = ZoneId.of("America/Denver")
    private val us = Locale.US
    private val formatter = AgendaFormatter(EnglishAgendaStrings, us)

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Instant =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, zone).toInstant()

    private fun event(title: String?, start: Instant, end: Instant, location: String? = null) =
        AgendaEvent(title, start, end, false, location, 0xFF3366, 1)

    private val timed = event("Holiday gathering", at(2026, 12, 12, 18), at(2026, 12, 12, 21), location = "123 Main St")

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

    @Test
    fun a_task_carries_the_start_date_subject_and_the_event_details() {
        val title = formatter.title(timed)
        val details = EventText.details(timed, title, "Bring a side dish.", zone, us)
        assertEquals(
            ShareSpec("(12/12/2026) Holiday gathering", details, "org.tasks"),
            EventMenuActions.task(timed, title, "Bring a side dish.", zone, us),
        )
    }

    @Test
    fun a_slash_in_the_title_stays_in_the_subject() {
        val party = event("10/31 party", at(2026, 12, 12, 18), at(2026, 12, 12, 21))
        assertEquals(
            "(12/12/2026) 10/31 party",
            EventMenuActions.task(party, formatter.title(party), null, zone, us).subject,
        )
    }

    @Test
    fun an_untitled_event_uses_the_placeholder_without_zero_padding_the_date() {
        val untitled = event(null, at(2027, 1, 5, 18), at(2027, 1, 5, 21))
        assertEquals(
            "(1/5/2027) (No title)",
            EventMenuActions.task(untitled, formatter.title(untitled), null, zone, us).subject,
        )
    }

    @Test
    fun the_task_package_is_org_tasks() {
        assertEquals("org.tasks", EventMenuActions.TASKS)
    }

    @Test
    fun an_intent_sends_the_subject_and_text_to_the_target() {
        val intent = EventMenuActions.intent(ShareSpec("subject", "text", "org.tasks"))
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("text/plain", intent.type)
        assertEquals("subject", intent.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals("text", intent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("org.tasks", intent.`package`)
    }

    @Test
    fun an_intent_without_a_target_leaves_the_package_open() {
        assertNull(EventMenuActions.intent(ShareSpec("subject", "text", null)).`package`)
    }
}
