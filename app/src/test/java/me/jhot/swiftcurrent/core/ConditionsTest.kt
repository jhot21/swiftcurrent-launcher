package me.jhot.swiftcurrent.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConditionsTest {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun entry_without_conditions_field_decodes_with_empty_list() {
        val old = """{"id":"a","target":{"type":"me.jhot.swiftcurrent.core.Target.App","component":"pkg.a/.Main"}}"""
        val entry = json.decodeFromString(Entry.serializer(), old)
        assertEquals(emptyList<Condition>(), entry.conditions)
    }

    @Test
    fun conditions_round_trip() {
        val entry = Entry(
            "a", Target.App("pkg.a/.Main"),
            conditions = listOf(Condition.Bluetooth(null, "Any", true), Condition.MeldMode("church", false)),
        )
        val back = json.decodeFromString(Entry.serializer(), json.encodeToString(Entry.serializer(), entry))
        assertEquals(entry, back)
    }

    @Test
    fun old_launcher_data_without_conditions_loads() {
        val old = """{"version":1,"favorites":[{"id":"a","target":{"type":"me.jhot.swiftcurrent.core.Target.App","component":"pkg.a/.Main"},"customLabel":"Browser"}]}"""
        val data = json.decodeFromString(LauncherData.serializer(), old)
        assertEquals(1, data.version)
        assertTrue(data.favorites.single().conditions.isEmpty())
    }

    @Test
    fun wifi_round_trips_through_backup() {
        val entry = Entry(
            "a", Target.App("pkg.a/.Main"),
            conditions = listOf(Condition.Wifi("Home", listOf("a4:2b:00:00:00:1f"), false)),
        )
        val data = LauncherData(favorites = listOf(entry))
        val back = Backup.import(Backup.export(data)) as ImportResult.Ok
        assertEquals(entry.conditions, back.data.favorites.single().conditions)
    }

    @Test
    fun a_wifi_condition_saved_before_nearby_existed_means_connected() {
        val old = """{"type":"me.jhot.swiftcurrent.core.Condition.Wifi","ssid":"Home"}"""
        assertEquals(Condition.Wifi("Home"), kotlinx.serialization.json.Json.decodeFromString(Condition.serializer(), old))
    }

    @Test
    fun connected_and_nearby_are_different_subjects_and_nearby_round_trips() {
        val near = Condition.Wifi("Home", nearby = true)
        assertTrue(!near.sameSubjectAs(Condition.Wifi("Home")))
        val data = LauncherData(favorites = listOf(Entry("a", Target.App("pkg.a/.Main"), conditions = listOf(near))))
        val back = Backup.import(Backup.export(data)) as ImportResult.Ok
        assertEquals(listOf(near), back.data.favorites.single().conditions)
    }
}
