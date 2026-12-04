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

    private fun memoOf(title: String = "Holiday gathering", location: String? = "123 Main St", description: String? = "Bring a side dish.") =
        java.time.ZoneId.of("UTC").let { zone ->
            val start = java.time.Instant.parse("2026-12-12T18:00:00Z")
            val event = AgendaEvent(title, start, start.plusSeconds(3 * 3600), false, location, 0, 1)
            EventMenuActions.memo(event, title, description, zone, java.util.Locale.US)
        }

    private fun pinLine(location: String) = memoOf(location = location).text.lines().single { it.startsWith("\uD83D\uDCCD") }

    @Test
    fun a_memo_is_markdown_ending_in_an_empty_checklist_item() {
        val memo = memoOf()
        assertEquals(
            "### Holiday gathering\nSat, Dec 12, 2026 · 6:00 PM–9:00 PM\n" +
                "📍 [123 Main St](<https://www.google.com/maps/search/?api=1&query=123%20Main%20St>)\n\n" +
                "Bring a side dish.\n\n#event\n\n- [ ] ",
            memo.text,
        )
        assertEquals("Holiday gathering", memo.subject)
        assertEquals("me.mudkip.moememos", memo.targetPackage)
    }

    @Test
    fun a_memo_leaves_out_what_the_event_does_not_have() {
        assertEquals(
            "### T\nSat, Dec 12, 2026 · 6:00 PM–9:00 PM\n\n#event\n\n- [ ] ",
            memoOf(title = "T", location = null, description = null).text,
        )
    }

    @Test
    fun a_memo_location_is_a_link_that_survives_markdown() {
        assertEquals("📍 [https://example.com/r](<https://example.com/r>)", pinLine("https://example.com/r"))
        assertEquals(
            """📍 [Room \[2\] \\ B](<https://www.google.com/maps/search/?api=1&query=Room%20%5B2%5D%20%5C%20B>)""",
            pinLine("""Room [2] \ B"""),
        )
        assertEquals(
            "📍 [1 Main St Springfield](<https://www.google.com/maps/search/?api=1&query=1%20Main%20St%20Springfield>)",
            pinLine("1 Main St\nSpringfield"),
        )
        assertEquals("### Big party", memoOf(title = "Big\nparty").text.lines().first())
    }

    @Test
    fun share_has_no_target_and_asks_who_to_send_to() {
        val zone = ZoneId.of("UTC")
        val start = Instant.parse("2026-12-12T18:00:00Z")
        val event = AgendaEvent("T", start, start.plusSeconds(3600), false, "123 Main St", 0, 1)
        val spec = EventMenuActions.share(event, "T", null, zone, Locale.US)
        assertEquals(ShareSpec("T", EventText.details(event, "T", null, zone, Locale.US), null), spec)

        val chooser = EventMenuActions.intent(spec)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals(spec.text, send.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun a_location_that_only_names_a_meeting_service_is_not_somewhere_to_map() {
        for (name in listOf("Microsoft Teams Meeting", "Zoom", "zoom meeting", " Google Meet ", "Webex")) {
            assertEquals(name, emptyList<EventLink>(), EventMenuActions.links(name, null))
            assertEquals(name, listOf(EventLink.Kind.LINK), EventMenuActions.links(name, "zoom.us/j/1").map { it.kind })
        }
        // A real place that happens to share a word is still a place.
        assertEquals(listOf(EventLink.Kind.MAPS), EventMenuActions.links("Zoom Room, 123 Main St", null).map { it.kind })
    }

    @Test
    fun a_memo_does_not_link_a_meeting_service_name_to_maps() {
        val start = Instant.parse("2026-12-12T18:00:00Z")
        val event = AgendaEvent("T", start, start.plusSeconds(3600), false, "Microsoft Teams Meeting", 0, 1)
        val lines = EventMenuActions.memo(event, "T", null, ZoneId.of("UTC"), Locale.US).text.lines()
        assertEquals("\uD83D\uDCCD Microsoft Teams Meeting", lines[2])
    }
}
