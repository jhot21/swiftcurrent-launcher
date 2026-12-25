package me.jhot.swiftcurrent.ui.design

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.runtime.Composable

/**
 * The system bars' room, whether or not the bars are showing. Hiding the status bar then moves nothing, and nothing
 * slides up under the camera.
 */
@OptIn(ExperimentalLayoutApi::class)
object SteadyInsets {
    val statusBars: WindowInsets @Composable get() = WindowInsets.statusBarsIgnoringVisibility
    val systemBars: WindowInsets @Composable get() = WindowInsets.systemBarsIgnoringVisibility
}
