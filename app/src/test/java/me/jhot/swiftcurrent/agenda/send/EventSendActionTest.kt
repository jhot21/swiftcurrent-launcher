package me.jhot.swiftcurrent.agenda.send

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.AgendaFormatter
import me.jhot.swiftcurrent.agenda.EnglishAgendaStrings
import me.jhot.swiftcurrent.agenda.EventText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class EventSendActionTest {
    private val zone = ZoneId.of("America/Denver")
    private val us = Locale.US
    private val formatter = AgendaFormatter(EnglishAgendaStrings, us)

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Instant =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, zone).toInstant()

    private fun event(title: String?, start: Instant, end: Instant, location: String? = null) =
        AgendaEvent(title, start, end, false, location, 0xFF3366, 1)

    private val timed = event("Holiday gathering", at(2026, 12, 12, 18), at(2026, 12, 12, 21), location = "123 Main St")

    @Test
    fun a_task_carries_the_start_date_subject_and_the_event_details() {
        val title = formatter.title(timed)
        val details = EventText.details(timed, title, "Bring a side dish.", zone, us)
        assertEquals(
            SendContent("(12/12/2026) Holiday gathering", details),
            TaskAction.content(EventDetails(timed, title, "Bring a side dish.", zone, us)),
        )
    }

    @Test
    fun a_slash_in_the_title_stays_in_the_subject() {
        val party = event("10/31 party", at(2026, 12, 12, 18), at(2026, 12, 12, 21))
        assertEquals(
            "(12/12/2026) 10/31 party",
            TaskAction.content(EventDetails(party, formatter.title(party), null, zone, us)).subject,
        )
    }

    @Test
    fun an_untitled_event_uses_the_placeholder_without_zero_padding_the_date() {
        val untitled = event(null, at(2027, 1, 5, 18), at(2027, 1, 5, 21))
        assertEquals(
            "(1/5/2027) (No title)",
            TaskAction.content(EventDetails(untitled, formatter.title(untitled), null, zone, us)).subject,
        )
    }

    @Test
    fun an_intent_sends_the_subject_and_text_to_the_target() {
        val intent = sendIntent(SendContent("subject", "text"), "org.tasks")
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
            MemoAction.content(EventDetails(event, title, description, zone, java.util.Locale.US))
        }

    private fun pinLine(location: String) = memoOf(location = location).text.lines().single { it.startsWith("\uD83D\uDCCD") }

    @Test
    fun a_memo_is_markdown_with_a_checklist_item_and_the_tag_last() {
        val memo = memoOf()
        assertEquals(
            "### Holiday gathering\nSat, Dec 12, 2026 · 6:00 PM–9:00 PM\n" +
                "📍 [123 Main St](<https://www.google.com/maps/search/?api=1&query=123%20Main%20St>)\n\n" +
                "Bring a side dish.\n\n- [ ] \n\n#event",
            memo.text,
        )
        assertEquals("Holiday gathering", memo.subject)
        assertEquals("me.mudkip.moememos", MemoAction.packageName)
    }

    @Test
    fun a_memo_leaves_out_what_the_event_does_not_have() {
        assertEquals(
            "### T\nSat, Dec 12, 2026 · 6:00 PM–9:00 PM\n\n- [ ] \n\n#event",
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
        val spec = ShareAction.content(EventDetails(event, "T", null, zone, Locale.US))
        assertEquals(SendContent("T", EventText.details(event, "T", null, zone, Locale.US)), spec)
        assertNull(ShareAction.packageName)

        val chooser = sendIntent(spec, ShareAction.packageName)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals(spec.text, send.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun a_memo_does_not_link_a_meeting_service_name_to_maps() {
        val start = Instant.parse("2026-12-12T18:00:00Z")
        val event = AgendaEvent("T", start, start.plusSeconds(3600), false, "Microsoft Teams Meeting", 0, 1)
        val lines = MemoAction.content(EventDetails(event, "T", null, ZoneId.of("UTC"), Locale.US)).text.lines()
        assertEquals("\uD83D\uDCCD Microsoft Teams Meeting", lines[2])
    }

    @Test
    fun an_action_for_an_app_is_offered_only_when_that_app_is_installed() {
        assertTrue(TaskAction.isAvailable(setOf("org.tasks")))
        assertFalse(TaskAction.isAvailable(setOf("me.mudkip.moememos")))
        assertTrue(ShareAction.isAvailable(emptySet()))
    }

    // Without its <queries> entry Android reports an installed app as absent, and the item never appears.
    @Test
    fun every_app_an_action_sends_to_is_declared_in_the_manifest_queries() {
        val queries = File("src/main/AndroidManifest.xml").readText().substringAfter("<queries>").substringBefore("</queries>")
        for (pkg in EventSendActions.all.mapNotNull { it.packageName }) {
            assertTrue(pkg, queries.contains("<package android:name=\"$pkg\" />"))
        }
        assertEquals(EventSendActions.all.size, EventSendActions.all.map { it.id }.toSet().size)
    }
}
