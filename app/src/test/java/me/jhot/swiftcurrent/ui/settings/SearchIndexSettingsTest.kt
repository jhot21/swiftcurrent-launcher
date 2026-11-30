package me.jhot.swiftcurrent.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.search.IndexStatus
import me.jhot.swiftcurrent.search.SearchIndex
import me.jhot.swiftcurrent.search.SearchIndexStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h2000dp", sdk = [34])
class SearchIndexSettingsTest {
    @get:Rule
    val compose = createComposeRule()

    private var rebuilds = 0

    private fun show(vararg statuses: IndexStatus, nowMs: Long = 0) = compose.setContent {
        SearchSettings(
            shortcutsWork = true, onShortcuts = {}, onOpenHomeSettings = {},
            appsFirst = true, contactsFirst = false, learnFromPicks = true,
            onAppsFirst = {}, onContactsFirst = {}, onLearnFromPicks = {}, onClearHistory = {},
            indexes = statuses.mapIndexed { i, s -> SearchIndexStatus(SearchIndex.entries[i], s) },
            nowMs = nowMs, onRebuild = { rebuilds++ },
        )
    }

    private fun shown(text: String) = compose.onNodeWithText(text).assertIsDisplayed()

    @Test
    fun each_index_says_how_many_it_holds_and_how_current_it_is() {
        val hour = 60 * 60_000L
        show(
            IndexStatus.Ready(1, null, stale = false),
            IndexStatus.Ready(64, 3 * hour - 3 * 60_000L, stale = false),
            IndexStatus.Ready(1204, 0, stale = true),
            IndexStatus.Ready(310, hour, stale = false),
            nowMs = 3 * hour,
        )
        shown("1 app · Up to date")
        shown("64 shortcuts · Updated 3 min ago")
        shown("1,204 contacts · Out of date")
        shown("310 events · Updated 2 h ago")
    }

    @Test
    fun an_index_without_a_count_says_why_and_a_fresh_one_just_now() {
        show(IndexStatus.Ready(2, 0, stale = false), IndexStatus.Loading, IndexStatus.Failed(hasPrevious = false), IndexStatus.NoAccess, nowMs = 1000)
        shown("2 apps · Updated just now")
        shown("Loading…")
        shown("Couldn’t load")
        shown("No permission")
    }

    @Test
    fun rebuild_asks_for_the_indexes_again() {
        show(IndexStatus.Loading)
        compose.onNodeWithText("Rebuild search index").performClick()
        assertEquals(1, rebuilds)
    }
}
