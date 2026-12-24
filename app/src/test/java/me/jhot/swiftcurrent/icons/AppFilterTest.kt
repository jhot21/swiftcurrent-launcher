package me.jhot.swiftcurrent.icons

import android.util.Xml
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.StringReader

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class AppFilterTest {
    private fun parse(xml: String) = parseAppFilter(Xml.newPullParser().apply { setInput(StringReader(xml)) })

    @Test
    fun maps_each_component_to_its_drawable() {
        val map = parse(
            """
            <resources>
              <iconback img1="back"/>
              <item component="ComponentInfo{a.b/a.b.Main}" drawable="ab"/>
              <item component="ComponentInfo{c.d/.Start}" drawable="cd"/>
              <item component=":BROWSER" drawable="web"/>
              <item component="ComponentInfo{e.f}" drawable="ef"/>
              <item component="ComponentInfo{g.h/g.h.Main}"/>
            </resources>
            """,
        )
        assertEquals(mapOf("a.b/a.b.Main" to "ab", "c.d/c.d.Start" to "cd"), map)
    }

    /** Packs are written by hand; a file that breaks off keeps what was read. */
    @Test
    fun a_broken_file_keeps_what_came_before_the_break() {
        assertEquals(mapOf("a/a.M" to "x"), parse("""<resources><item component="ComponentInfo{a/a.M}" drawable="x"/><item <"""))
    }

    @Test
    fun the_first_entry_for_a_component_wins() {
        val item = { d: String -> """<item component="ComponentInfo{a/a.M}" drawable="$d"/>""" }
        assertEquals(mapOf("a/a.M" to "one"), parse("<resources>${item("one")}${item("two")}</resources>"))
    }
}
