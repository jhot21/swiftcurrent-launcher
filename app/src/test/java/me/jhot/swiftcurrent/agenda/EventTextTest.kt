package me.jhot.swiftcurrent.agenda

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class EventTextTest {
    @Test
    fun plain_text_that_looks_like_html_but_is_not_known_html_passes_through() {
        assertEquals("Bring chips\nand <https://x.example>", EventText.plain("Bring chips\nand <https://x.example>"))
    }

    @Test
    fun an_html_link_becomes_its_text_and_url() {
        assertEquals(
            "Bring chips\nJoin (https://zoom.us/j/1)",
            EventText.plain("""<p>Bring chips</p><a href="https://zoom.us/j/1">Join</a>"""),
        )
    }

    @Test
    fun newlines_survive_when_the_only_html_is_inline() {
        assertEquals(
            "Bring chips\nand dip\nJoin (https://zoom.us/j/1)",
            EventText.plain("Bring chips\nand dip\n<a href=\"https://zoom.us/j/1\">Join</a>"),
        )
    }

    @Test
    fun a_null_description_is_empty() {
        assertEquals("", EventText.plain(null))
    }

    @Test
    fun a_link_whose_text_is_its_url_is_not_repeated() {
        assertEquals("https://zoom.us/j/1", EventText.plain("""<a href="https://zoom.us/j/1">https://zoom.us/j/1</a>"""))
    }

    @Test
    fun html_breaks_collapse_to_at_most_two_newlines() {
        assertEquals("a\n\nb", EventText.plain("<br><p>a</p><br><br><br><p>b</p><br>"))
    }
}
