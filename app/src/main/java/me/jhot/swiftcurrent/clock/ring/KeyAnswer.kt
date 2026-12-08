package me.jhot.swiftcurrent.clock.ring

import android.view.KeyEvent
import me.jhot.swiftcurrent.clock.VolumeButtons

/** What the ringing screen does with a key. */
enum class KeyAnswer { SYSTEM, SNOOZE, STOP, IGNORE }

/** The "Volume buttons during alarm" setting applied to [keyCode]: only volume keys are ever taken from the system. */
fun volumeKeyAnswer(setting: VolumeButtons, keyCode: Int): KeyAnswer {
    val volume = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
        keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
    if (!volume) return KeyAnswer.SYSTEM
    return when (setting) {
        VolumeButtons.CONTROL -> KeyAnswer.SYSTEM
        VolumeButtons.SNOOZE -> KeyAnswer.SNOOZE
        VolumeButtons.STOP -> KeyAnswer.STOP
        VolumeButtons.NOTHING -> KeyAnswer.IGNORE
    }
}
