package me.jhot.swiftcurrent

import android.content.Context

/**
 * Whether Home's window has to show the wallpaper, kept apart from the settings because it is read before the window
 * exists. A window cannot be switched once it is drawing (it keeps its buffer opaque and smears every frame into the
 * next), so a change takes effect by starting a new activity with the other theme.
 */
object WindowStyle {
    fun wallpaper(context: Context): Boolean = prefs(context).getBoolean(KEY, false)

    fun setWallpaper(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY, on).apply()

    private fun prefs(context: Context) = context.getSharedPreferences("window", Context.MODE_PRIVATE)

    private const val KEY = "wallpaper"
}
