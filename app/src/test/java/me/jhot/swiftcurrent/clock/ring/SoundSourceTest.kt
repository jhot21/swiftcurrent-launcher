package me.jhot.swiftcurrent.clock.ring

import android.net.Uri
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.SILENT
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
class SoundSourceTest {
    private val bundled = Uri.parse("android.resource://me.jhot.swiftcurrent/raw/alarm_fallback")
    private val system = Uri.parse("content://media/internal/audio/media/12")
    private val chosen = Uri.parse("content://media/external/audio/media/40")

    private fun alarm(ringtone: String?) =
        Alarm(1, Rule.Once(LocalTime.of(7, 0), LocalDate.of(2026, 12, 8)), "Up", enabled = true, ringtone = ringtone)

    private fun source(readable: (Uri) -> Boolean = { true }) = SoundSource(bundled, readable)

    @Test
    fun candidates_chosenThenSystemDefaultThenBundled() {
        assertEquals(listOf(chosen, system, bundled), source().candidates(alarm(chosen.toString()), system, unlocked = true))
        assertEquals(listOf(system, bundled), source().candidates(alarm(null), system, unlocked = true))
    }

    @Test
    fun candidates_missingFileFallsThroughToBundled() {
        val gone = Uri.parse("file:///storage/emulated/0/Alarms/deleted.ogg")
        val readable: (Uri) -> Boolean = { it != gone && it != system }
        assertEquals(listOf(bundled), source(readable).candidates(alarm(gone.toString()), system, unlocked = true))
        assertEquals(listOf(bundled), source(readable).candidates(alarm(gone.toString()), null, unlocked = true))
    }

    // Before the first unlock the user's own file is not even tried: its storage is not there yet.
    @Test
    fun candidates_locked_skipsUserFile() {
        assertEquals(listOf(system, bundled), source().candidates(alarm(chosen.toString()), system, unlocked = false))
    }

    @Test
    fun candidates_silent_isEmpty() {
        assertEquals(emptyList<Uri>(), source().candidates(alarm(SILENT), system, unlocked = true))
    }

    // A probe that throws is an unreadable sound, never a crash that leaves the alarm quiet.
    @Test
    fun candidates_probeThatThrows_countsAsUnreadable() {
        val throwing = source { if (it == bundled) true else throw SecurityException("no access") }
        assertEquals(listOf(bundled), throwing.candidates(alarm(chosen.toString()), system, unlocked = true))
    }

    // Before the first unlock the media store is not there; the settings provider keeps a copy of the default alarm sound.
    @Test
    fun systemDefault_beforeUnlock_isTheSettingsCopy() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals(android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI, SoundSource.systemDefault(context, unlocked = false))
    }

    @Test
    fun fallback_isSystemDefaultThenBundled() {
        assertEquals(listOf(system, bundled), source().fallback(system))
        assertEquals(listOf(bundled), source().fallback(null))
    }
}
