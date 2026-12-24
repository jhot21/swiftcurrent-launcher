package me.jhot.swiftcurrent.ui.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp

/**
 * How dark the layers over the system wallpaper are, from 0 (clear) to 1: [home] behind Home, [page] behind the app
 * list and search.
 */
data class Wallpaper(val home: Float, val page: Float)

/** What is behind the launcher, by the id that is stored. */
object Backgrounds {
    const val BLACK = "black"
    const val WALLPAPER = "wallpaper"

    const val DIM_DEFAULT = 40

    /** Past this the picture is all but gone, and black does that better. */
    const val DIM_MAX = 80
    const val PAGE_DIM_DEFAULT = 70
    const val STEP = 5

    /** The solid colors on offer beside black. All dark, so the themes' text reads on them. */
    val COLORS: Map<String, Color> = linkedMapOf(
        "slate" to Color(0xFF1A2027),
        "navy" to Color(0xFF151B2E),
        "forest" to Color(0xFF0F1F17),
        "plum" to Color(0xFF1F1327),
        "wine" to Color(0xFF261219),
    )

    /** [palette] as it looks on [id]; black, the default, and ids this version does not know change nothing. */
    fun apply(palette: Palette, id: String): Palette {
        if (id == WALLPAPER) return palette.copy(dimText = lerp(palette.dimText, palette.text, 0.65f))
        val color = COLORS[id] ?: return palette
        fun lift(by: Float) = lerp(color, Color.White, by)
        return palette.copy(
            background = color, surface = lift(0.04f), sheet = lift(0.06f), card = lift(0.13f),
            chip = lift(0.19f), popupRule = lift(0.19f),
        )
    }

    fun wallpaper(id: String, dim: Int, pageDim: Int): Wallpaper? = if (id != WALLPAPER) {
        null
    } else {
        Wallpaper(dim.coerceIn(0, DIM_MAX) / 100f, pageDim.coerceIn(0, 100) / 100f)
    }
}

/** The shadow [AppText] draws under its letters; none, except over a wallpaper. */
val LocalTextShadow = staticCompositionLocalOf<Shadow?> { null }

private val wallpaperShadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset.Zero, 12f)

/** A page that may have the wallpaper behind its text. */
@Composable
fun OverWallpaper(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalTextShadow provides wallpaperShadow.takeIf { Tokens.wallpaper != null }, content = content)
