package com.scare.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ScareColorScheme = darkColorScheme(
    primary = ScarePrimary, onPrimary = ScareBackground,
    primaryContainer = ScareSurfaceRaised, onPrimaryContainer = ScarePrimary,
    secondary = ScareTextMuted, onSecondary = ScareBackground,
    secondaryContainer = ScareSurfaceRaised, onSecondaryContainer = ScareText,
    tertiary = ScareSuccess, onTertiary = ScareBackground,
    tertiaryContainer = ScareSurfaceRaised, onTertiaryContainer = ScareSuccess,
    background = ScareBackground, onBackground = ScareText,
    surface = ScareSurface, onSurface = ScareText,
    surfaceVariant = ScareSurfaceRaised, onSurfaceVariant = ScareTextMuted,
    surfaceTint = Color.Transparent,
    error = ScareError, onError = ScareBackground,
    errorContainer = ScareSurfaceRaised, onErrorContainer = ScareError,
    outline = ScareDivider, outlineVariant = ScareDivider,
    inverseSurface = ScareText, inverseOnSurface = ScareBackground, inversePrimary = ScareBackground,
    scrim = Color.Black,
    surfaceDim = ScareBackground, surfaceBright = ScareSurfaceRaised,
    surfaceContainerLowest = ScareBackground, surfaceContainerLow = ScareSurface,
    surfaceContainer = ScareSurface, surfaceContainerHigh = ScareSurfaceRaised,
    surfaceContainerHighest = ScareSurfaceRaised
)

/**
 * Fixed v1.2 product palette. Parameters remain source-compatible with existing callers;
 * neither system light mode nor an explicit dynamicColor=true replaces the approved palette.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun ScareTheme(darkTheme: Boolean = true, dynamicColor: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ScareColorScheme, typography = Typography,
        shapes = Shapes(small = RoundedCornerShape(ScareRadius.Control),
            medium = RoundedCornerShape(ScareRadius.Card), large = RoundedCornerShape(ScareRadius.Card),
            extraLarge = RoundedCornerShape(ScareRadius.Control)),
        content = content)
}
