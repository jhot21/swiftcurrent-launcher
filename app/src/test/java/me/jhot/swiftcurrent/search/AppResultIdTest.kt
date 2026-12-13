package me.jhot.swiftcurrent.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppResultIdTest {
    @Test
    fun an_app_id_gives_its_component_back() {
        // Stored in the usage database, so the text must never change.
        assertEquals("app:pkg.a/.Main", AppResultId.of("pkg.a/.Main"))
        assertEquals("pkg.a/.Main", AppResultId.componentOf("app:pkg.a/.Main"))
    }

    @Test
    fun any_other_result_has_no_component() {
        assertNull(AppResultId.componentOf("shortcut:pkg.a/nav"))
        assertNull(AppResultId.componentOf("contact:1"))
    }
}
