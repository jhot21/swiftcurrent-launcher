package me.jhot.swiftcurrent.shell

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.core.Condition
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Popup
import me.jhot.swiftcurrent.core.PopupRow
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.shortcuts.LaunchMessages
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import me.jhot.swiftcurrent.shortcuts.ShortcutProvider
import me.jhot.swiftcurrent.shortcuts.UserShortcuts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ItemActionsTest {
    private var data = LauncherData()
    private val fakes = FakeShortcuts()
    private val userShortcuts = UserShortcuts({ _ -> }, LaunchMessages("gone", "not allowed", "unusable"))
    private val notices = mutableListOf<String>()
    private var invalidations = 0

    private fun TestScope.actions(
        scope: CoroutineScope = this,
        readShortcuts: suspend () -> List<ShortcutEntry> = { fakes.entries() },
        invalidateShortcuts: () -> Unit = { invalidations++ },
        shortcuts: ShortcutProvider = fakes,
    ): ItemActions {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return ItemActions(
            scope = scope,
            io = { dispatcher },
            update = { transform -> transform(data).also { data = it } },
            userShortcuts = userShortcuts,
            shortcuts = shortcuts,
            readShortcuts = readShortcuts,
            invalidateShortcuts = invalidateShortcuts,
            onNotice = { notices += it },
        )
    }

    @Test
    fun renaming_an_app_sets_its_one_name() = runTest {
        val stale = Entry("nested", Target.App(ALPHA), customLabel = "Old")
        val folder = Entry("folder", Target.Folder, popup = Popup(listOf(PopupRow.Item(stale))))
        val entry = Entry("fav", Target.App(ALPHA))
        data = LauncherData(favorites = listOf(entry), folders = listOf(folder))

        actions().rename(entry, "Renamed")
        advanceUntilIdle()

        assertEquals("Renamed", data.appNames[ALPHA])
        assertNull(data.favorites.single().customLabel)
        assertNull(data.folders.single().popup!!.rows.filterIsInstance<PopupRow.Item>().single().entry.customLabel)
    }

    @Test
    fun renaming_a_folder_renames_the_folder_not_an_app_with_its_id() = runTest {
        val app = Entry("same", Target.App(ALPHA))
        val folder = Entry("same", Target.Folder)
        data = LauncherData(favorites = listOf(app), folders = listOf(folder))

        actions().rename(folder, "Box")
        advanceUntilIdle()

        assertEquals("Box", data.folders.single().customLabel)
        assertNull(data.favorites.single().customLabel)
        assertTrue(data.appNames.isEmpty())
    }

    @Test
    fun a_name_equal_to_the_default_is_saved_as_a_reset() {
        assertEquals("", ItemActions.savedText("Alpha", "Alpha"))
        assertEquals("", ItemActions.savedText("  Alpha  ", "Alpha"))
        assertEquals(" Beta ", ItemActions.savedText(" Beta ", "Alpha"))
    }

    @Test
    fun conditions_go_to_the_favorite_only_not_the_folder_library() = runTest {
        val condition = Condition.MeldMode("Home")
        data = LauncherData(
            favorites = listOf(Entry("folder", Target.Folder)),
            folders = listOf(Entry("folder", Target.Folder)),
        )

        actions().setConditions("folder", listOf(condition))
        advanceUntilIdle()

        assertEquals(listOf(condition), data.favorites.single().conditions)
        assertEquals(emptyList<Condition>(), data.folders.single().conditions)
    }

    @Test
    fun the_toggle_follows_what_the_sheet_showed() = runTest {
        data = LauncherData(favorites = listOf(Entry(ALPHA, Target.App(ALPHA))))
        val itemActions = actions()

        itemActions.setFavorite(ALPHA, wasFavorite = false)
        advanceUntilIdle()
        assertEquals(1, data.favorites.count { (it.target as? Target.App)?.component == ALPHA })

        itemActions.setFavorite(ALPHA, wasFavorite = true)
        advanceUntilIdle()
        assertEquals(0, data.favorites.count { (it.target as? Target.App)?.component == ALPHA })
    }

    @Test
    fun hiding_adds_the_component() = runTest {
        actions().hide(ALPHA)
        advanceUntilIdle()

        assertEquals(setOf(ALPHA), data.hiddenApps)
    }

    @Test
    fun only_a_users_or_pinned_shortcut_can_be_deleted() {
        assertEquals(Deletion.NONE, ItemActions.deletion(Entry("a", Target.App(ALPHA)), pinned = false))
        assertEquals(Deletion.OWN, ItemActions.deletion(Entry("s", Target.Shortcut("user/abc")), pinned = false))
        assertEquals(Deletion.PINNED, ItemActions.deletion(Entry("s", Target.Shortcut("$TASKER/work")), pinned = true))
        assertEquals(Deletion.NONE, ItemActions.deletion(Entry("s", Target.Shortcut("$TASKER/work")), pinned = false))
    }

    @Test
    fun a_pinned_delete_unpins_invalidates_then_removes() = runTest {
        val key = "$TASKER/work"
        val entry = Entry("fav-work", Target.Shortcut(key))
        data = LauncherData(favorites = listOf(entry))
        var unpinnedAtInvalidate = false
        var stillThereAtInvalidate = false
        val itemActions = actions(
            invalidateShortcuts = {
                invalidations++
                unpinnedAtInvalidate = fakes.unpinned == listOf(key)
                stillThereAtInvalidate = data.favorites.any { it.id == entry.id }
            },
        )

        itemActions.delete(entry, Deletion.PINNED)
        advanceUntilIdle()

        assertTrue(unpinnedAtInvalidate)
        assertTrue(stillThereAtInvalidate)
        assertEquals(1, invalidations)
        assertEquals(listOf(key), fakes.unpinned)
        assertTrue(data.favorites.isEmpty())
    }

    @Test
    fun a_failed_unpin_writes_nothing_still_invalidates_and_gives_notice() = runTest {
        val key = "$TASKER/work"
        val entry = Entry("fav-work", Target.Shortcut(key))
        data = LauncherData(favorites = listOf(entry))
        fakes.unpinOutcome = LaunchOutcome.Failed("gone")

        actions().delete(entry, Deletion.PINNED)
        advanceUntilIdle()

        assertEquals(1, invalidations)
        assertEquals(listOf("gone"), notices)
        assertEquals(listOf(entry), data.favorites)
    }

    @Test
    fun pinned_is_read_afresh() = runTest {
        val key = "$TASKER/work"
        fakes.pinnedKeys = setOf(key)
        val order = mutableListOf<String>()
        val itemActions = actions(
            readShortcuts = {
                order += "read"
                fakes.entries()
            },
            invalidateShortcuts = { order += "invalidate" },
        )

        assertTrue(itemActions.isPinned(Entry("s", Target.Shortcut(key))))
        assertEquals(listOf("invalidate", "read"), order)
    }

    @Test
    fun a_non_shortcut_or_users_own_shortcut_is_never_pinned_and_never_read() = runTest {
        var reads = 0
        val itemActions = actions(readShortcuts = { reads++; fakes.entries() })

        assertFalse(itemActions.isPinned(Entry("a", Target.App(ALPHA))))
        assertFalse(itemActions.isPinned(Entry("u", Target.Shortcut("user/abc"))))

        assertEquals(0, reads)
        assertEquals(0, invalidations)
    }

    @Test
    fun nothing_is_written_until_dispatched_and_a_cancelled_scope_drops_the_write() = runTest {
        val child = CoroutineScope(coroutineContext + Job())
        val itemActions = actions(scope = child)

        itemActions.hide(ALPHA)
        assertEquals(emptySet<String>(), data.hiddenApps)

        child.cancel()
        advanceUntilIdle()
        assertEquals(emptySet<String>(), data.hiddenApps)
    }

    /** Locks (cancels [scope]) while the system is unpinning. */
    private fun lockingDuringUnpin(scope: CoroutineScope) = object : ShortcutProvider by fakes {
        override fun unpin(key: String): LaunchOutcome = fakes.unpin(key).also { scope.cancel() }
    }

    @Test
    fun a_lock_during_a_pinned_delete_still_removes_the_entry() = runTest {
        val key = "$TASKER/work"
        data = LauncherData(favorites = listOf(Entry("fav-work", Target.Shortcut(key))))
        val child = CoroutineScope(coroutineContext + Job())

        actions(scope = child, shortcuts = lockingDuringUnpin(child)).delete(data.favorites.single(), Deletion.PINNED)
        advanceUntilIdle()

        assertEquals(listOf(key), fakes.unpinned)
        assertEquals(1, invalidations)
        assertTrue(data.favorites.isEmpty())
    }

    @Test
    fun a_lock_during_a_failed_unpin_writes_nothing_and_gives_no_notice() = runTest {
        val entry = Entry("fav-work", Target.Shortcut("$TASKER/work"))
        data = LauncherData(favorites = listOf(entry))
        fakes.unpinOutcome = LaunchOutcome.Failed("gone")
        val child = CoroutineScope(coroutineContext + Job())

        actions(scope = child, shortcuts = lockingDuringUnpin(child)).delete(entry, Deletion.PINNED)
        advanceUntilIdle()

        assertEquals(listOf(entry), data.favorites)
        assertEquals(emptyList<String>(), notices)
    }
}
