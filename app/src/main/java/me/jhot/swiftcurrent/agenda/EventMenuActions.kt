package me.jhot.swiftcurrent.agenda

import android.content.Intent
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One thing an event's menu can open, kept as plain specs so the shell can turn it into an Intent. */
data class EventLink(val kind: Kind, val specs: List<LocationIntentSpec>) {
    enum class Kind { LINK, MAPS }
}

/** A send Intent's contents, kept free of Android so the menu's decisions can be tested on the JVM. */
data class ShareSpec(val subject: String, val text: String, val targetPackage: String?)

/** What an event offers to open: its location, or a meeting link in its description. */
object EventMenuActions {
    const val TASKS = "org.tasks"
    const val MEMOS = "me.mudkip.moememos"

    private const val VIEW = "android.intent.action.VIEW"

    // Tasks' due dates read as M/d/yyyy, which is its own format, not the owner's locale's.
    private val dueFormat = DateTimeFormatter.ofPattern("M/d/yyyy", Locale.US)

    // What invites put in the location when the meeting is online. Whole names only, so a real place is never hidden.
    private val serviceName = Regex(
        """(microsoft teams|teams|zoom|google meet|webex|skype)( meeting| call)?""",
        RegexOption.IGNORE_CASE,
    )

    private fun namesService(location: String) = serviceName.matches(location.trim())

    fun links(location: String?, description: String?): List<EventLink> {
        val locationSpecs = LocationIntents.specs(location.orEmpty())
        val geo = locationSpecs.firstOrNull()?.uri?.startsWith("geo:") == true
        val maps = geo && !namesService(location.orEmpty())
        // A location that is itself a link is what the event points at; its description is only a fallback.
        if (locationSpecs.isNotEmpty() && !geo) return listOf(EventLink(EventLink.Kind.LINK, locationSpecs))
        val links = mutableListOf<EventLink>()
        LocationIntents.meetingLink(description.orEmpty())?.let {
            links += EventLink(EventLink.Kind.LINK, listOf(LocationIntentSpec(VIEW, it)))
        }
        if (maps) links += EventLink(EventLink.Kind.MAPS, locationSpecs)
        return links
    }

    /** A task due on the event's first day: Tasks takes the date from the front of the title and removes it. */
    fun task(event: AgendaEvent, title: String, description: String?, zone: ZoneId, locale: Locale): ShareSpec {
        val due = dueFormat.format(event.start.atZone(zone).toLocalDate())
        return ShareSpec("($due) $title", EventText.details(event, title, description, zone, locale), TASKS)
    }

    /**
     * A markdown memo that ends in an empty checklist item, last so the cursor can start there. An address links to
     * the web maps search, which a markdown viewer can open; its geo: form it could not.
     */
    fun memo(event: AgendaEvent, title: String, description: String?, zone: ZoneId, locale: Locale): ShareSpec {
        val place = event.location?.let { location ->
            if (namesService(location)) {
                "\uD83D\uDCCD ${oneLine(location)}"
            } else {
                LocationIntents.specs(location).lastOrNull()?.let { "\uD83D\uDCCD [${label(oneLine(location))}](<${it.uri}>)" }
            }
        }
        val head = listOfNotNull("### ${oneLine(title)}", EventText.whenLine(event, zone, locale), place).joinToString("\n")
        val body = EventText.plain(description).takeIf { it.isNotEmpty() }
        val text = listOfNotNull(head, body, "#event", "- [ ] ").joinToString("\n\n")
        return ShareSpec(title, text, MEMOS)
    }

    private val whitespace = Regex("""\s+""")

    private fun oneLine(text: String) = text.trim().replace(whitespace, " ")

    private fun label(text: String) = text.replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]")

    /** The event's details for whoever the owner picks on the share sheet. */
    fun share(event: AgendaEvent, title: String, description: String?, zone: ZoneId, locale: Locale) =
        ShareSpec(title, EventText.details(event, title, description, zone, locale), null)

    /** Sent straight to the target when there is one, otherwise through the system's share sheet. */
    fun intent(spec: ShareSpec): Intent {
        val send = send(spec)
        return if (spec.targetPackage == null) Intent.createChooser(send, null) else send
    }

    private fun send(spec: ShareSpec) = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, spec.subject)
        putExtra(Intent.EXTRA_TEXT, spec.text)
        spec.targetPackage?.let(::setPackage)
    }
}
