package me.jhot.swiftcurrent.ui.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * How much of Home the page above it covers, from 0 to 1. Only a see-through page needs it: Home stays drawn under the
 * app list and search, and must fade out as they arrive and back as they leave. The page reports how far in it is as a
 * function read in Home's draw layer, so a drag redraws without recomposing.
 */
class HomeCover {
    private var reporters by mutableStateOf<List<() -> Float>>(emptyList())

    /** The parts multiply: a page halfway through fading in, itself dragged halfway off, covers a quarter. */
    fun amount(): Float =
        if (reporters.isEmpty()) 0f else reporters.fold(1f) { acc, part -> acc * part().coerceIn(0f, 1f) }

    @Composable
    fun Report(part: () -> Float) {
        DisposableEffect(part) {
            reporters = reporters + part
            onDispose { reporters = reporters - part }
        }
    }
}

val LocalHomeCover = compositionLocalOf { HomeCover() }
