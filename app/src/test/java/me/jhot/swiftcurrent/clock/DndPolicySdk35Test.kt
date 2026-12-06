package me.jhot.swiftcurrent.clock

import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode

/**
 * From Android 15 the policy in force (modes merged) is read, not the owner's own: priority mode with alarms excluded
 * there blocks, whatever the owner's policy says, and with alarms allowed there it does not.
 *
 * Its own class, kept off Robolectric's native runtime: loading that for a second SDK in the same test JVM fails
 * (FileSystemAlreadyExistsException while copying fonts, Robolectric 4.14.1).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class DndPolicySdk35Test {
    private val notifications = ApplicationProvider.getApplicationContext<android.content.Context>()
        .getSystemService(NotificationManager::class.java)

    private fun policy(categories: Int) = NotificationManager.Policy(categories, 0, 0)

    @Test
    fun priority_readsTheConsolidatedPolicy() {
        val shadow = shadowOf(notifications)
        shadow.setNotificationPolicyAccessGranted(true)
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)

        notifications.notificationPolicy = policy(NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS)
        shadow.setConsolidatedNotificationPolicy(policy(0))
        assertEquals(Dnd.ALARMS_BLOCKED, dndOf(notifications))

        notifications.notificationPolicy = policy(0)
        shadow.setConsolidatedNotificationPolicy(policy(NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS))
        assertEquals(Dnd.ALARMS_SOUND, dndOf(notifications))
    }
}
