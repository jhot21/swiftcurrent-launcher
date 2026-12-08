package me.jhot.swiftcurrent.clock

import org.junit.Assert.assertEquals
import org.junit.Test

class HealthTest {
    private fun problems(state: HealthState) = Health.problems(state)

    @Test
    fun healthy_hasNoProblems() = assertEquals(emptyList<Problem>(), problems(HealthState()))

    @Test
    fun notificationsOff() = assertEquals(listOf(Problem.NOTIFICATIONS), problems(HealthState(notificationsAllowed = false)))

    @Test
    fun ringChannelLowered() = assertEquals(listOf(Problem.RING_CHANNEL), problems(HealthState(ringChannelLowered = true)))

    @Test
    fun ringChannel_notReportedUnderNotificationsOff() =
        assertEquals(listOf(Problem.NOTIFICATIONS), problems(HealthState(notificationsAllowed = false, ringChannelLowered = true)))

    @Test
    fun fullScreenDenied() = assertEquals(listOf(Problem.FULL_SCREEN), problems(HealthState(fullScreenAllowed = false)))

    @Test
    fun exactAlarmsDenied() = assertEquals(listOf(Problem.EXACT_ALARMS), problems(HealthState(exactAlarmsAllowed = false)))

    @Test
    fun volumeZero() = assertEquals(listOf(Problem.VOLUME_ZERO), problems(HealthState(alarmVolumeZero = true)))

    @Test
    fun dndTotalSilence() = assertEquals(listOf(Problem.DND_SILENCE), problems(HealthState(dnd = Dnd.TOTAL_SILENCE)))

    @Test
    fun dndPriorityWithoutAlarms() = assertEquals(listOf(Problem.DND_BLOCKS_ALARMS), problems(HealthState(dnd = Dnd.ALARMS_BLOCKED)))

    @Test
    fun notScheduled() = assertEquals(listOf(Problem.NOT_SCHEDULED), problems(HealthState(notScheduled = 2)))

    @Test
    fun notHomeApp_aloneIsFine() = assertEquals(emptyList<Problem>(), problems(HealthState(homeApp = false)))

    @Test
    fun notHomeApp_withNotificationsOff() =
        assertEquals(listOf(Problem.NOTIFICATIONS, Problem.NOT_HOME_APP), problems(HealthState(homeApp = false, notificationsAllowed = false)))

    @Test
    fun notHomeApp_withFullScreenDenied() =
        assertEquals(listOf(Problem.NOT_HOME_APP, Problem.FULL_SCREEN), problems(HealthState(homeApp = false, fullScreenAllowed = false)))

    @Test
    fun several_mostSevereFirst() = assertEquals(
        listOf(Problem.NOT_SCHEDULED, Problem.EXACT_ALARMS, Problem.DND_SILENCE, Problem.VOLUME_ZERO, Problem.NOT_HOME_APP, Problem.RING_CHANNEL, Problem.FULL_SCREEN),
        problems(
            HealthState(
                ringChannelLowered = true, fullScreenAllowed = false, exactAlarmsAllowed = false, alarmVolumeZero = true,
                dnd = Dnd.TOTAL_SILENCE, notScheduled = 1, homeApp = false,
            ),
        ),
    )

    @Test
    fun eachProblemHasAFixOrIsRetried() {
        // Only an alarm that could not be set is fixed by trying again; every other problem names its system page.
        assertEquals(listOf(Problem.NOT_SCHEDULED), Problem.entries.filter { it.fix == null })
    }
}
