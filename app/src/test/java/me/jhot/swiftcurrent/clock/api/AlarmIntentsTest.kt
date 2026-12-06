package me.jhot.swiftcurrent.clock.api

import android.content.Intent
import android.provider.AlarmClock
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.SILENT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
class AlarmIntentsTest {
    private val zone = ZoneId.of("America/Denver")

    // 10:00 in Denver on Monday 2026-12-07.
    private val now = Instant.parse("2026-12-07T17:00:00Z")

    private fun set(hour: Int? = 7, minutes: Int? = 30) = Intent(AlarmClock.ACTION_SET_ALARM).apply {
        hour?.let { putExtra(AlarmClock.EXTRA_HOUR, it) }
        minutes?.let { putExtra(AlarmClock.EXTRA_MINUTES, it) }
    }

    private fun parse(intent: Intent) = AlarmIntents.parse(intent, now, zone)

    private fun create(intent: Intent) = parse(intent) as ApiRequest.Create

    @Test
    fun hourAndMinutes_makeAOneOffAtTheNextSuchTime() {
        val alarm = create(set(7, 30)).alarm
        assertEquals(Rule.Once(LocalTime.of(7, 30), LocalDate.of(2026, 12, 8)), alarm.rule)
        assertEquals(0L, alarm.id)
        assertTrue(alarm.enabled)
        assertEquals("", alarm.label)
        assertTrue(alarm.vibrate)
        assertNull(alarm.ringtone)
    }

    @Test
    fun laterToday_isToday() {
        assertEquals(Rule.Once(LocalTime.of(11, 0), LocalDate.of(2026, 12, 7)), create(set(11, 0)).alarm.rule)
    }

    @Test
    fun noMinutes_isOnTheHour() {
        assertEquals(LocalTime.of(7, 0), (create(set(7, null)).alarm.rule as Rule.Once).time)
    }

