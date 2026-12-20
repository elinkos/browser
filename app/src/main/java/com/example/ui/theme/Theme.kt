package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

val CsciShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

enum class ThemeMode(val id: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromId(id: String?): ThemeMode = entries.find { it.id == id } ?: SYSTEM
    }
}

@Composable
fun CsciBrowserTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accent: ThemeAccent = ThemeAccent.JADE,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = when {
        accent == ThemeAccent.SYSTEM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme(
            primary = accent.darkPrimary,
            onPrimary = accent.darkOnPrimary,
            primaryContainer = accent.darkPrimaryContainer,
            onPrimaryContainer = accent.darkOnPrimaryContainer,
            secondary = Color(0xFF94A3B8),
            onSecondary = Color(0xFF0F172A),
            secondaryContainer = Color(0xFF1E293B),
            onSecondaryContainer = Color(0xFFE2E8F0),
            tertiary = accent.lightPrimaryContainer,
            background = CsciPalette.DarkBackground,
            onBackground = CsciPalette.DarkOnSurface,
            surface = CsciPalette.DarkSurface,
            onSurface = CsciPalette.DarkOnSurface,
            surfaceVariant = CsciPalette.DarkSurfaceContainerHigh,
            onSurfaceVariant = CsciPalette.DarkOnSurfaceVariant,
            surfaceContainerLowest = CsciPalette.DarkBackground,
            surfaceContainerLow = CsciPalette.DarkSurfaceContainerLow,
            surfaceContainer = CsciPalette.DarkSurfaceContainer,
            surfaceContainerHigh = CsciPalette.DarkSurfaceContainerHigh,
            surfaceContainerHighest = Color(0xFF323642),
            outline = CsciPalette.DarkOutline,
            outlineVariant = CsciPalette.DarkOutlineVariant,
            error = CsciPalette.ErrorDark,
            onError = Color(0xFF450A0A),
        )
        else -> lightColorScheme(
            primary = accent.lightPrimary,
            onPrimary = accent.lightOnPrimary,
            primaryContainer = accent.lightPrimaryContainer,
            onPrimaryContainer = accent.lightOnPrimaryContainer,
            secondary = Color(0xFF475569),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFE2E8F0),
            onSecondaryContainer = Color(0xFF0F172A),
            tertiary = accent.darkPrimaryContainer,
            background = CsciPalette.LightBackground,
            onBackground = CsciPalette.LightOnSurface,
            surface = CsciPalette.LightSurface,
            onSurface = CsciPalette.LightOnSurface,
            surfaceVariant = CsciPalette.LightSurfaceContainerHigh,
            onSurfaceVariant = CsciPalette.LightOnSurfaceVariant,
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = CsciPalette.LightSurfaceContainerLow,
            surfaceContainer = CsciPalette.LightSurfaceContainer,
            surfaceContainerHigh = CsciPalette.LightSurfaceContainerHigh,
            surfaceContainerHighest = Color(0xFFDADEE6),
            outline = CsciPalette.LightOutline,
            outlineVariant = CsciPalette.LightOutlineVariant,
            error = CsciPalette.ErrorLight,
            onError = Color.White,
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = CsciTypography,
        shapes = CsciShapes,
        content = content
    )
}
