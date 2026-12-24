package me.jhot.swiftcurrent.core

import org.junit.Assert.assertEquals
import org.junit.Test

class IconChoicesTest {
    /** An app is filed under itself, so its icon follows it; folders are told apart by their entry. */
    @Test
    fun each_kind_has_its_own_key() {
        assertEquals("a/.M", IconChoices.key(Target.App("a/.M"), "whatever"))
        assertEquals("shortcut:a/1", IconChoices.key(Target.Shortcut("a/1"), "a/1"))
        assertEquals("folder:f1", IconChoices.key(Target.Folder, "f1"))
    }

    @Test
    fun a_choice_is_stored_backed_up_and_reset() {
        val set = IconChoices.set(LauncherData(), "folder:f1", IconChoices.builtin("star"))
        val restored = (Backup.import(Backup.export(set)) as ImportResult.Ok).data
        assertEquals(mapOf("folder:f1" to "builtin:star"), restored.icons)
        assertEquals(emptyMap<String, String>(), IconChoices.set(restored, "folder:f1", null).icons)
    }
}
