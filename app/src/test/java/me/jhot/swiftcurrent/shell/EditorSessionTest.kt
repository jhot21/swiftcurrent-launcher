package me.jhot.swiftcurrent.shell

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.catalog.AppInfo
import me.jhot.swiftcurrent.core.Condition
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.LauncherUpdate
import me.jhot.swiftcurrent.core.Popup
import me.jhot.swiftcurrent.core.PopupRow
import me.jhot.swiftcurrent.core.Settings
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import me.jhot.swiftcurrent.ui.editor.EditorSections
import me.jhot.swiftcurrent.ui.editor.EnglishEditorStrings
import me.jhot.swiftcurrent.ui.editor.ShortcutCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val BETA = "pkg.beta/.Main"
private val ALPHA_APP = AppInfo(ALPHA, "Alpha", "pkg.alpha")
private val BETA_APP = AppInfo(BETA, "Beta", "pkg.beta")
private val APPS = listOf(ALPHA_APP, BETA_APP)
private val WORK = ShortcutEntry("$TASKER/work", "Tasker", TASKER, "work", "Work")

/** Applies each write to the one data instance, holding [lock] so a test can queue edits before they land. */
private class FakeEditorStore(initial: LauncherData) {
    var data = initial
    val lock = Mutex()
    val update: LauncherUpdate = { transform ->
        lock.withLock { data = transform(data) }
        data
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class EditorSessionTest {
    private fun TestScope.session(
        store: FakeEditorStore,
        apps: List<AppInfo> = APPS,
        loaded: List<ShortcutEntry> = emptyList(),
        userCandidates: List<ShortcutCandidate> = emptyList(),
        counts: Map<String, Int> = emptyMap(),
        target: EditorTarget = EditorTarget.Favorites,
        capacity: Int = 4,
        isInactive: (Entry) -> Boolean = { false },
        isBlocked: (Entry) -> Boolean = { false },
    ): EditorSession = EditorSession(
        scope = CoroutineScope(StandardTestDispatcher(testScheduler)),
        update = store.update,
        data = store.data,
        apps = apps,
        loaded = loaded,
        userCandidates = userCandidates,
        counts = counts,
        popupEntry = EditorSession.popupEntry(store.data, apps, target),
        capacity = capacity,
        strings = EnglishEditorStrings,
        isInactive = isInactive,
        isBlocked = isBlocked,
    )

    private fun EditorSession.offeredShortcut(): Entry = EditorSections.shortcutEntry(state.shortcutCandidates.first())

    @Test
    fun an_edit_is_written_before_the_dispatcher_runs() = runTest {
        val store = FakeEditorStore(LauncherData())
        val session = session(store)
        val beta = Entry(BETA, Target.App(BETA))

        session.state.toggle(beta)

        // Undispatched: the write has landed even though the test dispatcher never ran.
        assertEquals(listOf(beta), store.data.favorites)
    }

    @Test
    fun edits_reach_the_store_in_the_order_made() = runTest {
        val store = FakeEditorStore(LauncherData())
        val session = session(store)
        val alpha = Entry(ALPHA, Target.App(ALPHA))
        val beta = Entry(BETA, Target.App(BETA))

        store.lock.lock()
        session.state.toggle(alpha)
        session.state.toggle(beta)
        assertEquals(emptyList<Entry>(), store.data.favorites)
        store.lock.unlock()
        advanceUntilIdle()

        assertEquals(listOf(alpha, beta), store.data.favorites)
    }

    @Test
    fun a_favorites_edit_writes_the_selection_and_keeps_the_whole_library() = runTest {
        val folder = Entry("folder", Target.Folder, popup = Popup(listOf(PopupRow.Item(Entry("inside", Target.App(BETA))))))
        val alpha = Entry(ALPHA, Target.App(ALPHA))
        val store = FakeEditorStore(LauncherData(favorites = listOf(alpha), folders = listOf(folder)))
        val session = session(store)

        session.state.toggle(Entry(BETA, Target.App(BETA)))
        advanceUntilIdle()

        assertEquals(listOf(alpha, Entry(BETA, Target.App(BETA))), store.data.favorites)
        assertEquals(listOf(folder), store.data.folders)
    }

    @Test
    fun a_blocked_favorite_stays_dimmed_and_does_not_count_as_shown() = runTest {
        val store = FakeEditorStore(
            LauncherData(
                favorites = listOf(
                    Entry("fav-alpha", Target.App(ALPHA)),
                    Entry("fav-beta", Target.App(BETA)),
                ),
            ),
        )
        val session = session(store, isBlocked = { (it.target as? Target.App)?.component == BETA })
        val beta = session.state.entries.single { it.id == "fav-beta" }
        assertTrue(session.state.isBlocked(beta))
        assertTrue(session.state.isDimmed(beta))
        assertEquals("1 of 4", session.state.counter)
    }

    @Test
    fun a_blocked_favorite_can_still_be_removed() = runTest {
        val alpha = Entry("fav-alpha", Target.App(ALPHA))
        val beta = Entry("fav-beta", Target.App(BETA))
        val store = FakeEditorStore(LauncherData(favorites = listOf(alpha, beta)))
        val session = session(store, isBlocked = { (it.target as? Target.App)?.component == BETA })
        val blocked = session.state.entries.single { it.id == "fav-beta" }

        session.state.toggle(blocked)

        assertFalse(session.state.isSelected(blocked))
        assertEquals(listOf(alpha), store.data.favorites)
    }

    @Test
    fun a_blocked_favorite_can_still_be_reordered_and_renamed() = runTest {
        val alpha = Entry("fav-alpha", Target.App(ALPHA))
        val beta = Entry("fav-beta", Target.App(BETA))
        val store = FakeEditorStore(LauncherData(favorites = listOf(alpha, beta)))
        val session = session(store, isBlocked = { (it.target as? Target.App)?.component == BETA })
        val blocked = session.state.entries.single { it.id == "fav-beta" }

        session.state.move(1, 0)
        assertEquals(listOf("fav-beta", "fav-alpha"), session.state.entries.map { it.id })
        assertEquals(listOf("fav-beta", "fav-alpha"), store.data.favorites.map { it.id })

        session.rename(blocked, "Bedtime")
        assertEquals("Bedtime", session.state.labelOf(blocked))
        advanceUntilIdle()
        assertEquals("Bedtime", store.data.appNames[BETA])
    }

    @Test
    fun a_folder_unticked_stays_in_the_library() = runTest {
        val folder = Entry("folder", Target.Folder, popup = Popup(listOf(PopupRow.Item(Entry("inside", Target.App(BETA))))))
        val store = FakeEditorStore(LauncherData(favorites = listOf(folder), folders = listOf(folder)))
        val session = session(store)

        session.state.toggle(folder)
        advanceUntilIdle()

        assertEquals(emptyList<Entry>(), store.data.favorites)
        assertEquals(listOf(folder), store.data.folders)
    }

    @Test
    fun a_folder_favorite_shows_the_librarys_popup_but_keeps_its_own_conditions() = runTest {
        val condition = Condition.MeldMode("Home")
        val libraryRows = Popup(listOf(PopupRow.Item(Entry("lib-child", Target.App(BETA)))))
        val favoriteRows = Popup(listOf(PopupRow.Item(Entry("fav-child", Target.App(ALPHA)))))
        val favoriteFolder = Entry("folder", Target.Folder, popup = favoriteRows, conditions = listOf(condition))
        val libraryFolder = Entry("folder", Target.Folder, popup = libraryRows)
        val store = FakeEditorStore(LauncherData(favorites = listOf(favoriteFolder), folders = listOf(libraryFolder)))
        val session = session(store)

        val shown = session.state.entries.single()
        assertEquals(libraryRows, shown.popup)
        assertEquals(listOf(condition), shown.conditions)

        session.state.toggle(Entry(ALPHA, Target.App(ALPHA)))
        advanceUntilIdle()

        val savedFavorite = store.data.favorites.first { it.id == "folder" }
        assertEquals(libraryRows, savedFavorite.popup)
        assertEquals(listOf(condition), savedFavorite.conditions)
        assertEquals(emptyList<Condition>(), store.data.folders.single().conditions)
    }

    @Test
    fun a_favorites_popup_edit_writes_that_favorite() = runTest {
        val favorite = Entry("fav", Target.App(ALPHA))
        val store = FakeEditorStore(LauncherData(favorites = listOf(favorite)))
        val session = session(store, target = EditorTarget.Popup("fav"), loaded = listOf(WORK))

        val work = session.offeredShortcut()
        session.state.toggle(work)
        advanceUntilIdle()

        val expected = listOf(PopupRow.OwnShortcuts("pkg.alpha"), PopupRow.Item(work))
        assertEquals(expected, store.data.favorites.single().popup!!.rows)
        assertTrue(store.data.appPopups.isEmpty())
    }

    @Test
    fun a_non_favorite_apps_popup_goes_to_app_popups() = runTest {
        val stored = Entry("stored", Target.App(BETA))
        val store = FakeEditorStore(LauncherData(appPopups = mapOf(ALPHA to Popup(listOf(PopupRow.Item(stored))))))
        val session = session(store, target = EditorTarget.Popup(ALPHA), loaded = listOf(WORK))

        val work = session.offeredShortcut()
        session.state.toggle(work)
        advanceUntilIdle()

        assertEquals(listOf(PopupRow.Item(stored), PopupRow.Item(work)), store.data.appPopups.getValue(ALPHA).rows)
        assertEquals(emptyList<Entry>(), store.data.favorites)
        assertEquals(emptyList<Entry>(), store.data.folders)
    }

    @Test
    fun a_folders_popup_edit_updates_the_favorite_and_the_library() = runTest {
        val favoriteFolder = Entry("folder", Target.Folder)
        val libraryFolder = Entry("folder", Target.Folder, popup = Popup(emptyList()))
        val store = FakeEditorStore(LauncherData(favorites = listOf(favoriteFolder), folders = listOf(libraryFolder)))
        val session = session(store, target = EditorTarget.Popup("folder"), loaded = listOf(WORK))

        val work = session.offeredShortcut()
        session.state.toggle(work)
        advanceUntilIdle()

        val expected = listOf(PopupRow.Item(work))
        assertEquals(expected, store.data.favorites.single().popup!!.rows)
        assertEquals(expected, store.data.folders.single().popup!!.rows)
        assertEquals(store.data.favorites.single(), store.data.folders.single())
    }

    @Test
    fun an_apps_popup_does_not_enter_the_library() = runTest {
        val folder = Entry("folder", Target.Folder, popup = Popup(emptyList()))
        val store = FakeEditorStore(LauncherData(folders = listOf(folder)))
        val session = session(store, target = EditorTarget.Popup(ALPHA), loaded = listOf(WORK))

        val work = session.offeredShortcut()
        session.state.toggle(work)
        advanceUntilIdle()

        assertEquals(
            listOf(PopupRow.OwnShortcuts("pkg.alpha"), PopupRow.Item(work)),
            store.data.appPopups.getValue(ALPHA).rows,
        )
        assertEquals(listOf(folder), store.data.folders)
    }

    @Test
    fun an_app_with_no_stored_popup_starts_with_its_own_shortcuts() = runTest {
        val store = FakeEditorStore(LauncherData())
        val session = session(store, target = EditorTarget.Popup(ALPHA), loaded = listOf(WORK))

        assertEquals(listOf(PopupRow.OwnShortcuts("pkg.alpha")), session.state.rows)
        assertEquals("pkg.alpha", session.state.ownShortcutsApp)
        assertFalse(session.state.ownShortcutsHidden)
    }

    @Test
    fun candidates_leave_out_hidden_apps_disabled_shortcuts_and_the_edited_folder() = runTest {
        val hidden = AppInfo("pkg.hidden/.Main", "Hidden", "pkg.hidden")
        val disabled = ShortcutEntry("$TASKER/bed", "Tasker", TASKER, "bed", "Bed")
        val folder = Entry("folder", Target.Folder)
        val other = Entry("other", Target.Folder)
        val store = FakeEditorStore(
            LauncherData(
                favorites = listOf(folder),
                folders = listOf(folder, other),
                hiddenApps = setOf(hidden.component),
                settings = Settings(disabledShortcuts = setOf(disabled.key)),
            ),
        )
        val session = session(
            store,
            apps = APPS + hidden,
            loaded = listOf(WORK, disabled),
            userCandidates = listOf(ShortcutCandidate("user/one", "One", "Tasker")),
            counts = mapOf(ALPHA to 3, hidden.component to 9, BETA to 0),
            target = EditorTarget.Popup("folder"),
        )

        val candidates = session.state.candidates
        assertEquals(listOf(WORK.key, "user/one"), candidates.shortcuts.map { it.key })
        assertEquals(listOf(other.id), candidates.folders.map { it.id })
        assertEquals(listOf(ALPHA, BETA), candidates.apps.flatMap { section -> section.apps }.map { it.component })
        assertEquals(listOf(ALPHA), candidates.suggestions.map { it.component })
    }

    @Test
    fun rename_shows_at_once_and_is_stored() = runTest {
        val favorite = Entry("fav", Target.App(ALPHA))
        val store = FakeEditorStore(LauncherData(favorites = listOf(favorite)))
        val session = session(store)

        store.lock.lock()
        session.rename(favorite, "Renamed")
        assertEquals("Renamed", session.state.labelOf(favorite))
        assertTrue(store.data.appNames.isEmpty())

        store.lock.unlock()
        advanceUntilIdle()

        assertEquals("Renamed", store.data.appNames[ALPHA])
        assertNull(store.data.favorites.single().customLabel)
    }

    @Test
    fun a_popup_rename_stays_within_its_host() = runTest {
        val key = "$TASKER/work"
        val inside = Entry("inside", Target.Shortcut(key))
        val outside = Entry("outside", Target.Shortcut(key), customLabel = "Outside")
        val folder = Entry("folder", Target.Folder, popup = Popup(listOf(PopupRow.Item(inside))))
        val store = FakeEditorStore(LauncherData(favorites = listOf(folder, outside)))
        val session = session(store, target = EditorTarget.Popup("folder"))

        session.rename(inside, "Sneaky")
        assertEquals("Sneaky", session.state.entries.single().customLabel)
        advanceUntilIdle()

        val savedFolder = store.data.favorites.first { it.id == "folder" }
        assertEquals("Sneaky", savedFolder.popup!!.rows.filterIsInstance<PopupRow.Item>().single().entry.customLabel)
        assertEquals("Outside", store.data.favorites.first { it.id == "outside" }.customLabel)
    }

    @Test
    fun conditions_show_at_once_and_go_to_the_favorite_only() = runTest {
        val condition = Condition.MeldMode("Home")
        val folder = Entry("folder", Target.Folder, popup = Popup(emptyList()))
        val store = FakeEditorStore(LauncherData(favorites = listOf(folder), folders = listOf(folder)))
        val session = session(store)

        store.lock.lock()
        session.setConditions("folder", listOf(condition))
        assertEquals(listOf(condition), session.state.entries.single().conditions)
        assertEquals(emptyList<Condition>(), store.data.favorites.single().conditions)

        store.lock.unlock()
        advanceUntilIdle()
        assertEquals(listOf(condition), store.data.favorites.single().conditions)
        assertEquals(emptyList<Condition>(), store.data.folders.single().conditions)

        // The editor must carry the new conditions into its next write instead of the stale entry.
        session.state.toggle(Entry(BETA, Target.App(BETA)))
        advanceUntilIdle()
        assertEquals(listOf(condition), store.data.favorites.first { it.id == "folder" }.conditions)
        assertEquals(emptyList<Condition>(), store.data.folders.single().conditions)
    }

    @Test
    fun popup_entry_is_a_favorite_by_id_else_an_installed_app_else_null() {
        val favorite = Entry("fav-id", Target.App(ALPHA))
        val storedPopup = Popup(listOf(PopupRow.Item(Entry("child", Target.App(BETA)))))
        val data = LauncherData(favorites = listOf(favorite), appPopups = mapOf(BETA to storedPopup))

        assertEquals(favorite, EditorSession.popupEntry(data, APPS, EditorTarget.Popup("fav-id")))
        assertEquals(
            Entry(BETA, Target.App(BETA), popup = storedPopup),
            EditorSession.popupEntry(data, APPS, EditorTarget.Popup(BETA)),
        )
        assertNull(EditorSession.popupEntry(data, APPS, EditorTarget.Popup("pkg.missing/.Main")))
        assertNull(EditorSession.popupEntry(data, APPS, EditorTarget.Favorites))
    }
}
