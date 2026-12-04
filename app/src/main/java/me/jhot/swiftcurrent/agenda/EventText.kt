package me.jhot.swiftcurrent.agenda

import android.text.Html

/** An event's description as text to send elsewhere: providers store plain text, HTML, or a mix. */
object EventText {
    // A description may contain angle brackets without being HTML ("see <https://x.example>").
    private val knownTag = Regex("""<\s*(br|p|div|a|b|i|u|ul|ol|li|span|html|body|h[1-6])\b""", RegexOption.IGNORE_CASE)
    private val anchor = Regex(
        """<a\b[^>]*\bhref\s*=\s*("([^"]*)"|'([^']*)'|([^\s>]+))[^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val lineTag = Regex("""<\s*/?\s*(br|p|div|ul|ol|li|h[1-6])\b""", RegexOption.IGNORE_CASE)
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
}
