package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorPaletteSurfaceHighDark = androidx.compose.ui.graphics.Color(0xFF2D2823)
private val ColorPaletteSurfaceHighLight = androidx.compose.ui.graphics.Color(0xFFEBE4D9)

private val DarkColorScheme = darkColorScheme(
    primary = CopperPrimary,
    onPrimary = CopperOnPrimary,
    primaryContainer = CopperContainer,
    onPrimaryContainer = CopperOnContainer,
    secondary = SageSecondary,
    onSecondary = SageOnSecondary,
    secondaryContainer = SageContainer,
    onSecondaryContainer = SageOnContainer,
    background = DeskBackground,
    onBackground = LinenPrimary,
    surface = DeskSurface,
    onSurface = LinenPrimary,
    surfaceVariant = DeskSurfaceElevated,
    onSurfaceVariant = LinenSecondary,
    surfaceContainerLowest = DeskBackground,
    surfaceContainerLow = DeskSurface,
    surfaceContainer = DeskSurfaceElevated,
    surfaceContainerHigh = ColorPaletteSurfaceHighDark,
    outline = DeskOutlineStrong,
    outlineVariant = DeskOutline,
    error = ErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = ErrorDark,
)

private val LightColorScheme = lightColorScheme(
    primary = AmberPrimary,
    onPrimary = PaperSurface,
    primaryContainer = AmberContainer,
    onPrimaryContainer = AmberOnContainer,
    secondary = TealSecondary,
    onSecondary = PaperSurface,
    secondaryContainer = TealContainer,
    onSecondaryContainer = TealOnContainer,
    background = PaperBackground,
    onBackground = InkPrimary,
    surface = PaperSurface,
    onSurface = InkPrimary,
    surfaceVariant = PaperSurfaceMuted,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = PaperSurface,
    surfaceContainerLow = PaperBackground,
    surfaceContainer = PaperSurfaceMuted,
    surfaceContainerHigh = ColorPaletteSurfaceHighLight,
    outline = PaperOutlineStrong,
    outlineVariant = PaperOutline,
    error = ErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = ErrorLight,
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun StoryPleTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = AppShapes,
        content = content,
    )
}
