package me.jhot.swiftcurrent.agenda

import me.jhot.swiftcurrent.search.LaunchOutcome
import java.net.URLEncoder

/** Plain description of an intent, so callers are testable without Android; the shell turns it into an Intent. */
data class LocationIntentSpec(val action: String, val uri: String)

/** What tapping an event's location does: a link opens as one, anything else is searched for in a maps app. */
object LocationIntents {
    private const val VIEW = "android.intent.action.VIEW"

    // Brackets and quotes around a link ("Zoom <https://...>") are not part of it.
    private val url = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    // A link written without its scheme is taken only for hosts that are known to be meeting links: a generic
    // domain pattern would turn "Suite 4.5/Bldg 2" or a site's name into a link. The host must stand alone (not
    // "bob@zoom.us", "myzoom.us" or "zoom.us.example.com"); a subdomain ("us06web.zoom.us") is fine.
    private val meetingHosts = listOf(
        "zoom.us", "meet.google.com", "join.me", "teams.microsoft.com", "webex.com", "whereby.com", "bluejeans.com",
    ).joinToString("|") { Regex.escape(it) }
    private val bareMeetingLink = Regex(
        """(?<![\w@.-])(?:[a-z0-9-]+\.)*(?:$meetingHosts)(?![\w-]|\.\w)(?:/[^\s<>"']*)?""",
        RegexOption.IGNORE_CASE,
    )
    private val scheme = Regex("""^https?""", RegexOption.IGNORE_CASE)
    private val trailing = charArrayOf('.', ',', ';', ')', ']', '!', '?', ':')
    private val whitespace = Regex("""\s+""")

    /** In the order to try them: the first that a phone can open wins. Empty for a blank location. */
    fun specs(location: String): List<LocationIntentSpec> {
        val text = location.trim().replace(whitespace, " ")
        if (text.isEmpty()) return emptyList()
        url.find(text)?.let { return listOf(LocationIntentSpec(VIEW, it.value.trimEnd(*trailing).replace(scheme) { m -> m.value.lowercase() })) }
        bareMeetingLink.find(text)?.let {
            val link = it.value.trimEnd(*trailing)
            // The host is case-insensitive, the path is not.
            val slash = link.indexOf('/').takeIf { i -> i >= 0 } ?: link.length
            return listOf(LocationIntentSpec(VIEW, "https://" + link.take(slash).lowercase() + link.drop(slash)))
        }
        // URLEncoder writes a space as "+", which a geo: query would show literally.
        val query = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        // A geo: query opens whichever maps app the phone has (Waze among them); the web page is for a phone with none.
        return listOf(
            LocationIntentSpec(VIEW, "geo:0,0?q=$query"),
            LocationIntentSpec(VIEW, "https://www.google.com/maps/search/?api=1&query=$query"),
        )
    }

    /** Tries each spec until one launches; when none does, the last failure; nothing to try counts as launched. */
    fun perform(specs: List<LocationIntentSpec>, launch: (LocationIntentSpec) -> LaunchOutcome): LaunchOutcome {
        // No specs means nothing to open, and nothing that failed.
        var last: LaunchOutcome = LaunchOutcome.Launched
        for (spec in specs) {
            last = launch(spec)
            if (last is LaunchOutcome.Launched) return last
        }
        return last
    }
}
