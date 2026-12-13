package me.jhot.swiftcurrent.shell

import android.content.Intent

/** What the shell asks about permissions and the lock service: which are held, and which a start would need. */
interface Permissions {
    fun permissionGranted(permission: String): Boolean = false

    /**
     * The permission the activity that would open [intent] demands and this app lacks, or null when it needs none
     * or it is held. Blocking (package manager).
     */
    fun permissionNeededToStart(intent: Intent): String? = null
    fun contactsGranted(): Boolean
    fun calendarGranted(): Boolean

    /** True while the lock accessibility service is connected, i.e. quick lock can work. */
    fun lockServiceOn(): Boolean
}
