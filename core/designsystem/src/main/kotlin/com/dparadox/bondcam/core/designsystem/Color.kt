package com.dparadox.bondcam.core.designsystem

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * BondCam "Obsidian Signal" palette, matched to the BondCam HTML prototype: deep ink surfaces with an electric-cyan signal accent and a warm amber
 * tertiary. Used when Material You is off or unavailable.
 */
internal val BondDarkColors = darkColorScheme(
    primary = Color(0xFF3DD8EE),
    onPrimary = Color(0xFF00313A),
    primaryContainer = Color(0xFF0B3B45),
    onPrimaryContainer = Color(0xFF9DEEFA),
    secondary = Color(0xFFA3ACB8),
    onSecondary = Color(0xFF151C25),
    secondaryContainer = Color(0xFF222A34),
    onSecondaryContainer = Color(0xFFE4E9F0),
    tertiary = Color(0xFFF5BE4A),
    onTertiary = Color(0xFF3B2700),
    tertiaryContainer = Color(0xFF3A2C10),
    onTertiaryContainer = Color(0xFFFFDE9E),
    background = Color(0xFF0A1017),
    onBackground = Color(0xFFEFF3F8),
    surface = Color(0xFF0A1017),
    onSurface = Color(0xFFEFF3F8),
    surfaceVariant = Color(0xFF222A34),
    onSurfaceVariant = Color(0xFFA3ACB8),
    surfaceContainerLowest = Color(0xFF060A0F),
    surfaceContainerLow = Color(0xFF111821),
    surfaceContainer = Color(0xFF161D26),
    surfaceContainerHigh = Color(0xFF1B232D),
    surfaceContainerHighest = Color(0xFF242D38),
    outline = Color(0xFF3A4452),
    outlineVariant = Color(0x17FFFFFF),
    error = Color(0xFFFF5D6E),
    onError = Color(0xFF4A0010),
    errorContainer = Color(0xFF3A1520),
    onErrorContainer = Color(0xFFFFD9DC),
)

internal val BondLightColors = lightColorScheme(
    primary = Color(0xFF00757C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC6F4F5),
    onPrimaryContainer = Color(0xFF002022),
    secondary = Color(0xFF475A7E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0E8FA),
    onSecondaryContainer = Color(0xFF111C33),
    tertiary = Color(0xFF8C5A00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE6C2),
    onTertiaryContainer = Color(0xFF2C1A00),
    background = Color(0xFFF5F7FB),
    onBackground = Color(0xFF0F1520),
    surface = Color(0xFFF5F7FB),
    onSurface = Color(0xFF0F1520),
    surfaceVariant = Color(0xFFE3E8F0),
    onSurfaceVariant = Color(0xFF4A5466),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEEF2F8),
    surfaceContainerHigh = Color(0xFFE8EDF5),
    surfaceContainerHighest = Color(0xFFE1E7F0),
    outline = Color(0xFF7A8496),
    outlineVariant = Color(0xFFD5DCE6),
    error = Color(0xFFC4262E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE3E1),
    onErrorContainer = Color(0xFF410006),
)

/** Status colours that stay meaningful under any scheme (live recording, healthy, warning). */
object BondStatusColors {
    val Live = Color(0xFFFF4D5E)
    val Healthy = Color(0xFF34D399)
    val Warning = Color(0xFFF5BE4A)
    val Idle = Color(0xFF8A94A6)
    /** Live-recording hero card gradient (prototype: hot pink to deep crimson). */
    val LiveGradientStart = Color(0xFFF0195C)
    val LiveGradientEnd = Color(0xFF9E1248)
    /** Tinted chip fills used for Uploaded / Kept / Reconnecting status pills. */
    val HealthyContainer = Color(0xFF12352B)
    val WarningContainer = Color(0xFF3A2C10)
    val LiveContainer = Color(0xFF3D1220)
    val BadgeRed = Color(0xFFFF4D5E)
}
