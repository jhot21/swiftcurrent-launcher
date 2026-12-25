package me.jhot.swiftcurrent

import android.app.Activity
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.util.AtomicFile
import androidx.compose.ui.graphics.toArgb
import me.jhot.swiftcurrent.ui.design.Backgrounds
import me.jhot.swiftcurrent.ui.design.DotColor
import me.jhot.swiftcurrent.ui.design.Palette
import me.jhot.swiftcurrent.ui.design.Themes
import me.jhot.swiftcurrent.ui.design.Tokens
import java.io.File

/** The part of the settings that decides colors and the kind of window. */
data class Look(val theme: String, val dot: String, val background: String, val darkText: Boolean) {
    val wallpaper: Boolean get() = background == Backgrounds.WALLPAPER

    fun palette(context: Context): Palette =
        Backgrounds.apply(Themes.palette(theme, dot) { Themes.materialYou(context) }, background, darkText)

    companion object {
        val DEFAULT = Look(Themes.SWIFTCURRENT, DotColor.THEME, Backgrounds.BLACK, darkText = false)
    }
}

/**
 * A copy of the [Look], for screens that draw before the settings are read, or in a process that never reads them: the
 * ringing screen runs on its own, possibly before the first unlock, so this is kept in device-protected storage. A file
 * read each time rather than preferences, which another process would go on holding stale.
 */
object StoredLook {
    fun read(context: Context): Look? = runCatching {
        val lines = file(context).readFully().decodeToString().split('\n')
        if (lines.size != 5 || lines[4] != END) return null
        Look(lines[0], lines[1], lines[2], lines[3].toBooleanStrict())
    }.getOrNull()

    /** Writes only a change, so an owner who never chose a look gets no file at all. */
    fun write(context: Context, look: Look) {
        if ((read(context) ?: Look.DEFAULT) == look) return
        val file = file(context)
        runCatching {
            val out = file.startWrite()
            try {
                out.write(listOf(look.theme, look.dot, look.background, look.darkText, END).joinToString("\n").toByteArray())
                file.finishWrite(out)
            } catch (e: java.io.IOException) {
                file.failWrite(out)
                throw e
            }
        }
    }

    /** Puts the stored colors in use for [activity] before it draws. Without any, nothing changes. */
    fun use(activity: Activity): Look? {
        val look = read(activity) ?: return null
        // Colors are never worth an alarm screen that does not open.
        runCatching {
            Tokens.palette = look.palette(activity)
            // The window shows before the first frame does; its theme only knows black.
            if (!look.wallpaper) activity.window.setBackgroundDrawable(ColorDrawable(Tokens.background.toArgb()))
        }
        return look
    }

    private fun file(context: Context) = AtomicFile(File(context.createDeviceProtectedStorageContext().filesDir, "look"))

    private const val END = "end"
}
