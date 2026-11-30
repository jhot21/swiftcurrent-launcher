package me.jhot.swiftcurrent.search

/** The indexes search answers from, in the order they are listed. */
enum class SearchIndex { Apps, Shortcuts, Contacts, Events }

/** What an index can say about itself to the owner. */
sealed interface IndexStatus {
    data object Loading : IndexStatus

    /** [builtAtMs] null is an index that is never out of date (the apps, loaded with the launcher). */
    data class Ready(val count: Int, val builtAtMs: Long?, val stale: Boolean) : IndexStatus

    /** [hasPrevious]: an earlier read still answers searches. */
    data class Failed(val hasPrevious: Boolean) : IndexStatus

    /** The permission is missing, which is not the same as holding nothing. */
    data object NoAccess : IndexStatus
}

data class SearchIndexStatus(val index: SearchIndex, val status: IndexStatus)

/** An index not yet asked for reads as loading: whoever shows it also asks. */
fun <T : Any> indexStatus(state: IndexState<T>, access: Boolean, count: (T) -> Int): IndexStatus = when {
    !access -> IndexStatus.NoAccess
    else -> when (state) {
        IndexState.Cold, is IndexState.Loading -> IndexStatus.Loading
        is IndexState.Ready -> IndexStatus.Ready(count(state.value), state.builtAtMs, state.stale)
        is IndexState.Failed -> IndexStatus.Failed(hasPrevious = state.previous != null)
    }
}
