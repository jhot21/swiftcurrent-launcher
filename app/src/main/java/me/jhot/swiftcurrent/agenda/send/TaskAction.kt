package me.jhot.swiftcurrent.agenda.send

import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A task in Tasks, due on the event's first day. */
object TaskAction : EventSendAction {
    override val id = "task"
    override val packageName: String? = "org.tasks"
    override val label = R.string.event_menu_create_task
    override val icon = EventMenuIcon.TASK

    // Tasks' own date format, not the owner's locale's.
    private val dueFormat = DateTimeFormatter.ofPattern("M/d/yyyy", Locale.US)

    // Tasks takes the date from the front of the title, sets the due date from it and removes it.
    override fun content(details: EventDetails): SendContent {
        val due = dueFormat.format(details.event.start.atZone(details.zone).toLocalDate())
        return SendContent("($due) ${details.title}", details.plainText())
    }
}
