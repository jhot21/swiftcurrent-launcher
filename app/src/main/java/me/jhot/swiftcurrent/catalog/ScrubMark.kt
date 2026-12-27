package me.jhot.swiftcurrent.catalog

sealed interface ScrubMark {
    data class Letter(val char: Char) : ScrubMark // 'A'..'Z' and '#'
    data object Star : ScrubMark
    data object Cog : ScrubMark
    data object Selected : ScrubMark
    data object Suggestions : ScrubMark
    data object Shortcuts : ScrubMark
    data object Folders : ScrubMark
    data object Advanced : ScrubMark
}
