package me.jhot.swiftcurrent

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

/** Draws behind transparent bars, with icons that contrast with what the look puts under them. */
fun ComponentActivity.edgeToEdge(darkText: Boolean) {
    val style = if (darkText) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT)
    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
}
