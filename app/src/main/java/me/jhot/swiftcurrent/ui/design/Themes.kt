package me.jhot.swiftcurrent.ui.design

import android.content.Context
import androidx.compose.ui.graphics.Color

/** A color the dots (and what is filled like them) can take instead of the theme's own. */
enum class DotColor(val id: String, val color: Color) {
    Coral("coral", Color(0xFFFF6B6B)),
    Orange("orange", Color(0xFFE0A458)),
    Yellow("yellow", Color(0xFFFFD75E)),
    Green("green", Color(0xFF5FD08A)),
    Blue("blue", Color(0xFF6FA8FF)),
    Purple("purple", Color(0xFFC39BF7)),
    ;

    companion object {
        /** The stored value for "as the theme has it". */
        const val THEME = "theme"
    }
}

/** The color themes, by the id that is stored. */
object Themes {
    const val SWIFTCURRENT = "swiftcurrent"

    /** Colors taken from the system wallpaper. */
    const val MATERIAL_YOU = "you"

    private fun tinted(text: Long, dimText: Long, dot: Long) =
        Palette.Swiftcurrent.copy(text = Color(text), dimText = Color(dimText), dot = Color(dot))

    private val fixed = mapOf(
        SWIFTCURRENT to Palette.Swiftcurrent,
        "warm" to tinted(0xFFF4E7D3, 0xFFA89C8A, 0xFFE0A458),
        "amber" to tinted(0xFFFFC66D, 0xFFB0894A, 0xFFFFB000),
        "green" to tinted(0xFFD6F5DC, 0xFF7FA98A, 0xFF5FD08A),
        "blue" to tinted(0xFFE3EEFF, 0xFF8C9BB5, 0xFF6FA8FF),
    )

    /** In the order the page offers them. */
    val IDS: List<String> = listOf(SWIFTCURRENT, MATERIAL_YOU, "warm", "amber", "green", "blue")

    /** An id this version does not know reads as the default. [materialYou] is only asked when it is chosen. */
    fun palette(theme: String, dot: String, materialYou: () -> Palette): Palette {
        val base = if (theme == MATERIAL_YOU) materialYou() else fixed[theme] ?: Palette.Swiftcurrent
        val color = DotColor.entries.firstOrNull { it.id == dot }?.color ?: return base
        return base.copy(dot = color)
    }

    /** The system's own tonal colors, which follow the wallpaper. The bottom layer stays black. */
    fun materialYou(context: Context): Palette {
        fun system(id: Int) = Color(context.getColor(id))
        return Palette.Swiftcurrent.copy(
            surface = system(android.R.color.system_neutral1_900),
            sheet = system(android.R.color.system_neutral1_900),
            card = system(android.R.color.system_neutral2_800),
            chip = system(android.R.color.system_neutral2_700),
            popupRule = system(android.R.color.system_neutral2_700),
            text = system(android.R.color.system_neutral1_50),
            dimText = system(android.R.color.system_neutral2_300),
            dot = system(android.R.color.system_accent1_200),
            onFill = system(android.R.color.system_neutral1_900),
        )
    }
}
