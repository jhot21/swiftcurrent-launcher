package me.jhot.swiftcurrent.agenda.send

import android.content.Intent
import androidx.annotation.StringRes
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import me.jhot.swiftcurrent.agenda.EventText
import java.time.ZoneId
import java.util.Locale

/** Everything an action may say about an event. [title] is the name as the agenda shows it. */
data class EventDetails(
    val event: AgendaEvent,
    val title: String,
    val description: String?,
    val zone: ZoneId,
    val locale: Locale,
) {
    /** The details as plain text, for apps that render no markup. */
    fun plainText() = EventText.details(event, title, description, zone, locale)
}

data class SendContent(val subject: String, val text: String)

/**
 * Something an event can be sent to from its menu.
 *
 * To add an app: write an object like [TaskAction] in its own file, add it to [EventSendActions], and declare its
 * package under <queries> in the manifest (a test fails if that is forgotten).
 */
interface EventSendAction {
    /** Names the menu item's test tag. */
    val id: String

    /** The app it goes to, offered only when installed; null lets the owner pick on the system share sheet. */
    val packageName: String?

    @get:StringRes val label: Int
    val icon: EventMenuIcon

    fun content(details: EventDetails): SendContent

    fun isAvailable(installed: Set<String>): Boolean = packageName?.let { it in installed } ?: true

    fun intent(details: EventDetails): Intent = sendIntent(content(details), packageName)
}

/** Sent straight to [packageName] when there is one, otherwise through the system's share sheet. */
fun sendIntent(content: SendContent, packageName: String?): Intent {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, content.subject)
        putExtra(Intent.EXTRA_TEXT, content.text)
        packageName?.let(::setPackage)
    }
    return if (packageName == null) Intent.createChooser(send, null) else send
}

/** The menu's send actions, in the order it shows them. */
object EventSendActions {
    /** Shown above the event's links. */
    val apps: List<EventSendAction> = listOf(TaskAction, MemoAction)

    /** Always last in the menu. */
    val share: EventSendAction = ShareAction

    val all: List<EventSendAction> = apps + share
}
