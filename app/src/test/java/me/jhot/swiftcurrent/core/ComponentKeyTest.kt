package me.jhot.swiftcurrent.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ComponentKeyTest {
    @Test
    fun splits_a_flattened_component_into_package_and_class() {
        val key = ComponentKey("a.b/.Main")
        assertEquals("a.b", key.packageName)
        assertEquals(".Main", key.className)
        assertEquals("a.b/.Main", key.flat)
    }

    @Test
    fun a_component_without_a_slash_is_all_package() {
        val key = ComponentKey("a.b")
        assertEquals("a.b", key.packageName)
        assertEquals("", key.className)
    }
}
