package me.jhot.swiftcurrent.clock.ring

import android.view.KeyEvent
import me.jhot.swiftcurrent.clock.VolumeButtons
import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeKeysTest {
    private val volumeKeys = listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)

    @Test
    fun eachSetting_answersEveryVolumeKey() {
        for (key in volumeKeys) {
            assertEquals(KeyAnswer.SYSTEM, volumeKeyAnswer(VolumeButtons.CONTROL, key))
            assertEquals(KeyAnswer.SNOOZE, volumeKeyAnswer(VolumeButtons.SNOOZE, key))
            assertEquals(KeyAnswer.STOP, volumeKeyAnswer(VolumeButtons.STOP, key))
            assertEquals(KeyAnswer.IGNORE, volumeKeyAnswer(VolumeButtons.NOTHING, key))
        }
    }

    @Test
    fun otherKeys_areTheSystems() {
        for (setting in VolumeButtons.entries) {
            assertEquals(KeyAnswer.SYSTEM, volumeKeyAnswer(setting, KeyEvent.KEYCODE_BACK))
            assertEquals(KeyAnswer.SYSTEM, volumeKeyAnswer(setting, KeyEvent.KEYCODE_POWER))
        }
    }
}
