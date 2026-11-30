package me.jhot.swiftcurrent.search.sources

import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.AgendaFormatter
import me.jhot.swiftcurrent.agenda.EventOccurrence
import me.jhot.swiftcurrent.agenda.EventOccurrences
import me.jhot.swiftcurrent.agenda.EventSnapshot
import me.jhot.swiftcurrent.agenda.LocationIntentSpec
import me.jhot.swiftcurrent.agenda.LocationIntents
import me.jhot.swiftcurrent.search.Action
import me.jhot.swiftcurrent.search.Kind
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.search.Ranking
import me.jhot.swiftcurrent.search.SearchResult
import me.jhot.swiftcurrent.search.SearchSource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The two things an event result can start; the shell turns them into intents, so this source stays plain JVM. */
interface EventActions {
    /** Opens [event] (the shown occurrence) in the calendar app. */
    fun open(event: AgendaEvent): LaunchOutcome

    /** Starts one way of reaching an event's location. */
    fun launch(spec: LocationIntentSpec): LaunchOutcome
}

/**
 * Only bounds the work of a one-letter query over a full calendar. How many events are listed is decided by the
 * engine after ranking, where the owner's picks count.
 */
private const val SAFETY_CAP = 50

/**
 * Searches the ongoing and upcoming events of the calendars search covers, out of [snapshot]: the process reads a
 * year of events ahead and keeps them, since expanding repeating events is the slow part. An event matches
 * by its title or its location.
 */
class EventSource(
    private val snapshot: suspend () -> EventSnapshot,
    private val granted: () -> Boolean,
    /** The calendars to search; null means every calendar. Read per query, so a switch applies at once. */
    private val enabled: () -> Set<Long>?,
    private val now: () -> Instant,
    private val zone: () -> ZoneId,
    private val formatter: AgendaFormatter,
    private val actions: EventActions,
) : SearchSource {
    override val name = "Events"

    private class Cached(val row: SearchResult, val calendarId: Long, val start: Instant, val end: Instant)

    private class Rows(val source: EventSnapshot, val day: LocalDate, val rows: List<Cached>, val firstEnd: Instant?)

    @Volatile private var memo: Rows? = null

    override suspend fun search(query: String): List<SearchResult> {
        val q = Ranking.normalize(query).trim()
        if (q.isEmpty()) return emptyList()
        return current()
            .mapNotNull { c ->
                Ranking.eventQuality(q, Ranking.matchQualityFolded(q, c.row.foldedLabel), c.row.foldedLocation)?.let { c to it }
            }
            // Soonest first within a tier, the same order Ranking gives.
            .sortedWith(compareBy({ it.second }, { it.first.start }))
            .take(SAFETY_CAP)
            .map { it.first.row }
    }

    override suspend fun resolve(ids: Set<String>): List<SearchResult> =
        current().filter { it.row.id in ids }.map { it.row }

    private suspend fun current(): List<Cached> {
        // Asked per query: the snapshot may be older than a permission that has since been taken away.
        if (!granted()) return emptyList()
        val data = snapshot()
        val calendars = enabled()
        return rows(data).filter { calendars == null || it.calendarId in calendars }
    }

    /**
     * One row per series, kept until there is a new snapshot, the day turns over (the "when" words are relative
     * to today), or a shown occurrence ends, when its series moves on to the next one.
     */
    private fun rows(data: EventSnapshot): List<Cached> {
        val at = now()
        val day = at.atZone(zone()).toLocalDate()
        memo?.takeIf { it.source === data && it.day == day && it.firstEnd?.isAfter(at) != false }?.let { return it.rows }
        val rows = EventOccurrences.select(data.occurrences, at).mapNotNull { row(it, at) }
        memo = Rows(data, day, rows, rows.minOfOrNull { it.end })
        return rows
    }

    private fun row(o: EventOccurrence, at: Instant): Cached? {
        val title = o.event.title?.trim().orEmpty()
        if (title.isEmpty()) return null
        val z = zone()
        val whenText = formatter.eventWhen(o.event, at, z)
        val calendar = o.calendarName.takeIf { it.isNotBlank() }
        val location = o.event.location?.trim()?.replace(WHITESPACE, " ")?.takeIf { it.isNotEmpty() }
        val result = SearchResult(
            id = "event:${o.seriesId}",
            label = title,
            sourceName = name,
            kind = Kind.Event,
            icon = null,
            primary = Action(title, null) { actions.open(o.event) },
            secondary = if (location == null) emptyList() else listOf(Action(location, null) { LocationIntents.perform(LocationIntents.specs(location), actions::launch) }),
            prefix = calendar,
            location = location,
            detail = whenText,
            recurring = o.recurring,
            startMillis = o.event.start.toEpochMilli(),
        )
        return Cached(result, o.event.calendarId, o.event.start, o.event.end)
    }

    private companion object {
        val WHITESPACE = Regex("""\s+""")
    }
}
