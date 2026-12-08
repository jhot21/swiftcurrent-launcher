package me.jhot.swiftcurrent.clock

/** How Do Not Disturb treats alarms right now. */
enum class Dnd {
    /** Off, or on in a way that lets alarms through. */
    ALARMS_SOUND,

    /** Priority mode with alarms not among the exceptions. */
    ALARMS_BLOCKED,

    /** Total silence: nothing sounds, alarms included. */
    TOTAL_SILENCE,
}

/**
 * The system state that decides whether alarms can ring and show themselves. Every default is the healthy value, and
 * a reader leaves a field at its default when it cannot read it, so an unreadable state never raises a false warning.
 */
data class HealthState(
    /** POST_NOTIFICATIONS is held and the app's notifications are on. */
    val notificationsAllowed: Boolean = true,
    /** The ringing channel's importance was turned down from high (or the channel blocked). */
    val ringChannelLowered: Boolean = false,
    /** NotificationManager.canUseFullScreenIntent. */
    val fullScreenAllowed: Boolean = true,
    /** AlarmManager.canScheduleExactAlarms. */
    val exactAlarmsAllowed: Boolean = true,
    /** The alarm stream is at zero. */
    val alarmVolumeZero: Boolean = false,
    val dnd: Dnd = Dnd.ALARMS_SOUND,
    /** Alarms whose next ring could not be set (Phase.NOT_SCHEDULED). */
    val notScheduled: Int = 0,
    /** Swiftcurrent holds the home role. */
    val homeApp: Boolean = true,
)

/** A system page that fixes a [Problem]. */
enum class FixPage { APP_NOTIFICATIONS, RING_CHANNEL, FULL_SCREEN, EXACT_ALARMS, SOUND, DND, HOME_APP }

/** Something that keeps alarms from ringing or showing as they should, with the page that fixes it; null is "try again". */
enum class Problem(val fix: FixPage?) {
    NOT_SCHEDULED(null),
    EXACT_ALARMS(FixPage.EXACT_ALARMS),
    DND_SILENCE(FixPage.DND),
    DND_BLOCKS_ALARMS(FixPage.DND),
    VOLUME_ZERO(FixPage.SOUND),
    NOTIFICATIONS(FixPage.APP_NOTIFICATIONS),
    NOT_HOME_APP(FixPage.HOME_APP),
    RING_CHANNEL(FixPage.RING_CHANNEL),
    FULL_SCREEN(FixPage.FULL_SCREEN),
}

object Health {
    /**
     * What is wrong, most severe first: alarms that will not ring at all, then ones that ring unheard, then ones that
     * ring without a screen to stop them. The home role matters only as the fallback that opens the ringing screen
     * when the system will not (notifications or full-screen intent off), so it is reported only then.
     */
    fun problems(state: HealthState): List<Problem> = buildList {
        if (state.notScheduled > 0) add(Problem.NOT_SCHEDULED)
        if (!state.exactAlarmsAllowed) add(Problem.EXACT_ALARMS)
        when (state.dnd) {
            Dnd.TOTAL_SILENCE -> add(Problem.DND_SILENCE)
            Dnd.ALARMS_BLOCKED -> add(Problem.DND_BLOCKS_ALARMS)
            Dnd.ALARMS_SOUND -> Unit
        }
        if (state.alarmVolumeZero) add(Problem.VOLUME_ZERO)
        if (!state.notificationsAllowed) add(Problem.NOTIFICATIONS)
        if (!state.homeApp && (!state.notificationsAllowed || !state.fullScreenAllowed)) add(Problem.NOT_HOME_APP)
        // With notifications off the channel's own setting does not matter yet: that problem comes first.
        if (state.notificationsAllowed && state.ringChannelLowered) add(Problem.RING_CHANNEL)
        if (!state.fullScreenAllowed) add(Problem.FULL_SCREEN)
    }
}
