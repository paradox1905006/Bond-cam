package com.dparadox.bondcam.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.dparadox.bondcam.core.model.ThemeMode

/**
 * Light, Dark, AMOLED black and System modes. Material You dynamic color is used on Android 12+
 * when enabled; otherwise the BondCam fallback palette applies. AMOLED forces true-black surfaces
 * on top of whichever dark scheme is active.
 */
@Composable
fun BondCamTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val base: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> BondDarkColors
        else -> BondLightColors
    }
    val scheme = if (dark && themeMode == ThemeMode.AMOLED) base.toAmoled() else base

    MaterialTheme(
        colorScheme = scheme,
        typography = BondTypography,
        shapes = BondShapes,
        content = content,
    )
}

private fun ColorScheme.toAmoled(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF050505),
    surfaceContainer = Color(0xFF0A0A0A),
    surfaceContainerHigh = Color(0xFF111111),
    surfaceContainerHighest = Color(0xFF181818),
)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun variable(res: Int, w: Int) =
    Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

/** Prototype display face: Sora for headings and big numbers. */
val SoraFamily = FontFamily(
    variable(R.font.sora, 500), variable(R.font.sora, 600), variable(R.font.sora, 700), variable(R.font.sora, 800),
)

/** Prototype body face: DM Sans for everything readable. */
val DmSansFamily = FontFamily(
    variable(R.font.dmsans, 400), variable(R.font.dmsans, 500), variable(R.font.dmsans, 600), variable(R.font.dmsans, 700),
)

/** Prototype mono face: timers, timestamps and durations. */
val MonoFamily = FontFamily(variable(R.font.jbmono, 400), variable(R.font.jbmono, 600))

private val base = Typography()

/** Sora headings, DM Sans body, matching the HTML prototype. */
internal val BondTypography = Typography(
    displayLarge = base.displayLarge.copy(fontFamily = SoraFamily, fontWeight = FontWeight.ExtraBold),
    displayMedium = base.displayMedium.copy(fontFamily = SoraFamily, fontWeight = FontWeight.ExtraBold),
    displaySmall = base.displaySmall.copy(fontFamily = SoraFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    headlineLarge = base.headlineLarge.copy(fontFamily = SoraFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp),
    headlineMedium = base.headlineMedium.copy(fontFamily = SoraFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    headlineSmall = base.headlineSmall.copy(fontFamily = SoraFamily, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleLarge = base.titleLarge.copy(fontFamily = SoraFamily, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleMedium = base.titleMedium.copy(fontFamily = SoraFamily, fontWeight = FontWeight.Bold),
    titleSmall = base.titleSmall.copy(fontFamily = SoraFamily, fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(fontFamily = DmSansFamily, lineHeight = 24.sp),
    bodyMedium = base.bodyMedium.copy(fontFamily = DmSansFamily, lineHeight = 21.sp),
    bodySmall = base.bodySmall.copy(fontFamily = DmSansFamily),
    labelLarge = base.labelLarge.copy(fontFamily = DmSansFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    labelMedium = base.labelMedium.copy(fontFamily = DmSansFamily, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontFamily = SoraFamily, fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp),
)

/** Soft, generous corners: chips 10dp, buttons/fields 14dp, cards 22dp, sheets 28dp. */
internal val BondShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)
