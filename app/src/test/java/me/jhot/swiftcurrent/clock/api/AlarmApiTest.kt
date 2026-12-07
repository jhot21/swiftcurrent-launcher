package me.jhot.swiftcurrent.clock.api

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class AlarmApiTest {
    private val zone = ZoneId.of("America/Denver")

    // 10:00 in Denver on Monday 2026-12-07.
    private val now = Instant.parse("2026-12-07T17:00:00Z")
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), ClockDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val store = RoomAlarmStore(db)
    private var reconciles = 0
    private val sent = mutableListOf<Pair<String, Token>>()

    private val actions = object : AlarmActions {
        override fun stopRinging(token: Token) { sent += "stopRinging" to token }
        override fun stopSnoozed(token: Token) { sent += "stopSnoozed" to token }
        override fun skipUpcoming(token: Token) { sent += "skipUpcoming" to token }
        override fun snooze(token: Token) { sent += "snooze" to token }
    }
    private val api = AlarmApi(store, { reconciles++ }, actions, { now }, { zone })

    @After
    fun close() = db.close()

    private fun once(h: Int, m: Int = 0, label: String = "") =
        Alarm(0, Rule.Once(LocalTime.of(h, m), LocalDate.of(2026, 12, 8)), label, enabled = true)

    private var legacy = 1L

    /** An alarm with an occurrence in [phase], scheduled and ringing at [at]. */
    private suspend fun seed(alarm: Alarm, phase: Phase, at: Instant): Token {
        val id = store.importAlarm(legacy++, alarm, Occurrence(0, 0, at, phase, at))
        return Token(id, 0, at)
    }

    private fun inHours(h: Long) = now.plus(Duration.ofHours(h))

    @Test
    fun create_savesTheAlarmAndAsksTheAlarmProcessToSetIt() = runTest {
        val alarm = once(7, 30, "Gym")
        val result = api.handle(ApiRequest.Create(alarm, skipUi = true))

        val saved = store.readAll().single().first
        assertEquals(alarm.copy(id = saved.id), saved)
        assertEquals(1, reconciles)
        assertEquals(ApiResult.Set(saved, Instant.parse("2026-12-08T14:30:00Z")), result)
    }

    // The caller asked for the owner to confirm: the editor opens with the alarm, and nothing is saved until Save.
    @Test
    fun create_withoutSkipUi_savesNothing_andAsksTheOwner() = runTest {
        val alarm = once(7, label = "Gym")
        assertEquals(ApiResult.Confirm(alarm), api.handle(ApiRequest.Create(alarm, skipUi = false)))
        assertEquals(0, store.readAll().size)
        assertEquals(0, reconciles)
    }

    @Test
    fun create_withoutSkipUi_beyondTheCap_isRefused() = runTest {
        repeat(MAX_ALARMS) { store.save(once(7, label = "a$it")) }
        assertTrue(api.handle(ApiRequest.Create(once(7), skipUi = false)) is ApiResult.Refused)
    }

    // A Tasker task run every evening must not pile up copies of the same alarm.
    @Test
    fun create_matchingADisabledPastOneOff_reEnablesItAtTheNextSuchTime() = runTest {
        val id = store.save(once(7, label = "Gym").copy(enabled = false, rule = Rule.Once(LocalTime.of(7, 0), LocalDate.of(2026, 12, 1))))
        val result = api.handle(ApiRequest.Create(once(7, label = "Gym").copy(vibrate = false), skipUi = true, setsVibrate = true))

        val saved = store.readAll().single().first
        assertEquals(id, saved.id)
        assertTrue(saved.enabled)
        assertEquals(false, saved.vibrate)
        assertEquals(Rule.Once(LocalTime.of(7, 0), LocalDate.of(2026, 12, 8)), saved.rule)
        assertEquals(1, reconciles)
        assertEquals(Instant.parse("2026-12-08T14:00:00Z"), (result as ApiResult.Set).ringsAt)
    }

    // A dated alarm for next week is the owner's own, not the alarm a Tasker task sets for tomorrow at that time.
    @Test
    fun create_atTheTimeOfALaterDatedAlarm_addsAnAlarmAndLeavesThatOneAlone() = runTest {
        val later = Rule.Once(LocalTime.of(7, 0), LocalDate.of(2026, 12, 15))
        val id = store.save(once(7, label = "Flight").copy(enabled = false, rule = later))
        api.handle(ApiRequest.Create(once(7, label = "Flight"), skipUi = true))

        val all = store.readAll().map { it.first }
        assertEquals(2, all.size)
        val kept = all.single { it.id == id }
        assertEquals(later, kept.rule)
        assertEquals(false, kept.enabled)
    }

    // Extras the caller left out are not the caller asking for the defaults: the owner's sound stays.
    @Test
    fun create_matchWithoutSoundExtras_keepsTheOwnersSound() = runTest {
        val owner = once(7, label = "Gym").copy(enabled = false, vibrate = false, ringtone = "content://media/internal/audio/media/9")
        val id = store.save(owner)
        api.handle(ApiRequest.Create(once(7, label = "Gym"), skipUi = true))

        val saved = store.readAll().single().first
        assertEquals(id, saved.id)
        assertTrue(saved.enabled)
        assertEquals(false, saved.vibrate)
        assertEquals("content://media/internal/audio/media/9", saved.ringtone)
    }

    @Test
    fun create_matchingADisabledPausedWeekly_keepsThePause() = runTest {
        val pause = LocalDate.of(2026, 12, 7)..LocalDate.of(2026, 12, 20)
        val weekly = Alarm(0, Rule.Weekly(LocalTime.of(6, 0), setOf(DayOfWeek.MONDAY), pause), "", enabled = false)
        val id = store.save(weekly)
        api.handle(ApiRequest.Create(Alarm(0, Rule.Weekly(LocalTime.of(6, 0), setOf(DayOfWeek.MONDAY)), "", enabled = true), skipUi = true))

        val saved = store.readAll().single().first
        assertEquals(id, saved.id)
        assertTrue(saved.enabled)
        assertEquals(weekly.rule, saved.rule)
    }

    @Test
    fun create_matchingAnEnabledPausedWeekly_changesNothing() = runTest {
        val pause = LocalDate.of(2026, 12, 7)..LocalDate.of(2026, 12, 20)
        val weekly = Alarm(0, Rule.Weekly(LocalTime.of(6, 0), setOf(DayOfWeek.MONDAY), pause), "", enabled = true)
        val token = seed(weekly, Phase.WAITING, Instant.parse("2026-12-21T13:00:00Z"))
        val before = store.readAll().single()
        val result = api.handle(ApiRequest.Create(Alarm(0, Rule.Weekly(LocalTime.of(6, 0), setOf(DayOfWeek.MONDAY)), "", enabled = true), skipUi = true))

        assertEquals(before, store.readAll().single())
        assertEquals(ApiResult.Set(before.first, token.scheduledFor), result)
        assertEquals(0, reconciles)
    }

    // A fresh rule dated tomorrow would end the ring under way.
    @Test
    fun create_matchingARingingOneOff_leavesItRinging() = runTest {
        seed(once(9, label = "Gym").copy(rule = Rule.Once(LocalTime.of(9, 59), LocalDate.of(2026, 12, 7))), Phase.RINGING, now.minusSeconds(30))
        val before = store.readAll().single()
        val result = api.handle(ApiRequest.Create(once(9, 59, "Gym"), skipUi = true))

        assertEquals(before, store.readAll().single())
        assertTrue(result is ApiResult.Set)
        assertEquals(0, reconciles)
    }

    // Each alarm arms several system alarms, and Android allows an app 500.
    @Test
    fun create_beyondTheCap_isRefused() = runTest {
        repeat(MAX_ALARMS) { store.save(once(7, label = "a$it")) }
        val result = api.handle(ApiRequest.Create(once(8), skipUi = true))
        assertEquals(ApiResult.Refused("too many alarms"), result)
        assertEquals(MAX_ALARMS, store.readAll().size)
        // A match is no new alarm, so it still works at the cap.
        assertTrue(api.handle(ApiRequest.Create(once(7, label = "a0"), skipUi = true)) is ApiResult.Set)
    }

    @Test
    fun create_otherLabelOrDays_isANewAlarm() = runTest {
        store.save(once(7, label = "Gym"))
        store.save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(DayOfWeek.MONDAY)), "", enabled = true))
        api.handle(ApiRequest.Create(once(7), skipUi = true))
        assertEquals(3, store.readAll().size)
    }

    @Test
    fun showAndInvalid_changeNothing() = runTest {
        assertEquals(ApiResult.Shown, api.handle(ApiRequest.Show))
        assertTrue(api.handle(ApiRequest.Invalid("bad")) is ApiResult.Refused)
        assertEquals(0, store.readAll().size)
        assertEquals(0, reconciles)
    }

    @Test
    fun dismiss_actsOnTheOccurrenceByItsPhase() = runTest {
        val ringing = seed(once(9, label = "a"), Phase.RINGING, now.minusSeconds(30))
        val snoozed = seed(once(8, label = "b"), Phase.SNOOZED, inHours(-1))
        val waiting = seed(once(11, label = "c"), Phase.WAITING, inHours(1))
        api.handle(ApiRequest.Dismiss(Search.Label("a")))
        api.handle(ApiRequest.Dismiss(Search.Label("b")))
        api.handle(ApiRequest.Dismiss(Search.Label("c")))
        assertEquals(listOf("stopRinging" to ringing, "stopSnoozed" to snoozed, "skipUpcoming" to waiting), sent)
    }

    @Test
    fun dismiss_matchingSeveral_asksWhichAndDoesNothingYet() = runTest {
        seed(once(11, label = "Gym"), Phase.WAITING, inHours(1))
        seed(once(12, label = "gym"), Phase.WAITING, inHours(2))
        val result = api.handle(ApiRequest.Dismiss(Search.Label("GYM")))
        assertTrue(result is ApiResult.Ambiguous)
        assertEquals(2, (result as ApiResult.Ambiguous).alarms.size)
        assertEquals(emptyList<Pair<String, Token>>(), sent)
    }

    // One alarm near and one days away: the far one cannot be dismissed, so there is nothing to choose between.
    @Test
    fun dismiss_onlyOneWithinADay_isNotAmbiguous() = runTest {
        val near = seed(once(11, label = "Gym"), Phase.WAITING, inHours(1))
        seed(once(12, label = "Gym"), Phase.WAITING, inHours(50))
        assertEquals(ApiResult.Dismissed(1), api.handle(ApiRequest.Dismiss(Search.Label("Gym"))))
        assertEquals(listOf("skipUpcoming" to near), sent)
    }

    @Test
    fun dismiss_searchAll_takesAll() = runTest {
        val a = seed(once(11), Phase.WAITING, inHours(1))
        val b = seed(once(12), Phase.WAITING, inHours(2))
        assertEquals(ApiResult.Dismissed(2), api.handle(ApiRequest.Dismiss(Search.All)))
        assertEquals(listOf("skipUpcoming" to a, "skipUpcoming" to b), sent)
    }

    @Test
    fun dismiss_noMatch_doesNothing() = runTest {
        seed(once(11, label = "Gym"), Phase.WAITING, inHours(1))
        // Turned off, so not set: nothing to dismiss.
        seed(once(12, label = "Work").copy(enabled = false), Phase.WAITING, inHours(2))
        assertEquals(ApiResult.NoMatch, api.handle(ApiRequest.Dismiss(Search.Label("Work"))))
        assertEquals(ApiResult.NoMatch, api.handle(ApiRequest.Dismiss(Search.Time(LocalTime.of(6, 0)))))
        assertEquals(emptyList<Pair<String, Token>>(), sent)
    }

    // As Clock: an upcoming alarm can be dismissed within the day before it rings, not further ahead.
    @Test
    fun dismiss_moreThanADayAhead_doesNothing() = runTest {
        seed(once(11), Phase.WAITING, inHours(25))
        assertEquals(ApiResult.NoMatch, api.handle(ApiRequest.Dismiss(Search.All)))
        assertEquals(emptyList<Pair<String, Token>>(), sent)
    }

    @Test
    fun dismiss_byTime_matchesTheWallTime() = runTest {
        val seven = seed(once(7, 30), Phase.WAITING, Instant.parse("2026-12-08T14:30:00Z"))
        seed(once(8), Phase.WAITING, Instant.parse("2026-12-08T15:00:00Z"))
        api.handle(ApiRequest.Dismiss(Search.Time(LocalTime.of(7, 30))))
        assertEquals(listOf("skipUpcoming" to seven), sent)
    }

    @Test
    fun dismiss_next_isTheEarliestNotRinging() = runTest {
        seed(once(9), Phase.RINGING, now.minusSeconds(30))
        val next = seed(once(11), Phase.WAITING, inHours(1))
        seed(once(12), Phase.WAITING, inHours(2))
        api.handle(ApiRequest.Dismiss(Search.Next))
        assertEquals(listOf("skipUpcoming" to next), sent)
    }

    @Test
    fun dismiss_unspecified_isTheRingingAlarm_elseTheOnlyOneSet() = runTest {
        val ringing = seed(once(9), Phase.RINGING, now.minusSeconds(30))
        val waiting = seed(once(11), Phase.WAITING, inHours(1))
        api.handle(ApiRequest.Dismiss(Search.Unspecified))
        assertEquals(listOf("stopRinging" to ringing), sent)

        store.delete(ringing.alarmId)
        sent.clear()
        api.handle(ApiRequest.Dismiss(Search.Unspecified))
        assertEquals(listOf("skipUpcoming" to waiting), sent)
    }

    @Test
    fun snooze_snoozesTheRingingAlarm() = runTest {
        val ringing = seed(once(9), Phase.RINGING, now.minusSeconds(30))
        seed(once(11), Phase.WAITING, inHours(1))
        assertEquals(ApiResult.Snoozed(1), api.handle(ApiRequest.Snooze(null)))
        assertEquals(listOf("snooze" to ringing), sent)
    }

    @Test
    fun snooze_withNothingRinging_doesNothing() = runTest {
        seed(once(11), Phase.WAITING, inHours(1))
        assertEquals(ApiResult.NoMatch, api.handle(ApiRequest.Snooze(5)))
        assertEquals(emptyList<Pair<String, Token>>(), sent)
    }
}
