package me.jhot.swiftcurrent.context

import me.jhot.swiftcurrent.catalog.AppInfo
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.Popup
import me.jhot.swiftcurrent.core.PopupRow
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.core.UserShortcut
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockedAppsTest {
    private val blocked = setOf("pkg.alpha", "pkg.browser", "pkg.tasker")
    private val userPackages = mapOf("user/u1" to "pkg.browser")

    @Test fun an_app_is_blocked_by_its_component_package() {
        assertTrue(BlockedApps.isBlocked(Entry("a", Target.App("pkg.alpha/.Main")), blocked, userPackages))
        assertFalse(BlockedApps.isBlocked(Entry("b", Target.App("pkg.beta/.Main")), blocked, userPackages))
    }

    @Test fun a_system_shortcut_is_blocked_by_the_package_before_the_slash() {
        assertTrue(BlockedApps.isBlocked(Entry("s", Target.Shortcut("pkg.tasker/work")), blocked, userPackages))
    }

    @Test fun a_user_shortcut_is_blocked_by_its_owner_package_not_the_user_prefix() {
        assertTrue(BlockedApps.isBlocked(Entry("u", Target.Shortcut("user/u1")), blocked, userPackages))
        assertFalse(BlockedApps.isBlocked(Entry("u", Target.Shortcut("user/missing")), setOf("user"), userPackages))
    }

    @Test fun a_mixed_folder_stays_but_an_all_blocked_folder_goes() {
        val mixed = Entry(
            "f", Target.Folder,
            popup = Popup(
                listOf(
                    PopupRow.Item(Entry("a", Target.App("pkg.alpha/.Main"))),
                    PopupRow.Item(Entry("b", Target.App("pkg.beta/.Main"))),
                ),
            ),
        )
        val all = Entry(
            "f2", Target.Folder,
            popup = Popup(
                listOf(
                    PopupRow.Item(Entry("a", Target.App("pkg.alpha/.Main"))),
                    PopupRow.Item(Entry("s", Target.Shortcut("pkg.tasker/work"))),
                ),
            ),
        )
        assertFalse(BlockedApps.isBlocked(mixed, blocked, userPackages))
        assertTrue(BlockedApps.isBlocked(all, blocked, userPackages))
    }

    @Test fun an_empty_folder_is_not_blocked() {
        assertFalse(BlockedApps.isBlocked(Entry("f", Target.Folder, popup = Popup(emptyList())), blocked, userPackages))
    }

    @Test fun own_shortcuts_are_blocked_with_their_app() {
        assertTrue(BlockedApps.isBlocked(PopupRow.OwnShortcuts("pkg.alpha"), blocked, userPackages))
        assertFalse(BlockedApps.isBlocked(PopupRow.OwnShortcuts("pkg.beta"), blocked, userPackages))
    }

    @Test fun search_models_use_their_own_package() {
        assertTrue(BlockedApps.isBlocked(AppInfo("pkg.alpha/.Main", "Alpha", "pkg.alpha"), blocked))
        assertTrue(BlockedApps.isBlocked(ShortcutEntry("pkg.tasker/w", "Tasker", "pkg.tasker", "w", "Work"), blocked))
        assertTrue(BlockedApps.isBlocked(UserShortcut("u1", "pkg.browser", "Docs", "https://example.com"), blocked))
    }
}
