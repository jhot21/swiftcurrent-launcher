package me.jhot.swiftcurrent.agenda

/** One thing an event's menu can open, kept as plain specs so the shell can turn it into an Intent. */
data class EventLink(val kind: Kind, val specs: List<LocationIntentSpec>) {
    enum class Kind { LINK, MAPS }
}

/** What an event offers to open: its location, or a meeting link in its description. */
object EventMenuActions {
    private const val VIEW = "android.intent.action.VIEW"

    // What invites put in the location when the meeting is online. Whole names only, so a real place is never hidden.
    private val serviceName = Regex(
        """(microsoft teams|teams|zoom|google meet|webex|skype)( meeting| call)?""",
        RegexOption.IGNORE_CASE,
    )

    internal fun namesService(location: String) = serviceName.matches(location.trim())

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
}
