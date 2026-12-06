package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.musicspeed.domain.model.AccentPalette
import com.example.musicspeed.domain.model.ThemeMode

private val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun MusicSpeedTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accentPalette: AccentPalette = AccentPalette.CYAN,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val primaryColor = when (accentPalette) {
        AccentPalette.CYAN -> if (isDark) AccentCyan else AccentCyanDark
        AccentPalette.VIOLET -> if (isDark) AccentViolet else AccentVioletDark
        AccentPalette.AMBER -> if (isDark) AccentAmber else AccentAmberDark
        AccentPalette.EMERALD -> if (isDark) AccentEmerald else AccentEmeraldDark
        AccentPalette.ROSE -> if (isDark) AccentRose else AccentRoseDark
    }

    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = primaryColor,
            onPrimary = Color(0xFF04101A),
            primaryContainer = primaryColor.copy(alpha = 0.16f),
            onPrimaryContainer = primaryColor,
            secondary = AccentViolet,
            onSecondary = Color.White,
            secondaryContainer = AccentViolet.copy(alpha = 0.18f),
            onSecondaryContainer = AccentViolet,
            tertiary = AccentEmerald,
            background = StudioDarkBg,
            onBackground = StudioDarkOnBg,
            surface = StudioDarkSurface,
            onSurface = StudioDarkOnBg,
            surfaceVariant = StudioDarkSurfaceVariant,
            onSurfaceVariant = StudioDarkOnSurfaceVariant,
            outline = StudioDarkOutline,
            error = SemanticError
        )
    } else {
        lightColorScheme(
            primary = primaryColor,
            onPrimary = Color.White,
            primaryContainer = primaryColor.copy(alpha = 0.14f),
            onPrimaryContainer = primaryColor,
            secondary = AccentVioletDark,
            onSecondary = Color.White,
            secondaryContainer = AccentViolet.copy(alpha = 0.12f),
            onSecondaryContainer = AccentVioletDark,
            tertiary = AccentEmeraldDark,
            background = StudioLightBg,
            onBackground = StudioLightOnBg,
            surface = StudioLightSurface,
            onSurface = StudioLightOnBg,
            surfaceVariant = StudioLightSurfaceVariant,
            onSurfaceVariant = StudioLightOnSurfaceVariant,
            outline = StudioLightOutline,
            error = SemanticError
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = StudioTypography,
        shapes = StudioShapes,
        content = content
    )
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MusicSpeedTheme(
        themeMode = if (darkTheme) ThemeMode.DARK else ThemeMode.LIGHT,
        content = content
    )
}
