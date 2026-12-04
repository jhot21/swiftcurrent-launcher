package me.jhot.swiftcurrent.agenda.send

import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.agenda.EventMenuIcon

/** The event's details for whoever the owner picks on the share sheet. */
object ShareAction : EventSendAction {
    override val id = "share"
    override val packageName: String? = null
    override val label = R.string.event_menu_share
    override val icon = EventMenuIcon.SHARE

    override fun content(details: EventDetails) = SendContent(details.title, details.plainText())
}
