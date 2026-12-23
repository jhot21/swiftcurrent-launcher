package me.jhot.swiftcurrent.core

import kotlinx.serialization.Serializable

/** A state a favorite can depend on: it shows on Home only while every one of its conditions holds. */
@Serializable
sealed interface Condition {
    /** True: show while the state holds. False: show while it does not. */
    val whenTrue: Boolean

    fun withPolarity(whenTrue: Boolean): Condition

    /** Whether [other] is about the same thing, whatever its polarity or stored labels. */
    fun sameSubjectAs(other: Condition): Boolean

    /** A Bluetooth device is connected. A null [address] means any device; [name] is the last-known label. */
    @Serializable
    data class Bluetooth(val address: String?, val name: String, override val whenTrue: Boolean = true) : Condition {
        override fun withPolarity(whenTrue: Boolean) = copy(whenTrue = whenTrue)

        // A device is its address: the stored name is only a fallback label.
        override fun sameSubjectAs(other: Condition) = other is Bluetooth && other.address == address
    }

    /** The named Meld mode is active. */
    @Serializable
    data class MeldMode(val mode: String, override val whenTrue: Boolean = true) : Condition {
        override fun withPolarity(whenTrue: Boolean) = copy(whenTrue = whenTrue)

        override fun sameSubjectAs(other: Condition) = other is MeldMode && other.mode == mode
    }

    /**
     * The phone is on the named Wi-Fi network, or with [nearby] a scan shows it around, joined or not.
     * [accessPoints] are lowercase BSSIDs that pin it to particular access points; empty means any access
     * point with that name.
     */
    @Serializable
    data class Wifi(
        val ssid: String,
        val accessPoints: List<String> = emptyList(),
        override val whenTrue: Boolean = true,
        val nearby: Boolean = false,
    ) : Condition {
        override fun withPolarity(whenTrue: Boolean) = copy(whenTrue = whenTrue)

        override fun sameSubjectAs(other: Condition) = other is Wifi && other.ssid == ssid && other.nearby == nearby
    }
}

object ConditionEval {
    /** The thing the condition names (a paired device, a Meld mode) is known to no longer exist. */
    fun isBroken(c: Condition, s: ContextState): Boolean = when (c) {
        is Condition.Bluetooth -> c.address != null && s.pairedBluetooth?.let { c.address !in it } == true
        is Condition.MeldMode -> s.knownModes?.let { c.mode !in it } == true
        // A network name cannot be known to no longer exist.
        is Condition.Wifi -> false
    }

    /** Polarity applies only to known state, so unknown or broken hides the favorite either way. */
    fun holds(c: Condition, s: ContextState): Boolean {
        if (isBroken(c, s)) return false
        val state = when (c) {
            is Condition.Bluetooth -> s.connectedBluetooth?.let { if (c.address == null) it.isNotEmpty() else c.address in it }
            is Condition.MeldMode -> s.activeModes?.let { c.mode in it }
            is Condition.Wifi -> if (c.nearby) isNearby(c, s) else wifiMatches(c, s.wifi)
        } ?: return false
        return state == c.whenTrue
    }

    /** Null when [wifi] does not say: unread, name hidden, or the access point hidden on a pinned condition. */
    private fun wifiMatches(c: Condition.Wifi, wifi: WifiState?): Boolean? = when (wifi) {
        null, is WifiState.Hidden -> null
        WifiState.Off -> false
        is WifiState.Connected -> when {
            wifi.ssid != c.ssid -> false
            c.accessPoints.isEmpty() -> true
            else -> wifi.bssid?.let { it in c.accessPoints }
        }
    }

    /** The connection is proof on its own; otherwise null when there is no recent scan to say. */
    private fun isNearby(c: Condition.Wifi, s: ContextState): Boolean? {
        if (wifiMatches(c, s.wifi) == true) return true
        return s.nearby?.any { it.ssid == c.ssid && (c.accessPoints.isEmpty() || it.bssid in c.accessPoints) }
    }

    fun shown(e: Entry, s: ContextState): Boolean = e.conditions.all { holds(it, s) }
}
