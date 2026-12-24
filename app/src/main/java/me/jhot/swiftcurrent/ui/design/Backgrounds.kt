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

    /** The white over the wallpaper under dark text, which needs more of it than light text needs black. */
    const val VEIL_DEFAULT = 55
    const val STEP = 5

    /** The solid colors on offer beside black. All dark, so the themes' text reads on them. */
    val COLORS: Map<String, Color> = linkedMapOf(
        "slate" to Color(0xFF1A2027),
        "navy" to Color(0xFF151B2E),
        "forest" to Color(0xFF0F1F17),
        "plum" to Color(0xFF1F1327),
        "wine" to Color(0xFF261219),
    )

    /** What each of them, black included, turns into under dark text. */
    val PALE: Map<String, Color> = linkedMapOf(
        BLACK to Color(0xFFF4F1EA),
        "slate" to Color(0xFFE4E9EE),
        "navy" to Color(0xFFE3E9F7),
        "forest" to Color(0xFFE3F0E6),
        "plum" to Color(0xFFF0E6F4),
        "wine" to Color(0xFFF7E6E9),
    )

    /** The same colors with dark text on pale surfaces; the hue of the theme's dot carries through. */
    private fun pale(palette: Palette): Palette {
        fun shade(by: Float) = lerp(palette.dot, Color.Black, by)
        return onSurfaces(PALE.getValue(BLACK), Color.Black, palette).copy(
            text = shade(0.86f), dimText = shade(0.66f), dot = shade(0.48f),
            error = Color(0xFFB3261E), onFill = Color.White,
        )
    }

    /** The layers above [base], each a step further toward [toward]. */
    private fun onSurfaces(base: Color, toward: Color, palette: Palette, steps: List<Float> = listOf(0.02f, 0.03f, 0.08f, 0.14f)): Palette {
        fun step(by: Float) = lerp(base, toward, by)
        return palette.copy(
            background = base, surface = step(steps[0]), sheet = step(steps[1]), card = step(steps[2]),
            chip = step(steps[3]), popupRule = step(steps[3]),
        )
    }

    /** [palette] as it looks on [id]; black, the default, and ids this version does not know change nothing. */
    fun apply(palette: Palette, id: String, darkText: Boolean = false): Palette {
        if (darkText) {
            val dark = pale(palette)
            // Over a picture the grey has to be nearly as dark as the text.
            if (id == WALLPAPER) return dark.copy(dimText = lerp(dark.dimText, dark.text, 0.65f))
            return PALE[id]?.let { onSurfaces(it, Color.Black, dark) } ?: dark
        }
        if (id == WALLPAPER) return palette.copy(dimText = lerp(palette.dimText, palette.text, 0.65f))
        val color = COLORS[id] ?: return palette
        return onSurfaces(color, Color.White, palette, listOf(0.04f, 0.06f, 0.13f, 0.19f))
    }

    fun wallpaper(id: String, dim: Int, pageDim: Int): Wallpaper? = if (id != WALLPAPER) {
        null
    } else {
        Wallpaper(dim.coerceIn(0, DIM_MAX) / 100f, pageDim.coerceIn(0, 100) / 100f)
    }
}

/** The shadow [AppText] draws under its letters; none, except over a wallpaper. */
val LocalTextShadow = staticCompositionLocalOf<Shadow?> { null }

private val darkShadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset.Zero, 12f)
private val paleShadow = Shadow(Color.White.copy(alpha = 0.8f), Offset.Zero, 12f)

/** A page that may have the wallpaper behind its text. */
@Composable
fun OverWallpaper(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalTextShadow provides (if (Tokens.darkText) paleShadow else darkShadow).takeIf { Tokens.wallpaper != null }, content = content)
