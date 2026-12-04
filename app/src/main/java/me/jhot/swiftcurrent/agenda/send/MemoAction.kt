package me.jhot.swiftcurrent.agenda.send

import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.agenda.EventMenuActions
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import me.jhot.swiftcurrent.agenda.EventText
import me.jhot.swiftcurrent.agenda.LocationIntents

/** A markdown memo in Moe Memos. */
object MemoAction : EventSendAction {
    override val id = "memo"
    override val packageName: String? = "me.mudkip.moememos"
    override val label = R.string.event_menu_create_memo
    override val icon = EventMenuIcon.MEMO

    private val whitespace = Regex("""\s+""")

    // Tags go at the bottom, under an empty checklist item to fill in. An address links to the web maps search, which a
    // markdown viewer can open; its geo: form it could not.
    override fun content(details: EventDetails): SendContent {
        val place = details.event.location?.let { location ->
            if (EventMenuActions.namesService(location)) {
                "\uD83D\uDCCD ${oneLine(location)}"
            } else {
                LocationIntents.specs(location).lastOrNull()?.let { "\uD83D\uDCCD [${escape(oneLine(location))}](<${it.uri}>)" }
            }
        }
        val head = listOfNotNull(
            "### ${oneLine(details.title)}",
            EventText.whenLine(details.event, details.zone, details.locale),
            place,
        ).joinToString("\n")
        val body = EventText.plain(details.description).takeIf { it.isNotEmpty() }
        return SendContent(details.title, listOfNotNull(head, body, "- [ ] ", "#event").joinToString("\n\n"))
    }

    private fun oneLine(text: String) = text.trim().replace(whitespace, " ")

    private fun escape(text: String) = text.replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]")
}
