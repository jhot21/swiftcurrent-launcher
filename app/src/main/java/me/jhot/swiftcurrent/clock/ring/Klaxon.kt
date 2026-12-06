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
import android.os.Looper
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
     * sound that fails, then or later, gives way to the next. Vibrates when [vibrate], or when there is no sound.
     */
    fun start(sounds: List<Uri>, vibrate: Boolean, crescendo: Duration)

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
 * depends on a notification. Callbacks run on the main thread; calls may come from any thread.
 */
class AndroidKlaxon(context: Context) : Klaxon {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val vibrator = app.getSystemService(VibratorManager::class.java).defaultVibrator
    private val main = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes).build()

    private var player: MediaPlayer? = null
    private val queue = ArrayDeque<Uri>()
    private var rampStart = 0L
    private var rampMillis = 0L
    private var active = false

    private val ramp = object : Runnable {
        override fun run() {
            if (applyVolume()) main.postDelayed(this, RAMP_STEP_MS)
        }
    }
    private val modeChanged = AudioManager.OnModeChangedListener { main.post { applyVolume() } }

    @Synchronized
    override fun start(sounds: List<Uri>, vibrate: Boolean, crescendo: Duration) {
        stop()
        active = true
        queue.addAll(sounds)
        rampStart = SystemClock.elapsedRealtime()
        rampMillis = crescendo.toMillis()
        try {
            audio.requestAudioFocus(focus)
            audio.addOnModeChangedListener({ main.post(it) }, modeChanged)
        } catch (e: RuntimeException) {
            Log.w(TAG, "audio focus or call watch unavailable", e)
        }
        playNext()
        if (vibrate || sounds.isEmpty()) {
            try {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(VIBRATION, 0),
                    VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
                )
            } catch (e: RuntimeException) {
                Log.e(TAG, "cannot vibrate", e)
            }
        }
        main.post(ramp)
    }

    @Synchronized
    override fun stop() {
        active = false
        main.removeCallbacks(ramp)
        queue.clear()
        player?.let {
            try {
                it.stop()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "player was not playing", e)
            }
            it.release()
        }
        player = null
        try {
            vibrator.cancel()
            audio.abandonAudioFocusRequest(focus)
            audio.removeOnModeChangedListener(modeChanged)
        } catch (e: RuntimeException) {
            Log.w(TAG, "stop cleanup failed", e)
        }
    }

    /** Starts the next sound that prepares. Called with the lock held. */
    private fun playNext() {
        while (queue.isNotEmpty()) {
            val uri = queue.removeFirst()
            val next = MediaPlayer()
            try {
                next.setAudioAttributes(attributes)
                next.setDataSource(app, uri)
                next.isLooping = true
                next.setOnErrorListener { failed, what, extra ->
                    Log.e(TAG, "sound $uri failed while playing ($what, $extra)")
                    synchronized(this) {
                        if (player === failed && active) {
                            failed.release()
                            player = null
                            playNext()
                            applyVolume()
                        }
                    }
                    true
                }
                next.prepare()
                player = next
                applyVolume()
                next.start()
                return
            } catch (e: Exception) {
                Log.e(TAG, "cannot play $uri", e)
                next.release()
            }
        }
        Log.e(TAG, "no sound could be played")
    }

    /** Sets the volume for now; true while the crescendo is still rising. */
    @Synchronized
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

        // Off, on, off: half a second each way, repeated.
        val VIBRATION = longArrayOf(0, 500, 500)
    }
}
