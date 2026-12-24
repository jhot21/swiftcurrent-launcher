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
import me.jhot.swiftcurrent.core.IconChoices
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.core.UserShortcut
import me.jhot.swiftcurrent.shortcuts.userShortcutId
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

    /** The stored picture of a shortcut the owner made. */
    fun picture(bytes: ByteArray, sizePx: Int): RowIcon? = null

    /** The icon the owner picked, see `IconChoices`; null when it is no longer to be had. */
    fun custom(choice: String, tintPack: Boolean, sizePx: Int): RowIcon? = null

    /** The names of everything [pack] can draw, the one it draws for [component] first. */
    fun packIcons(pack: String, component: String?): List<String> = emptyList()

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
    private val picked: Map<String, String> = emptyMap(),
    /** The shortcuts the owner made, whose pictures are stored with them. */
    private val own: List<UserShortcut> = emptyList(),
) {
    /** A load that was made, with or without an icon to show for it. */
    class Loaded(val icon: RowIcon?)

    private val cache = ConcurrentHashMap<String, Loaded>()

    fun isPicked(key: String) = key in picked

    fun cached(key: String): Loaded? = cache[key]

    fun load(target: Target, key: String): Loaded {
        cache[key]?.let { return it }
        // Another app's resources can be broken in any way; that costs its icon, never the row.
        val chosen = runCatching { picked[key]?.let { source.custom(it, choice.tint, sizePx) } }
        val icon = chosen.getOrNull()?.let { Result.success(it) } ?: runCatching { byStyle(target) }
        val loaded = Loaded(icon.getOrNull())
        // A failure may pass (shortcuts cannot be read until this is the home app), so it is asked again next time.
        if (chosen.isSuccess && icon.isSuccess) cache[key] = loaded
        return loaded
    }

    private fun byStyle(target: Target): RowIcon? {
        if (choice.style == RowIconStyle.Dot) return null
        // No app stands behind a folder, so it gets a folder's picture whatever the style.
        if (target is Target.Folder) return source.custom(IconChoices.builtin("folder"), tintPack = false, sizePx)
        val id = (target as? Target.Shortcut)?.let { userShortcutId(it.key) } ?: return source.load(target, choice, sizePx)
        // Neither themes nor packs cover shortcuts.
        if (choice.style != RowIconStyle.Apps) return null
        return own.firstOrNull { it.id == id }?.iconBytes?.let { source.picture(it, sizePx) }
    }
}

/** Null, the default, draws dots everywhere. */
val LocalRowIcons = compositionLocalOf<RowIcons?> { null }

/**
 * The dot, or what the owner chose in its place. Everything takes the dot's room in the layout, an icon drawing past
 * it on all sides, so no label moves. A row with no [target] of its own keeps the dot; a folder is told apart by
 * [entryId]. With dots, only an icon picked by hand shows.
 */
@Composable
fun RowLead(target: Target?, entryId: String = "") {
    val icons = LocalRowIcons.current
    val style = icons?.choice?.style ?: RowIconStyle.Dot
    if (style == RowIconStyle.None) {
        Spacer(Modifier.size(Tokens.dotSize))
        return
    }
    val key = target?.let { IconChoices.key(it, entryId) }
    if (icons == null || target == null || key == null || (style == RowIconStyle.Dot && !icons.isPicked(key))) {
        Dot()
        return
    }
    val loaded by produceState(icons.cached(key), icons, key) {
        value = icons.cached(key) ?: withContext(icons.io) { icons.load(target, key) }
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
