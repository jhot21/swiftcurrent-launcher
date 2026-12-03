package me.jhot.swiftcurrent.alarms

import java.time.Instant

/** What the alarm logic needs from Android, so its ordering can be tested against a fake. */
interface AlarmPlatform {
    /** True when opening the clock app will work: the home role is held, or the launcher is in the foreground. */
    fun canLaunch(): Boolean
    fun screenOn(): Boolean
    fun isHome(): Boolean

    /** False when nothing took the request. A launch Android blocks in the background still answers true. */
    fun set(at: Instant, label: String): Boolean
    fun dismiss(label: String): Boolean

    /** The moment the clock app needs before the next request or before it is covered again. */
    suspend fun settle()

    /** Brings the launcher back over the clock app, which a dismissal leaves in front. */
    fun returnHome()

    /** One wake-up at [at]; null cancels it. */
    fun schedule(at: Instant?)
}
