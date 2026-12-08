package me.jhot.swiftcurrent.clock.ring

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.Vibrator
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class KlaxonTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val bundled = Uri.parse("android.resource://me.jhot.swiftcurrent/raw/alarm_fallback")
    private val chosen = Uri.parse("content://media/external/audio/media/40")
    private val klaxon = AndroidKlaxon(context, bundled)
    private var silences = 0

    @After
    fun stop() {
        klaxon.stop()
        settle()
        ShadowMediaPlayer.resetStaticState()
    }

    /** Media the shadow player can open; anything else fails as an unreadable sound would. */
    private fun playable(uri: Uri) =
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(context, uri), ShadowMediaPlayer.MediaInfo(60_000, 0))

    private fun settle(time: Duration = Duration.ZERO) = shadowOf(klaxon.looper).idleFor(time)

    private fun start(vararg sounds: Uri, vibrate: Boolean = false) {
        klaxon.start(sounds.toList(), vibrate, Duration.ofSeconds(30)) { silences++ }
        settle()
    }

    private val vibrating get() = shadowOf(context.getSystemService(Vibrator::class.java)).isVibrating

    @Test
    fun aSoundThatFails_givesWayToTheBundledTone() {
        playable(bundled)
        start(chosen, bundled)

        assertTrue(klaxon.player!!.isPlaying)
        assertEquals(0, silences)
    }

    @Test
    fun nothingPlays_retriesTheBundledTone_thenVibratesAndReportsSilence() {
        start(chosen, bundled)
        settle(Duration.ofSeconds(10))

        assertEquals(1, silences)
        assertTrue(vibrating)
    }

    // The crescendo keeps rising for a sound that only started on a retry.
    @Test
    fun crescendo_reachesFullVolume_afterARetry() {
        start(chosen, bundled)
        playable(bundled)
        settle(Duration.ofSeconds(1))
        assertTrue(klaxon.player!!.isPlaying)

        settle(Duration.ofSeconds(40))

        assertEquals(1f, shadowOf(klaxon.player!!).leftVolume, 0.001f)
    }

    @Test
    fun bundledToneDyingWhilePlaying_isRebuilt() {
        playable(bundled)
        start(bundled)
        val first = klaxon.player!!

        shadowOf(first).invokeErrorListener(MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0)
        settle(Duration.ofSeconds(2))

        val second = klaxon.player!!
        assertNotSame(first, second)
        assertTrue(second.isPlaying)
        assertEquals(0, silences)
    }

    @Test
    fun startReturnsAtOnce_theWorkIsOnTheKlaxonThread() {
        playable(bundled)
        klaxon.start(listOf(bundled), false, Duration.ZERO) { silences++ }
        assertFalse(klaxon.looper == android.os.Looper.getMainLooper())
        settle()
        assertTrue(klaxon.player!!.isPlaying)
    }
}
