package me.jhot.swiftcurrent.clock.api

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.MediaStore
import android.util.Log
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.SILENT
import me.jhot.swiftcurrent.clock.Schedule
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

private const val TAG = "AlarmIntents"

/** What another app asked for through one of Android's AlarmClock intents. */
sealed interface ApiRequest {
    /**
     * [alarm] is new (id 0). Without [skipUi] the caller expects the owner to confirm it. [setsVibrate] and
     * [setsRingtone] say whether the caller gave that setting (and it was usable), rather than [alarm] holding the
     * default for an extra left out.
     */
    data class Create(
        val alarm: Alarm,
        val skipUi: Boolean,
        val setsVibrate: Boolean = false,
        val setsRingtone: Boolean = false,
    ) : ApiRequest

    data object Show : ApiRequest

    data class Dismiss(val search: Search) : ApiRequest

    /** [minutes] null is the owner's snooze length. */
    data class Snooze(val minutes: Int?) : ApiRequest

    data class Invalid(val reason: String) : ApiRequest
}

/** Which alarms a dismiss is about, as `EXTRA_ALARM_SEARCH_MODE` puts it. */
sealed interface Search {
    /** No mode given: the ringing alarm, else whichever alarm is set. */
    data object Unspecified : Search
    data class Time(val time: LocalTime) : Search
    data class Label(val label: String) : Search
    data object Next : Search
    data object All : Search
}

/**
 * Reads the AlarmClock intents. Every extra comes from another app, so nothing about it is trusted: a wrong type,
 * a value out of range or an extra that cannot be unparcelled makes the request [ApiRequest.Invalid], or, for an
 * extra that only refines the alarm, falls back to its default. Never throws.
 */
object AlarmIntents {
    const val LABEL_MAX = 100

    private val HIDDEN = setOf(
        Character.CONTROL,
        Character.FORMAT,
        Character.LINE_SEPARATOR,
        Character.PARAGRAPH_SEPARATOR,
    )

    /** Longer than a snooze is ever useful; the cap only keeps a caller's number sane. */
    const val SNOOZE_MAX_MINUTES = 24 * 60

    fun parse(intent: Intent, now: Instant, zone: ZoneId): ApiRequest = try {
        val extras = intent.extras ?: Bundle.EMPTY
        when (intent.action) {
            AlarmClock.ACTION_SET_ALARM -> create(extras, now, zone)
            AlarmClock.ACTION_SHOW_ALARMS -> ApiRequest.Show
            AlarmClock.ACTION_DISMISS_ALARM -> dismiss(extras)
            AlarmClock.ACTION_SNOOZE_ALARM -> snooze(extras)
            else -> ApiRequest.Invalid("unknown action ${intent.action}")
        }
    } catch (e: Invalid) {
        ApiRequest.Invalid(e.message.orEmpty())
    } catch (e: RuntimeException) {
        // A caller's Parcelable this process cannot unparcel, or anything else odd about the bundle.
        Log.w(TAG, "unreadable alarm intent", e)
        ApiRequest.Invalid("unreadable extras")
    }

    private class Invalid(reason: String) : Exception(reason)

    private fun create(extras: Bundle, now: Instant, zone: ZoneId): ApiRequest {
        // The documented meaning of a SET_ALARM with no hour: open the alarm list.
        if (!extras.containsKey(AlarmClock.EXTRA_HOUR)) return ApiRequest.Show
        val time = time(extras)
        val days = days(extras.raw(AlarmClock.EXTRA_DAYS))
        val vibrate = extras.raw(AlarmClock.EXTRA_VIBRATE) as? Boolean
        val ringtone = ringtone(extras.raw(AlarmClock.EXTRA_RINGTONE))
        val alarm = Alarm(
            id = 0,
            rule = Schedule.weeklyOrOnce(time, days, now, zone),
            label = label(extras.raw(AlarmClock.EXTRA_MESSAGE)).orEmpty(),
            enabled = true,
            vibrate = vibrate ?: true,
            ringtone = ringtone,
        )
        return ApiRequest.Create(
            alarm,
            skipUi = extras.raw(AlarmClock.EXTRA_SKIP_UI) as? Boolean ?: false,
            setsVibrate = vibrate != null,
            setsRingtone = ringtone != null,
        )
    }

