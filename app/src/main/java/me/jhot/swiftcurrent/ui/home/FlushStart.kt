package me.jhot.swiftcurrent.ui.home

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextStyle

/**
 * Pulls large text left by the blank space the font leaves before its first character, so its ink lines up with the
 * small text under it. The space differs by digit ("1" has about twice that of the rest) and grows with the size.
 * The width given up goes to whatever follows in the row.
 */
@Composable
fun Modifier.flushStart(text: String, style: TextStyle): Modifier {
    val typeface = LocalFontFamilyResolver.current.resolve(style.fontFamily, style.fontWeight!!).value as Typeface
    val size = with(LocalDensity.current) { style.fontSize.toPx() }
    val bearing = remember(text.take(1), typeface, size) {
        val paint = Paint().apply {
            this.typeface = typeface
            textSize = size
        }
        Rect().also { paint.getTextBounds(text, 0, minOf(1, text.length), it) }.left.coerceAtLeast(0)
    }
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout((placeable.width - bearing).coerceAtLeast(0), placeable.height) { placeable.place(-bearing, 0) }
    }
}
