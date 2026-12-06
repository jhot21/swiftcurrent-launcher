package me.jhot.swiftcurrent.clock.api

import android.content.Intent
import android.provider.AlarmClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import me.jhot.swiftcurrent.FakeDependenciesApp
import me.jhot.swiftcurrent.clock.Rule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = FakeDependenciesApp::class)
class ApiActivityTest {
    private fun start(intent: Intent): ApiActivity {
        val activity = Robolectric.buildActivity(ApiActivity::class.java, intent).setup().get()
        // The work runs off the main thread, then posts its toast and finish back to it.
        val deadline = System.currentTimeMillis() + 5_000
        while (!activity.isFinishing && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
            ShadowLooper.idleMainLooper()
        }
        return activity
    }

    // Until the editor exists, a create without skip UI is saved at once and only toasted.
    @Test
    fun setAlarm_savesTheAlarm_toastsAndFinishes() {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, 7)
            .putExtra(AlarmClock.EXTRA_MINUTES, 30)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Gym")
        val activity = start(intent)
        val fake = (activity.application as FakeDependenciesApp).fake

        assertTrue(activity.isFinishing)
        val saved = runBlocking { fake.alarmStore.readAll() }.single().first
        assertEquals("Gym", saved.label)
        assertEquals(LocalTime.of(7, 30), (saved.rule as Rule.Once).time)
        assertTrue(ShadowToast.getTextOfLatestToast().startsWith("Alarm set for "))
        assertEquals(1, fake.alarmReconciles.get())
    }

    @Test
    fun invalidRequest_savesNothingAndFinishes() {
        val activity = start(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, 99))
        val fake = (activity.application as FakeDependenciesApp).fake

        assertTrue(activity.isFinishing)
        assertEquals(0, runBlocking { fake.alarmStore.readAll() }.size)
    }
}
