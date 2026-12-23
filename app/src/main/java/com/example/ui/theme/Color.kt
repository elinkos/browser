package com.example.ui.theme

import androidx.compose.ui.graphics.Color

enum class ThemeAccent(
    val id: String,
    val labelZh: String,
    val labelEn: String,
    val lightPrimary: Color,
    val lightOnPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightOnPrimaryContainer: Color,
    val darkPrimary: Color,
    val darkOnPrimary: Color,
    val darkPrimaryContainer: Color,
    val darkOnPrimaryContainer: Color,
) {
    JADE(
        id = "jade",
        labelZh = "青碧（默认）",
        labelEn = "Jade (Default)",
        lightPrimary = Color(0xFF0F766E),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFCCFBF1),
        lightOnPrimaryContainer = Color(0xFF042F2E),
        darkPrimary = Color(0xFF5EEAD4),
        darkOnPrimary = Color(0xFF042F2E),
        darkPrimaryContainer = Color(0xFF115E59),
        darkOnPrimaryContainer = Color(0xFFCCFBF1),
    ),
    INDIGO(
        id = "indigo",
        labelZh = "靛紫",
        labelEn = "Indigo",
        lightPrimary = Color(0xFF6D28D9),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFEDE9FE),
        lightOnPrimaryContainer = Color(0xFF2E1065),
        darkPrimary = Color(0xFFC4B5FD),
        darkOnPrimary = Color(0xFF2E1065),
        darkPrimaryContainer = Color(0xFF4C1D95),
        darkOnPrimaryContainer = Color(0xFFEDE9FE),
    ),
    AMBER(
        id = "amber",
        labelZh = "琥珀",
        labelEn = "Amber",
        lightPrimary = Color(0xFFB45309),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFFEF3C7),
        lightOnPrimaryContainer = Color(0xFF451A03),
        darkPrimary = Color(0xFFFCD34D),
        darkOnPrimary = Color(0xFF451A03),
        darkPrimaryContainer = Color(0xFF78350F),
        darkOnPrimaryContainer = Color(0xFFFEF3C7),
    ),
    FOREST(
        id = "forest",
        labelZh = "森绿",
        labelEn = "Forest",
        lightPrimary = Color(0xFF166534),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFDCFCE7),
        lightOnPrimaryContainer = Color(0xFF052E16),
        darkPrimary = Color(0xFF86EFAC),
        darkOnPrimary = Color(0xFF052E16),
        darkPrimaryContainer = Color(0xFF14532D),
        darkOnPrimaryContainer = Color(0xFFDCFCE7),
    ),
    MAGENTA(
        id = "magenta",
        labelZh = "品红",
        labelEn = "Magenta",
        lightPrimary = Color(0xFFBE185D),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFFCE7F3),
        lightOnPrimaryContainer = Color(0xFF500724),
        darkPrimary = Color(0xFFF9A8D4),
        darkOnPrimary = Color(0xFF500724),
        darkPrimaryContainer = Color(0xFF831843),
        darkOnPrimaryContainer = Color(0xFFFCE7F3),
    ),
    INK(
        id = "ink",
        labelZh = "水墨",
        labelEn = "Ink",
        lightPrimary = Color(0xFF3F3F46),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFE4E4E7),
        lightOnPrimaryContainer = Color(0xFF18181B),
        darkPrimary = Color(0xFFD4D4D8),
        darkOnPrimary = Color(0xFF18181B),
        darkPrimaryContainer = Color(0xFF52525B),
        darkOnPrimaryContainer = Color(0xFFF4F4F5),
    ),
    SYSTEM(
        id = "system",
        labelZh = "跟随系统",
        labelEn = "System Dynamic",
        lightPrimary = Color(0xFF0F766E),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFCCFBF1),
        lightOnPrimaryContainer = Color(0xFF042F2E),
        darkPrimary = Color(0xFF5EEAD4),
        darkOnPrimary = Color(0xFF042F2E),
        darkPrimaryContainer = Color(0xFF115E59),
        darkOnPrimaryContainer = Color(0xFFCCFBF1),
    );

    companion object {
        fun fromId(id: String?): ThemeAccent = entries.find { it.id == id } ?: JADE
    }
}

object CsciPalette {
    val LightBackground = Color(0xFFFAFAFC)
    val LightSurface = Color(0xFFFBF8FF)
    val LightSurfaceContainerLow = Color(0xFFF4F5F7)
    val LightSurfaceContainer = Color(0xFFECEEF2)
    val LightSurfaceContainerHigh = Color(0xFFE4E7EC)
    val LightOnSurface = Color(0xFF1A1B20)
    val LightOnSurfaceVariant = Color(0xFF525866)
    val LightOutline = Color(0xFF647082)
    val LightOutlineVariant = Color(0xFFBDC5D1)

    val DarkBackground = Color(0xFF0E1014)
    val DarkSurface = Color(0xFF12141A)
    val DarkSurfaceContainerLow = Color(0xFF181B22)
    val DarkSurfaceContainer = Color(0xFF1F232C)
    val DarkSurfaceContainerHigh = Color(0xFF2B303C)
    val DarkOnSurface = Color(0xFFE7E9F0)
    val DarkOnSurfaceVariant = Color(0xFFA4ACC0)
    val DarkOutline = Color(0xFF8C95A8)
    val DarkOutlineVariant = Color(0xFF3E4454)

    val ErrorLight = Color(0xFFDC2626)
    val ErrorDark = Color(0xFFF87171)
    val IncognitoAccent = Color(0xFF8B5CF6)
    val IncognitoSurface = Color(0xFF1E1B2E)
}
