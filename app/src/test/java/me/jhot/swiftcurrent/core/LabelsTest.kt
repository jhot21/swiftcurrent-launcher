package me.jhot.swiftcurrent.core

import me.jhot.swiftcurrent.catalog.AppInfo
import me.jhot.swiftcurrent.shortcuts.userShortcutKey
import org.junit.Assert.assertEquals
import org.junit.Test

class LabelsTest {
    private val fallbacks = LabelFallbacks("app?", "shortcut?", "New folder")
    private val app = AppInfo("p/a", "Mine", "p", systemLabel = "System")

    private fun labels(data: LauncherData = LauncherData(), system: Map<String, String> = emptyMap()) =
        Labels(data, mapOf(app.component to app), system, fallbacks)

    private fun app(component: String, custom: String? = null) = Entry("e", Target.App(component), customLabel = custom)

    private fun shortcut(key: String, custom: String? = null) = Entry("s", Target.Shortcut(key), customLabel = custom)

    @Test
    fun an_app_uses_the_apps_label_and_resets_to_the_system_name() {
        assertEquals("Mine", labels().of(app("p/a", "ignored")))
        assertEquals("System", labels().defaultOf(app("p/a")))
    }

    @Test
    fun a_package_is_named_by_its_app_else_unknown() {
        assertEquals("Mine", labels().ofPackage("p"))
        assertEquals("app?", labels().ofPackage("gone"))
    }

    @Test
    fun a_missing_app_falls_back_to_the_stored_name_then_the_entrys_then_unknown() {
        val named = LauncherData(appNames = mapOf("gone/a" to "Stored"))
        assertEquals("Stored", labels(named).of(app("gone/a", "Kept")))
        assertEquals("Kept", labels().of(app("gone/a", "Kept")))
        assertEquals("app?", labels().of(app("gone/a")))
        assertEquals("app?", labels().defaultOf(app("gone/a", "Kept")))
    }

    @Test
    fun a_users_shortcut_defaults_to_its_own_label_and_a_system_one_to_the_systems() {
        val data = LauncherData(userShortcuts = listOf(UserShortcut("a", "p", "Own", "intent")))
        val system = mapOf("p/id" to "From system")
        assertEquals("Own", labels(data, system).defaultOf(shortcut(userShortcutKey("a"))))
        assertEquals("From system", labels(data, system).of(shortcut("p/id")))
    }

    @Test
    fun a_shortcut_with_no_known_label_is_unknown_never_its_key() {
        assertEquals("shortcut?", labels().of(shortcut("p/id")))
        assertEquals("shortcut?", labels().of(shortcut(userShortcutKey("gone"))))
    }

    @Test
    fun a_custom_label_wins_for_shortcuts_and_folders_and_blank_does_not() {
        val folder = Entry("f", Target.Folder, customLabel = "Work")
        assertEquals("Work", labels().of(folder))
        assertEquals("Chosen", labels().of(shortcut("p/id", "Chosen")))
        assertEquals("shortcut?", labels().of(shortcut("p/id", "  ")))
        assertEquals("New folder", labels().of(folder.copy(customLabel = "")))
    }

    @Test
    fun a_folder_defaults_to_new_folder() {
        assertEquals("New folder", labels().defaultOf(Entry("f", Target.Folder, customLabel = "Work")))
    }
}
