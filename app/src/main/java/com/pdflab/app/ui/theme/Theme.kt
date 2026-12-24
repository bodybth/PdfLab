package com.pdflab.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.pdflab.app.core.ThemeMode

private val LightColors = lightColorScheme(
    primary = SagePrimaryLight,
    onPrimary = SageOnPrimaryLight,
    primaryContainer = SagePrimaryContainerLight,
    onPrimaryContainer = SageOnPrimaryContainerLight,
    secondary = SlateSecondaryLight,
    onSecondary = SlateOnSecondaryLight,
    secondaryContainer = SlateSecondaryContainerLight,
    onSecondaryContainer = SlateOnSecondaryContainerLight,
    tertiary = MistTertiaryLight,
    tertiaryContainer = MistTertiaryContainerLight,
    background = StoneBackgroundLight,
    onBackground = InkOnSurfaceLight,
    surface = StoneSurfaceLight,
    onSurface = InkOnSurfaceLight,
    surfaceVariant = StoneSurfaceVariantLight,
    onSurfaceVariant = MutedInkLight,
    surfaceContainerLow = StoneSurfaceContainerLowLight,
    outline = StoneOutlineLight,
    outlineVariant = StoneOutlineVariantLight,
    error = ClayErrorLight
)

private val DarkColors = darkColorScheme(
    primary = SagePrimaryDark,
    onPrimary = SageOnPrimaryDark,
    primaryContainer = SagePrimaryContainerDark,
    onPrimaryContainer = SageOnPrimaryContainerDark,
    secondary = SlateSecondaryDark,
    onSecondary = SlateOnSecondaryDark,
    secondaryContainer = SlateSecondaryContainerDark,
    onSecondaryContainer = SlateOnSecondaryContainerDark,
    tertiary = MistTertiaryDark,
    tertiaryContainer = MistTertiaryContainerDark,
    background = SlateBackgroundDark,
    onBackground = InkOnSurfaceDark,
    surface = SlateSurfaceDark,
    onSurface = InkOnSurfaceDark,
    surfaceVariant = SlateSurfaceVariantDark,
    onSurfaceVariant = MutedInkDark,
    surfaceContainerLow = SlateSurfaceContainerLowDark,
    outline = SlateOutlineDark,
    outlineVariant = SlateOutlineVariantDark,
    error = ClayErrorDark
)

val PdfLabShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp)
)

object PdfLabSpacing {
    val ScreenHorizontal = 20.dp
    val SectionGap = 24.dp
    val ItemGap = 12.dp
    val CardPadding = 16.dp
}

@Composable
fun PdfLabTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    MaterialTheme(
        colorScheme = if (useDark) DarkColors else LightColors,
        typography = PdfLabTypography,
        shapes = PdfLabShapes,
        content = content
    )
}
