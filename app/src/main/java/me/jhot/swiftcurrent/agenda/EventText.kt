package me.jhot.swiftcurrent.agenda

import android.text.Html
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** An event's description as text to send elsewhere: providers store plain text, HTML, or a mix. */
object EventText {
    // A description may contain angle brackets without being HTML ("see <https://x.example>").
    private val knownTag = Regex("""<\s*(br|p|div|a|b|i|u|ul|ol|li|span|html|body|h[1-6]|strong|em|font|table|tbody|tr|td|img)(?=[\s/>])""", RegexOption.IGNORE_CASE)
    private val anchor = Regex(
        """<a\b[^>]*\bhref\s*=\s*("([^"]*)"|'([^']*)'|([^\s>]+))[^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val lineTag = Regex("""<\s*/?\s*(br|p|div|ul|ol|li|table|tr|h[1-6])\b""", RegexOption.IGNORE_CASE)
    private val extraNewlines = Regex("""\n{3,}""")

    /** The description with its HTML rendered and each link's target kept, since the link text is often "Join". */
    fun plain(description: String?): String {
        val text = description?.trim().orEmpty()
        if (text.isEmpty() || !knownTag.containsMatchIn(text)) return text
        val withTargets = anchor.replace(text) { match ->
            val url = match.groupValues[2].ifEmpty { match.groupValues[3].ifEmpty { match.groupValues[4] } }
            val label = match.groupValues[5].trim()
            if (label == url) url else "$label ($url)"
        }
        // Without markup for its lines, the text's own newlines are the layout, and HTML would fold them into spaces.
        val laidOut = if (lineTag.containsMatchIn(text)) withTargets else withTargets.replace("\n", "<br>")
        return Html.fromHtml(laidOut, Html.FROM_HTML_MODE_COMPACT).toString()
            // Html stands an object character in for each image.
            .replace("\uFFFC", "")
            .replace(extraNewlines, "\n\n")
            .trim()
    }

    /**
     * When an event happens, on one line: "Sat, Dec 12, 2026 · 6:00 PM–9:00 PM". An event that crosses
     * dates names both, so the second time is not mistaken for the same day; one ending at midnight is
     * not crossing, since [AgendaEvent.end] is exclusive.
     */
    fun whenLine(event: AgendaEvent, zone: ZoneId, locale: Locale): String {
        val start = event.start.atZone(zone)
        val lastDate = lastDate(event, zone)
        val day = dayFormat(locale)
        if (event.allDay) {
            val first = day.format(start.toLocalDate())
            return if (lastDate == start.toLocalDate()) first else "$first \u2013 ${day.format(lastDate)}"
        }
        return if (lastDate == start.toLocalDate()) {
            val first = day.format(start.toLocalDate())
            "$first \u00b7 ${time(event.start, zone, locale)}\u2013${time(event.end, zone, locale)}"
        } else {
            "${day.format(start.toLocalDate())} ${time(event.start, zone, locale)} \u2013 " +
                "${day.format(lastDate)} ${time(event.end, zone, locale)}"
        }
    }

    /** The event's title and when line, then its location, then a blank line and its description. */
    fun details(event: AgendaEvent, title: String, description: String?, zone: ZoneId, locale: Locale): String {
        val head = buildList {
            add(title)
            add(whenLine(event, zone, locale))
            event.location?.takeIf { it.isNotBlank() }?.let(::add)
        }.joinToString("\n")
        val body = plain(description)
        return if (body.isEmpty()) head else "$head\n\n$body"
    }

    // END is exclusive: an event ending at local midnight does not reach the next date.
    private fun lastDate(event: AgendaEvent, zone: ZoneId): LocalDate {
        val end = event.end.atZone(zone)
        return if (end.toLocalTime() == LocalTime.MIDNIGHT && event.end.isAfter(event.start)) {
            end.toLocalDate().minusDays(1)
        } else {
            end.toLocalDate()
        }
    }

    // Newer ICU puts a narrow no-break space before AM/PM; a plain space reads the same and compares.
    private fun time(at: Instant, zone: ZoneId, locale: Locale): String =
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
            .format(at.atZone(zone)).replace('\u202f', ' ').replace('\u00a0', ' ')

    private fun dayFormat(locale: Locale): DateTimeFormatter =
        DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", locale)
}