    private fun dismiss(extras: Bundle): ApiRequest {
        val mode = extras.raw(AlarmClock.EXTRA_ALARM_SEARCH_MODE) ?: return ApiRequest.Dismiss(Search.Unspecified)
        val search = when (mode) {
            AlarmClock.ALARM_SEARCH_MODE_TIME -> {
                if (!extras.containsKey(AlarmClock.EXTRA_HOUR)) throw Invalid("time search without an hour")
                val time = time(extras)
                // A 12-hour reading: 7 with PM is 19:00. An hour already past noon stands as it is.
                val pm = extras.raw(AlarmClock.EXTRA_IS_PM) as? Boolean ?: false
                Search.Time(if (pm && time.hour < 12) time.plusHours(12) else time)
            }
            AlarmClock.ALARM_SEARCH_MODE_LABEL ->
                Search.Label(label(extras.raw(AlarmClock.EXTRA_MESSAGE)) ?: throw Invalid("label search without a label"))
            AlarmClock.ALARM_SEARCH_MODE_NEXT -> Search.Next
            AlarmClock.ALARM_SEARCH_MODE_ALL -> Search.All
            else -> throw Invalid("unknown search mode")
        }
        return ApiRequest.Dismiss(search)
    }

    private fun snooze(extras: Bundle): ApiRequest {
        val minutes = when (val raw = extras.raw(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION)) {
            null -> null
            is Int -> raw.takeIf { it in 1..SNOOZE_MAX_MINUTES } ?: throw Invalid("snooze minutes out of range")
            else -> throw Invalid("snooze minutes not a number")
        }
        return ApiRequest.Snooze(minutes)
    }

    private fun time(extras: Bundle): LocalTime {
        val hour = int(extras, AlarmClock.EXTRA_HOUR) ?: throw Invalid("no hour")
        val minutes = int(extras, AlarmClock.EXTRA_MINUTES) ?: 0
        if (hour !in 0..23 || minutes !in 0..59) throw Invalid("time out of range")
        return LocalTime.of(hour, minutes)
    }

    private fun int(extras: Bundle, key: String): Int? = when (val raw = extras.raw(key)) {
        null -> null
        is Int -> raw
        else -> throw Invalid("$key is not a whole number")
    }

    /** `Calendar.SUNDAY` (1) to `Calendar.SATURDAY` (7), as a list or an int array. */
    private fun days(raw: Any?): Set<DayOfWeek> {
        val values: List<Any?> = when (raw) {
            null -> emptyList()
            is IntArray -> raw.toList()
            is List<*> -> raw
            else -> throw Invalid("days are not a list")
        }
        return values.map { day ->
            if (day !is Int || day !in 1..7) throw Invalid("not a day: $day")
            // Calendar counts from Sunday, DayOfWeek from Monday.
            DayOfWeek.of((day + 5) % 7 + 1)
        }.toSet()
    }

    /**
     * Control, format (bidi controls, zero-width characters) and line or paragraph separator characters replaced by a
     * space, trimmed, at most [LABEL_MAX] characters; null if nothing is left.
     */
    private fun label(raw: Any?): String? {
        val text = (raw as? CharSequence) ?: return null
        // Bounded before any work on it: a caller may send megabytes.
        var bound = minOf(text.length, LABEL_MAX * 4)
        if (bound > 0 && Character.isHighSurrogate(text[bound - 1])) bound--
        val clean = buildString {
            text.subSequence(0, bound).codePoints().forEach { cp ->
                if (Character.getType(cp).toByte() in HIDDEN) append(' ') else appendCodePoint(cp)
            }
        }.trim()
        if (clean.isEmpty()) return null
        if (clean.length <= LABEL_MAX) return clean
        // Never split a surrogate pair at the cut.
        val end = if (Character.isHighSurrogate(clean[LABEL_MAX - 1])) LABEL_MAX - 1 else LABEL_MAX
        return clean.substring(0, end).trim()
    }

    /**
     * Only sounds that can still be read when the alarm rings: the media store's and app resources. A file, or a
     * provider the caller runs, may be gone or unreadable by then, so it becomes the default (null), as does the
     * default itself.
     */
    private fun ringtone(raw: Any?): String? {
        val text = raw as? String ?: return null
        if (text == AlarmClock.VALUE_RINGTONE_SILENT) return SILENT
        val uri = Uri.parse(text)
        val usable = when (uri.scheme) {
            ContentResolver.SCHEME_CONTENT -> uri.authority == MediaStore.AUTHORITY
            ContentResolver.SCHEME_ANDROID_RESOURCE -> !uri.authority.isNullOrEmpty()
            else -> false
        }
        return text.takeIf { usable }
    }

    // Bundle's typed getters log and fall back on a wrong type; an untyped read lets each caller decide.
    @Suppress("DEPRECATION")
    private fun Bundle.raw(key: String): Any? = get(key)
}
