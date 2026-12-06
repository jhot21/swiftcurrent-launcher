/*
 * The crescendo curve, the in-call volume and the in-call audio modes are derived from BlackyHawky/Clock
 * (AlarmKlaxon.java, AsyncRingtonePlayer.java and RingtoneUtils.java):
 *   Copyright (C) 2013 The Android Open Source Project
 *   modified
 *   SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package me.jhot.swiftcurrent.clock.ring

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import java.time.Duration
import kotlin.math.pow

private const val TAG = "Klaxon"

/** The sound and vibration of a ring, nothing else. */
interface Klaxon {
    /**
     * Plays the first of [sounds] that starts, looping, rising over [crescendo], replacing whatever was playing. Each
     * sound that fails, then or later, gives way to the next, and then to the bundled tone again, a few times. Vibrates
     * when [vibrate], when there is no sound, and when nothing would play, which it also reports through [onSilent].
     */
    fun start(sounds: List<Uri>, vibrate: Boolean, crescendo: Duration, onSilent: () -> Unit)

    fun stop()
}

/** Gain of the crescendo [fraction] of the way through: -40 dB to 0 dB, linear in decibels. */
internal fun crescendoVolume(fraction: Float): Float = 10f.pow((fraction.coerceIn(0f, 1f) * 40f - 40f) / 20f)

/** Quieter during a call, so the alarm is heard without drowning the call. */
internal const val IN_CALL_VOLUME = 0.14f

/** Audio modes in which a call is going on. */
internal fun inCall(mode: Int) = mode == AudioManager.MODE_IN_CALL ||
    mode == AudioManager.MODE_IN_COMMUNICATION ||
    mode == AudioManager.MODE_CALL_SCREENING ||
    mode == AudioManager.MODE_CALL_REDIRECT ||
    mode == AudioManager.MODE_COMMUNICATION_REDIRECT

/**
 * [MediaPlayer] on the alarm stream at the system alarm volume, and the vibrator with alarm attributes, so neither
 * depends on a notification. All work happens on one thread of its own, where the player's callbacks also arrive;
 * callers only post to it, so a slow prepare holds up nobody.
 */
class AndroidKlaxon(context: Context, private val bundled: Uri) : Klaxon {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val vibrator = app.getSystemService(VibratorManager::class.java).defaultVibrator
    private val thread = HandlerThread("klaxon").apply { start() }
    internal val looper: Looper = thread.looper
    private val handler = Handler(looper)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes).build()

    // Touched only on the klaxon thread.
    internal var player: MediaPlayer? = null
    private val queue = ArrayDeque<Uri>()
    private var retries = 0
    private var vibrating = false
    private var onSilent: () -> Unit = {}
    private var rampStart = 0L
    private var rampMillis = 0L

    private val ramp = object : Runnable {
        override fun run() {
            if (applyVolume()) handler.postDelayed(this, RAMP_STEP_MS)
        }
    }
    private val retry = Runnable { playNext() }
    private val modeChanged = AudioManager.OnModeChangedListener { applyVolume() }

    override fun start(sounds: List<Uri>, vibrate: Boolean, crescendo: Duration, onSilent: () -> Unit) {
        handler.post {
            halt()
            this.onSilent = onSilent
            queue.addAll(sounds)
            retries = 0
            rampStart = SystemClock.elapsedRealtime()
            rampMillis = crescendo.toMillis()
            try {
                audio.requestAudioFocus(focus)
                audio.addOnModeChangedListener({ handler.post(it) }, modeChanged)
            } catch (e: RuntimeException) {
                Log.w(TAG, "audio focus or call watch unavailable", e)
            }
            if (vibrate || sounds.isEmpty()) vibrate()
            // Silent by choice: vibration only, nothing to retry.
            if (sounds.isNotEmpty()) playNext()
            handler.post(ramp)
        }
    }

    override fun stop() {
        handler.post { halt() }
    }

    private fun halt() {
        handler.removeCallbacks(ramp)
        handler.removeCallbacks(retry)
        queue.clear()
        onSilent = {}
        release()
        try {
            vibrator.cancel()
            vibrating = false
            audio.abandonAudioFocusRequest(focus)
            audio.removeOnModeChangedListener(modeChanged)
        } catch (e: RuntimeException) {
            Log.w(TAG, "stop cleanup failed", e)
        }
    }

    private fun release() {
        player?.let {
            try {
                it.stop()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "player was not playing", e)
            }
            it.release()
        }
        player = null
    }

    private fun vibrate() {
        if (vibrating) return
        try {
            vibrator.vibrate(
                VibrationEffect.createWaveform(VIBRATION, 0),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
            )
            vibrating = true
        } catch (e: RuntimeException) {
            Log.e(TAG, "cannot vibrate", e)
        }
    }

    /** Starts the next sound that prepares; when none is left, the bundled tone again, then gives up loudly. */
    private fun playNext() {
        while (queue.isNotEmpty()) {
            val uri = queue.removeFirst()
            val next = MediaPlayer()
            try {
                next.setAudioAttributes(attributes)
                next.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK)
                next.setDataSource(app, uri)
                next.isLooping = true
                next.setOnErrorListener { failed, what, extra ->
                    // The media server dying (MEDIA_ERROR_SERVER_DIED) lands here too: the next sound, or a rebuild.
                    Log.e(TAG, "sound $uri failed while playing ($what, $extra)")
                    if (player === failed) {
                        release()
                        playNext()
                    }
                    true
                }
                next.prepare()
                player = next
                applyVolume()
                next.start()
                // The crescendo may have stopped while nothing played (after a retry): it goes on from here.
                handler.removeCallbacks(ramp)
                handler.post(ramp)
                return
            } catch (e: Exception) {
                Log.e(TAG, "cannot play $uri", e)
                next.release()
            }
        }
        if (retries < BUNDLED_RETRIES) {
            retries++
            queue.add(bundled)
            handler.postDelayed(retry, RETRY_DELAY_MS)
            return
        }
        Log.e(TAG, "no sound could be played")
        vibrate()
        try {
            onSilent()
        } catch (e: RuntimeException) {
            Log.e(TAG, "silence report failed", e)
        }
    }

    /** Sets the volume for now; true while the crescendo is still rising. */
    private fun applyVolume(): Boolean {
        val playing = player ?: return false
        val elapsed = SystemClock.elapsedRealtime() - rampStart
        val rising = rampMillis > 0 && elapsed < rampMillis
        val volume = when {
            inCall(audio.mode) -> IN_CALL_VOLUME
            rising -> crescendoVolume(elapsed.toFloat() / rampMillis)
            else -> 1f
        }
        try {
            playing.setVolume(volume, volume)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "cannot set volume", e)
        }
        return rising
    }

    private companion object {
        const val RAMP_STEP_MS = 50L
        const val BUNDLED_RETRIES = 3
        const val RETRY_DELAY_MS = 500L

        // Off, on, off: half a second each way, repeated.
        val VIBRATION = longArrayOf(0, 500, 500)
    }
}
