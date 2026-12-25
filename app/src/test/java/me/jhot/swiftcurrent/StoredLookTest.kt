package me.jhot.swiftcurrent

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.shell.PinShortcutActivity
import me.jhot.swiftcurrent.ui.design.Backgrounds
import me.jhot.swiftcurrent.ui.design.Palette
import me.jhot.swiftcurrent.ui.design.Tokens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class StoredLookTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val navy = Look(theme = "swiftcurrent", dot = "theme", background = "navy", darkText = false)

    @After
    fun reset() {
        Tokens.palette = Palette.Swiftcurrent
    }

    @Test
    fun what_is_written_is_read_back() {
        StoredLook.write(context, navy)
        assertEquals(navy, StoredLook.read(context))
    }

    @Test
    fun nothing_stored_or_a_broken_file_reads_as_nothing() {
        assertNull(StoredLook.read(context))
        File(context.createDeviceProtectedStorageContext().filesDir.apply { mkdirs() }, "look").writeText("half a li")
        assertNull(StoredLook.read(context))
    }

    /** An owner who never touched Appearance gets no file, and nothing is read for them. */
    @Test
    fun the_default_look_writes_nothing() {
        StoredLook.write(context, Look.DEFAULT)
        assertNull(StoredLook.read(context))
    }

    @Test
    fun going_back_to_the_default_replaces_what_was_stored() {
        StoredLook.write(context, navy)
        StoredLook.write(context, Look.DEFAULT)
        assertEquals(Look.DEFAULT, StoredLook.read(context))
    }

    @Test
    fun the_dimming_and_the_status_bar_are_part_of_the_look() {
        val look = Look.DEFAULT.copy(background = "wallpaper", dim = 25, pageDim = 90, hideStatusBar = true)
        StoredLook.write(context, look)
        assertEquals(look, StoredLook.read(context))
    }

    /** A half-written file belongs to whoever is writing it; reading must not sweep it away. */
    @Test
    fun reading_leaves_a_write_in_progress_alone() {
        StoredLook.write(context, navy)
        val writing = File(context.createDeviceProtectedStorageContext().filesDir, "look.new")
        writing.writeText("in progress")
        assertEquals(navy, StoredLook.read(context))
        assertEquals("in progress", writing.readText())
    }

    @Test
    fun a_broken_file_is_replaced_even_by_the_default() {
        File(context.createDeviceProtectedStorageContext().filesDir.apply { mkdirs() }, "look").writeText("half a li")
        StoredLook.write(context, Look.DEFAULT)
        assertEquals(Look.DEFAULT, StoredLook.read(context))
    }

    @Test
    fun the_add_shortcut_screen_takes_the_colors_when_it_starts_the_app() {
        StoredLook.write(context, navy)
        PinShortcutActivity.sourceOverride = me.jhot.swiftcurrent.shortcuts.PinRequestSource { null }
        try {
            val intent = Intent(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT).setClassName(context, PinShortcutActivity::class.java.name)
            ActivityScenario.launch<PinShortcutActivity>(intent).use {
                assertEquals(Backgrounds.COLORS.getValue("navy"), Tokens.background)
            }
        } finally {
            PinShortcutActivity.sourceOverride = null
        }
    }
}
