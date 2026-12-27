package me.jhot.swiftcurrent.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResultIdTest {
    // Usage and recents are stored under these strings, so their form must never change.
    @Test
    fun ids_keepTheirStoredForm() {
        assertEquals("app:pkg.a/.Main", ResultId.app("pkg.a/.Main"))
        assertEquals("shortcut:pkg.a/new", ResultId.shortcut("pkg.a/new"))
        assertEquals("contact:7", ResultId.contact(7))
    }

    @Test
    fun parse_readsEachKindBack() {
        assertEquals(ResultPayload.App("pkg.a/.Main"), ResultId.parse(ResultId.app("pkg.a/.Main")))
        assertEquals(ResultPayload.Shortcut("pkg.a/new"), ResultId.parse(ResultId.shortcut("pkg.a/new")))
        assertEquals(ResultPayload.Contact(7), ResultId.parse(ResultId.contact(7)))
    }

    // A way to reach a contact is ContactActionKey's id, not the contact's row; event and web rows carry nothing.
    @Test
    fun parse_ofAnyOtherId_isNull() {
        listOf("contact:7|call|555", "contact:x", "event:3", "web:!g", "pkg.a").forEach { assertNull(it, ResultId.parse(it)) }
    }
}
