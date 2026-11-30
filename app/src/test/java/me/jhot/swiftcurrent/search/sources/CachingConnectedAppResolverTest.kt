package me.jhot.swiftcurrent.search.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CachingConnectedAppResolverTest {
    private val signal = "vnd.android.cursor.item/vnd.signal.contact"
    private var calls = 0
    private var answer: () -> ConnectedApp? = { ConnectedApp("Signal", "org.signal") }
    private val resolver = CachingConnectedAppResolver { _, _ -> calls++; answer() }

    @Test
    fun one_lookup_serves_every_row_of_a_mimetype() {
        assertEquals("Signal", resolver.appFor(signal, 1)?.name)
        assertEquals("Signal", resolver.appFor(signal, 2)?.name)
        assertEquals(1, calls)
    }

    @Test
    fun a_mimetype_no_app_opens_is_remembered_too() {
        answer = { null }
        assertNull(resolver.appFor(signal, 1))
        assertNull(resolver.appFor(signal, 2))
        assertEquals(1, calls)
    }

    @Test
    fun clearing_asks_again() {
        resolver.appFor(signal, 1)
        resolver.clear()
        resolver.appFor(signal, 1)
        assertEquals(2, calls)
    }

    @Test
    fun a_failed_lookup_is_not_kept() {
        answer = { error("binder died") }
        assertEquals(true, runCatching { resolver.appFor(signal, 1) }.isFailure)
        answer = { ConnectedApp("Signal", "org.signal") }
        assertEquals("Signal", resolver.appFor(signal, 1)?.name)
    }
}
