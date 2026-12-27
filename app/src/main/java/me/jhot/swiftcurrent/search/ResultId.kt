package me.jhot.swiftcurrent.search

/** What a search result stands for, as far as its id says. */
sealed interface ResultPayload {
    data class App(val component: String) : ResultPayload
    data class Shortcut(val key: String) : ResultPayload
    data class Contact(val contactId: Long) : ResultPayload
}

/**
 * The ids of app, shortcut and contact results, and the only place that knows their form. Usage and recents are
 * stored under these ids, so the prefixes must never change.
 */
object ResultId {
    private const val APP = "app:"
    private const val SHORTCUT = "shortcut:"
    private const val CONTACT = "contact:"

    fun app(component: String): String = APP + component

    fun shortcut(key: String): String = SHORTCUT + key

    fun contact(contactId: Long): String = CONTACT + contactId

    /** Null for any other id, one of the ways to reach a contact included (see `ContactActionKey`). */
    fun parse(id: String): ResultPayload? = when {
        id.startsWith(APP) -> ResultPayload.App(id.removePrefix(APP))
        id.startsWith(SHORTCUT) -> ResultPayload.Shortcut(id.removePrefix(SHORTCUT))
        id.startsWith(CONTACT) -> id.removePrefix(CONTACT).toLongOrNull()?.let(ResultPayload::Contact)
        else -> null
    }
}
