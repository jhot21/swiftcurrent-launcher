package me.jhot.swiftcurrent.clock.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens

/**
 * Material 3 for the alarm pickers alone, in the app's greys and font. Clock's roles map as the rest of the alarm
 * screens do (AlarmLook): its accent to the light grey, its tinted surfaces to the greys between card and chip. No
 * other screen uses Material, so nothing outside a picker changes.
 */
@Composable
internal fun AlarmPickerTheme(content: @Composable () -> Unit) {
    val palette = Tokens.palette
    val colors = remember(palette) { pickerColors() }
    MaterialTheme(colorScheme = colors, shapes = pickerShapes, typography = pickerType, content = content)
}

/** A picked hour or minute box and the range between two picked days: between the dialog's grey and the accent. */
internal fun pickerColors(): ColorScheme {
    val selected = AlarmLook.accent.copy(alpha = 0.3f).compositeOver(Tokens.card)
    // Material's own defaults fill every role not named here, so they have to be of the right brightness.
    val base = if (Tokens.darkText) lightColorScheme() else darkColorScheme()
    return base.copy(
        primary = AlarmLook.accent,
        onPrimary = AlarmLook.onAccent,
        primaryContainer = selected,
        onPrimaryContainer = Tokens.text,
        secondaryContainer = selected,
        onSecondaryContainer = Tokens.text,
        // AM/PM as Clock: the + button's colour.
        tertiaryContainer = AlarmLook.accent,
        onTertiaryContainer = AlarmLook.onAccent,
        background = Tokens.background,
        onBackground = Tokens.text,
        surface = Tokens.card,
        onSurface = Tokens.text,
        onSurfaceVariant = Tokens.dimText,
        surfaceTint = Color.Transparent,
        surfaceContainerHigh = Tokens.card,
        // The dial and the hour and minute boxes not picked: a step lighter than the dialog, as in Clock.
        surfaceContainerHighest = Tokens.chip,
        outline = AlarmLook.outline,
        outlineVariant = Tokens.chip,
        scrim = AlarmLook.scrim,
    )
}

// Clock's corners: 28dp dialogs, 8dp hour and minute boxes. These are Material's own, written out so they stay.
private val pickerShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val pickerType = Typography().run {
    fun TextStyle.inAppFont() = copy(fontFamily = AppType.materialFont)
    Typography(
        displayLarge = displayLarge.inAppFont(),
        displayMedium = displayMedium.inAppFont(),
        displaySmall = displaySmall.inAppFont(),
        headlineLarge = headlineLarge.inAppFont(),
        headlineMedium = headlineMedium.inAppFont(),
        headlineSmall = headlineSmall.inAppFont(),
        titleLarge = titleLarge.inAppFont(),
        titleMedium = titleMedium.inAppFont(),
        titleSmall = titleSmall.inAppFont(),
        bodyLarge = bodyLarge.inAppFont(),
        bodyMedium = bodyMedium.inAppFont(),
        bodySmall = bodySmall.inAppFont(),
        labelLarge = labelLarge.inAppFont(),
        labelMedium = labelMedium.inAppFont(),
        labelSmall = labelSmall.inAppFont(),
    )
}

/** Cancel or OK at the foot of a picker, in sentence case as Clock's. */
@Composable
internal fun PickerButton(text: String, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.testTag(tag)) { Text(text) }
}
