package me.jhot.swiftcurrent.ui.design

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.core.Target
import java.util.concurrent.ConcurrentHashMap

/** What leads a row, by the id that is stored. */
enum class RowIconStyle(val id: String) {
    Dot("dot"),
    None("none"),
    Apps("apps"),
    Themed("themed"),

    /** From an installed icon pack, which `Settings.iconPack` names. */
    Pack("pack"),
    ;

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: Dot
    }
}

/** An installed icon pack. */
data class IconPack(val packageName: String, val label: String)

/** How icons are to be had. [pack] matters to [RowIconStyle.Pack] only; [tint] draws its icons in the text color. */
data class IconChoice(val style: RowIconStyle, val pack: String = "", val tint: Boolean = false)

/** [tint] for a one-color icon, which is drawn in the text color. */
class RowIcon(val bitmap: ImageBitmap, val tint: Boolean)

/** Where row icons come from. Blocking. Null where there is none to show, and the row keeps its dot. */
fun interface RowIconSource {
    fun load(target: Target, choice: IconChoice, sizePx: Int): RowIcon?

    fun packs(): List<IconPack> = emptyList()

    companion object {
        val None = RowIconSource { _, _, _ -> null }
    }
}

/**
 * The icons of one [choice], each loaded once. A new instance is made when the choice or what is installed changes,
 * which is how the cache is emptied.
 */
class RowIcons(
    val choice: IconChoice,
    private val source: RowIconSource,
    private val sizePx: Int,
    val io: CoroutineDispatcher,
) {
    /** A load that was made, with or without an icon to show for it. */
    class Loaded(val icon: RowIcon?)

    private val cache = ConcurrentHashMap<Target, Loaded>()

    fun cached(target: Target): Loaded? = cache[target]

    fun load(target: Target): Loaded = cache.getOrPut(target) {
        // Another app's resources can be broken in any way; that costs its icon, never the row.
        Loaded(runCatching { source.load(target, choice, sizePx) }.getOrNull())
    }
}

/** Null, the default, draws dots everywhere. */
val LocalRowIcons = compositionLocalOf<RowIcons?> { null }

/**
 * The dot, or what the owner chose in its place. Everything takes the dot's room in the layout, an icon drawing past
 * it on all sides, so no label moves. A row with no [target] of its own, and a folder, keeps the dot.
 */
@Composable
fun RowLead(target: Target?) {
    val icons = LocalRowIcons.current
    val style = icons?.choice?.style ?: RowIconStyle.Dot
    if (style == RowIconStyle.None) {
        Spacer(Modifier.size(Tokens.dotSize))
        return
    }
    if (icons == null || style == RowIconStyle.Dot || target == null || target is Target.Folder) {
        Dot()
        return
    }
    val loaded by produceState(icons.cached(target), icons, target) {
        value = icons.cached(target) ?: withContext(icons.io) { icons.load(target) }
    }
    val state = loaded
    val icon = state?.icon
    when {
        icon != null -> Box(Modifier.size(Tokens.dotSize), contentAlignment = Alignment.Center) {
            Image(
                icon.bitmap, contentDescription = null,
                modifier = Modifier.requiredSize(Tokens.rowIconSize).testTag("row-icon"),
                colorFilter = if (icon.tint) ColorFilter.tint(Tokens.text) else null,
            )
        }
        state != null -> Dot()
        // Still loading: blank, so a dot never flashes up where an icon is about to be.
        else -> Spacer(Modifier.size(Tokens.dotSize))
    }
}
