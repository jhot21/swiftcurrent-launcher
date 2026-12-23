package me.jhot.swiftcurrent.context

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SeenNetworksTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("seen-test", Context.MODE_PRIVATE)
    private fun store(max: Int = 50) = PrefsSeenNetworks(prefs, max)

    @Test
    fun most_recent_first_without_duplicates_and_kept_across_instances() {
        val seen = store()
        for (name in listOf("Home", "Office", "Home")) seen.record(name)
        assertEquals(listOf("Home", "Office"), store().names())
    }

    @Test
    fun the_oldest_name_drops_past_the_cap() {
        val seen = store()
        for (i in 1..51) seen.record("net$i")
        assertEquals(50, seen.names().size)
        assertEquals("net51", seen.names().first())
        assertEquals("net2", seen.names().last())
    }

    @Test
    fun forget_removes_a_name() {
        val seen = store()
        seen.record("Home")
        seen.record("Office")
        seen.forget("Office")
        assertEquals(listOf("Home"), seen.names())
    }

    @Test
    fun a_damaged_value_reads_as_empty_and_can_be_written_again() {
        for (bad in listOf("not json", "{\"a\":1}", "[1,")) {
            prefs.edit().putString("names", bad).commit()
            assertEquals(emptyList<String>(), store().names())
        }
        prefs.edit().putInt("names", 3).commit()
        assertEquals(emptyList<String>(), store().names())
        store().record("Home")
        assertEquals(listOf("Home"), store().names())
    }
}
