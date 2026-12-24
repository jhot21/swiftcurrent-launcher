package me.jhot.swiftcurrent.icons

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.shortcuts.userShortcutId
import me.jhot.swiftcurrent.ui.design.RowIcon
import me.jhot.swiftcurrent.ui.design.RowIconSource

/** Icons as the system has them. [userShortcutIcon] gives the stored picture of a shortcut the owner made. */
class AndroidRowIcons(context: Context, private val userShortcutIcon: (id: String) -> ByteArray?) : RowIconSource {
    private val context = context.applicationContext
    private val packageManager = context.packageManager
    private val launcherApps = context.getSystemService(LauncherApps::class.java)

    override fun load(target: Target, themed: Boolean, sizePx: Int): RowIcon? = when (target) {
        is Target.App -> app(target.component, themed, sizePx)
        // A shortcut has no one-color form.
        is Target.Shortcut -> if (themed) null else shortcut(target.key, sizePx)
        Target.Folder -> null
    }

    private fun app(component: String, themed: Boolean, sizePx: Int): RowIcon? {
        val name = ComponentName.unflattenFromString(component) ?: return null
        val icon = packageManager.getActivityIcon(name)
        if (!themed) return full(icon, sizePx)
        val glyph = (icon as? AdaptiveIconDrawable)?.monochrome ?: return null
        return RowIcon(visiblePart(glyph, sizePx).asImageBitmap(), tint = true)
    }

    /** A one-color layer is drawn 108 units wide with its glyph inside the middle 66; only that middle is kept. */
    private fun visiblePart(layer: Drawable, sizePx: Int): Bitmap {
        val whole = sizePx * 108 / 66
        val margin = (whole - sizePx) / 2
        return Bitmap.createBitmap(layer.toBitmap(whole, whole), margin, margin, sizePx, sizePx)
    }

    private fun shortcut(key: String, sizePx: Int): RowIcon? {
        val own = userShortcutId(key)
        if (own != null) {
            val bytes = userShortcutIcon(own) ?: return null
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            return RowIcon(Bitmap.createScaledBitmap(bitmap, sizePx, sizePx, true).asImageBitmap(), tint = false)
        }
        val query = LauncherApps.ShortcutQuery().setPackage(key.substringBefore('/')).setShortcutIds(listOf(key.substringAfter('/')))
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED,
            )
        val info = launcherApps.getShortcuts(query, Process.myUserHandle())?.firstOrNull() ?: return null
        val icon = launcherApps.getShortcutIconDrawable(info, context.resources.displayMetrics.densityDpi) ?: return null
        return full(icon, sizePx)
    }

    private fun full(icon: Drawable, sizePx: Int) = RowIcon(icon.toBitmap(sizePx, sizePx).asImageBitmap(), tint = false)
}