    @Test
    fun days_makeAWeeklyAlarm() {
        val intent = set(6, 45).putExtra(
            AlarmClock.EXTRA_DAYS,
            arrayListOf(Calendar.SUNDAY, Calendar.MONDAY, Calendar.SATURDAY),
        )
        assertEquals(
            Rule.Weekly(LocalTime.of(6, 45), setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.SATURDAY)),
            create(intent).alarm.rule,
        )
    }

    @Test
    fun everyCalendarDay_mapsToItsWeekday() {
        val expected = mapOf(
            Calendar.SUNDAY to DayOfWeek.SUNDAY,
            Calendar.MONDAY to DayOfWeek.MONDAY,
            Calendar.TUESDAY to DayOfWeek.TUESDAY,
            Calendar.WEDNESDAY to DayOfWeek.WEDNESDAY,
            Calendar.THURSDAY to DayOfWeek.THURSDAY,
            Calendar.FRIDAY to DayOfWeek.FRIDAY,
            Calendar.SATURDAY to DayOfWeek.SATURDAY,
        )
        for ((day, weekday) in expected) {
            val intent = set().putExtra(AlarmClock.EXTRA_DAYS, arrayListOf(day))
            assertEquals(setOf(weekday), (create(intent).alarm.rule as Rule.Weekly).days)
        }
    }

    @Test
    fun daysAsAnIntArray_areTakenToo() {
        val intent = set().putExtra(AlarmClock.EXTRA_DAYS, intArrayOf(Calendar.WEDNESDAY))
        assertEquals(setOf(DayOfWeek.WEDNESDAY), (create(intent).alarm.rule as Rule.Weekly).days)
    }

    @Test
    fun noDays_isAOneOff() {
        val intent = set().putExtra(AlarmClock.EXTRA_DAYS, arrayListOf<Int>())
        assertTrue(create(intent).alarm.rule is Rule.Once)
    }

    @Test
    fun message_isTheLabel_trimmedAndCapped() {
        assertEquals("Gym", create(set().putExtra(AlarmClock.EXTRA_MESSAGE, "  Gym\n")).alarm.label)
        val long = "x".repeat(500)
        assertEquals(AlarmIntents.LABEL_MAX, create(set().putExtra(AlarmClock.EXTRA_MESSAGE, long)).alarm.label.length)
    }

    // Line and paragraph separators, bidi controls and zero-width characters could disguise a label.
    @Test
    fun message_invisibleAndLayoutCharacters_becomeSpaces() {
        val raw = "a\u2028b\u2029c\u202Ed\u200Be\u2066f\u0007g"
        assertEquals("a b c d e f g", create(set().putExtra(AlarmClock.EXTRA_MESSAGE, raw)).alarm.label)
    }

    @Test
    fun message_hugeInput_isCappedWithoutSplittingAPair() {
        val raw = "\uD83D\uDE00".repeat(100_000)
        val label = create(set().putExtra(AlarmClock.EXTRA_MESSAGE, raw)).alarm.label
        assertTrue(label.length <= AlarmIntents.LABEL_MAX)
        assertTrue(!Character.isHighSurrogate(label.last()))
    }

    @Test
    fun soundExtras_sayWhetherTheCallerGaveThem() {
        val bare = create(set())
        assertEquals(false, bare.setsVibrate)
        assertEquals(false, bare.setsRingtone)
        val given = create(set().putExtra(AlarmClock.EXTRA_VIBRATE, false).putExtra(AlarmClock.EXTRA_RINGTONE, AlarmClock.VALUE_RINGTONE_SILENT))
        assertEquals(true, given.setsVibrate)
        assertEquals(true, given.setsRingtone)
        // A sound refused for safety is not the caller's choice of the default.
        assertEquals(false, create(set().putExtra(AlarmClock.EXTRA_RINGTONE, "file:///sdcard/a.mp3")).setsRingtone)
        assertEquals(false, create(set().putExtra(AlarmClock.EXTRA_VIBRATE, "no")).setsVibrate)
    }

    @Test
    fun vibrateFalse_isKept() {
        assertEquals(false, create(set().putExtra(AlarmClock.EXTRA_VIBRATE, false)).alarm.vibrate)
    }

    @Test
    fun silentRingtone_isSilent() {
        val intent = set().putExtra(AlarmClock.EXTRA_RINGTONE, AlarmClock.VALUE_RINGTONE_SILENT)
        assertEquals(SILENT, create(intent).alarm.ringtone)
    }

    @Test
    fun mediaAndResourceRingtones_areKept() {
        val media = "content://media/internal/audio/media/42"
        assertEquals(media, create(set().putExtra(AlarmClock.EXTRA_RINGTONE, media)).alarm.ringtone)
        val resource = "android.resource://com.example/raw/beep"
        assertEquals(resource, create(set().putExtra(AlarmClock.EXTRA_RINGTONE, resource)).alarm.ringtone)
    }

    // A file, or a provider the caller runs, may be unreadable when the alarm rings; the default sound is not.
    @Test
    fun otherRingtones_fallBackToTheDefault() {
        for (uri in listOf(
            "file:///sdcard/a.mp3",
            "content://com.example.provider/a.mp3",
            "content://10@media/internal/audio/media/42",
            "content://settings/system/alarm_alert",
            "not a uri",
            "",
        )) {
            assertNull(uri, create(set().putExtra(AlarmClock.EXTRA_RINGTONE, uri)).alarm.ringtone)
        }
    }

    @Test
    fun skipUi_isPassedOn() {
        assertEquals(false, create(set()).skipUi)
        assertEquals(true, create(set().putExtra(AlarmClock.EXTRA_SKIP_UI, true)).skipUi)
    }

    @Test
    fun outOfRange_isInvalid() {
        for (intent in listOf(
            set(24, 0),
            set(-1, 0),
            set(7, 60),
            set(7, -1),
            set().putExtra(AlarmClock.EXTRA_DAYS, arrayListOf(0)),
            set().putExtra(AlarmClock.EXTRA_DAYS, arrayListOf(8)),
        )) {
            assertTrue(parse(intent) is ApiRequest.Invalid)
        }
    }

    // Extras come from any app holding the permission: a wrong type is refused or ignored, never a crash.
    @Test
    fun wrongExtraType_doesNotCrash() {
        assertTrue(parse(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, "7")) is ApiRequest.Invalid)
        assertTrue(parse(set().putExtra(AlarmClock.EXTRA_MINUTES, 3.5)) is ApiRequest.Invalid)
        assertTrue(parse(set().putExtra(AlarmClock.EXTRA_DAYS, arrayListOf("MONDAY"))) is ApiRequest.Invalid)
        assertTrue(parse(set().putExtra(AlarmClock.EXTRA_DAYS, "2")) is ApiRequest.Invalid)

        val alarm = create(
            set()
                .putExtra(AlarmClock.EXTRA_MESSAGE, 5)
                .putExtra(AlarmClock.EXTRA_VIBRATE, "no")
                .putExtra(AlarmClock.EXTRA_RINGTONE, 3)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, "yes"),
        ).alarm
        assertEquals("", alarm.label)
        assertTrue(alarm.vibrate)
        assertNull(alarm.ringtone)
        assertTrue(parse(Intent(AlarmClock.ACTION_SNOOZE_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, "5")) is ApiRequest.Invalid)
        assertTrue(parse(Intent(AlarmClock.ACTION_DISMISS_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, 1)) is ApiRequest.Invalid)
    }

    @Test
    fun noHour_showsList() {
        assertEquals(ApiRequest.Show, parse(Intent(AlarmClock.ACTION_SET_ALARM)))
        assertEquals(ApiRequest.Show, parse(Intent(AlarmClock.ACTION_SHOW_ALARMS)))
    }

    @Test
    fun otherActions_areInvalid() {
        assertTrue(parse(Intent(Intent.ACTION_VIEW)) is ApiRequest.Invalid)
        assertTrue(parse(Intent()) is ApiRequest.Invalid)
    }

    @Test
    fun snooze_takesItsMinutes() {
        assertEquals(ApiRequest.Snooze(null), parse(Intent(AlarmClock.ACTION_SNOOZE_ALARM)))
        assertEquals(
            ApiRequest.Snooze(15),
            parse(Intent(AlarmClock.ACTION_SNOOZE_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, 15)),
        )
        assertTrue(parse(Intent(AlarmClock.ACTION_SNOOZE_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, 0)) is ApiRequest.Invalid)
    }

    private fun dismiss(mode: String? = null) = Intent(AlarmClock.ACTION_DISMISS_ALARM).apply {
        mode?.let { putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, it) }
    }

    @Test
    fun dismiss_readsItsSearch() {
        assertEquals(ApiRequest.Dismiss(Search.Unspecified), parse(dismiss()))
        assertEquals(ApiRequest.Dismiss(Search.Next), parse(dismiss(AlarmClock.ALARM_SEARCH_MODE_NEXT)))
        assertEquals(ApiRequest.Dismiss(Search.All), parse(dismiss(AlarmClock.ALARM_SEARCH_MODE_ALL)))
        assertEquals(
            ApiRequest.Dismiss(Search.Label("Gym")),
            parse(dismiss(AlarmClock.ALARM_SEARCH_MODE_LABEL).putExtra(AlarmClock.EXTRA_MESSAGE, " Gym ")),
        )
        assertEquals(
            ApiRequest.Dismiss(Search.Time(LocalTime.of(7, 30))),
            parse(dismiss(AlarmClock.ALARM_SEARCH_MODE_TIME).putExtra(AlarmClock.EXTRA_HOUR, 7).putExtra(AlarmClock.EXTRA_MINUTES, 30)),
        )
        assertEquals(
            ApiRequest.Dismiss(Search.Time(LocalTime.of(19, 0))),
            parse(dismiss(AlarmClock.ALARM_SEARCH_MODE_TIME).putExtra(AlarmClock.EXTRA_HOUR, 7).putExtra(AlarmClock.EXTRA_IS_PM, true)),
        )
    }

    @Test
    fun dismiss_withABadSearch_isInvalid() {
        assertTrue(parse(dismiss(AlarmClock.ALARM_SEARCH_MODE_TIME)) is ApiRequest.Invalid)
        assertTrue(parse(dismiss(AlarmClock.ALARM_SEARCH_MODE_TIME).putExtra(AlarmClock.EXTRA_HOUR, 25)) is ApiRequest.Invalid)
        assertTrue(parse(dismiss(AlarmClock.ALARM_SEARCH_MODE_LABEL)) is ApiRequest.Invalid)
        assertTrue(parse(dismiss("android.something")) is ApiRequest.Invalid)
    }
}
