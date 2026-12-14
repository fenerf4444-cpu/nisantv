package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

import com.example.data.UiDesignStyle

@Immutable
data class NeumorphicPalette(
    val isDark: Boolean,
    val isIndustrial: Boolean = false,
    val base: Color,
    val surface: Color,
    val raised: Color,
    val pressed: Color,
    val lightShadow: Color,
    val darkShadow: Color,
    val bevelHighlight: Color,
    val bevelShade: Color,
    val metalTop: Color,
    val metalMid: Color,
    val metalBottom: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val accentSuccess: Color,
    val accentDanger: Color,
    val badgeBg: Color,
    val badgeText: Color,
    val focusRingPrimary: Color,
    val focusRingSecondary: Color,
    val focusTintOverlay: Color,
    val glassFillTop: Color,
    val glassFillBottom: Color,
    val glassRimTop: Color,
    val glassRimBottom: Color,
    val glassSheen: Color,
    val ambientOrbPrimary: Color,
    val ambientOrbSecondary: Color
)

private val DarkNeumorphicPalette = NeumorphicPalette(
    isDark = true,
    isIndustrial = false,
    base = DarkNeumorphicBase,
    surface = DarkNeumorphicSurface,
    raised = DarkNeumorphicRaised,
    pressed = DarkNeumorphicPressed,
    lightShadow = DarkLightShadow,
    darkShadow = DarkDeepShadow,
    bevelHighlight = DarkBevelHighlight,
    bevelShade = DarkBevelShade,
    metalTop = BrushedMetalTop,
    metalMid = BrushedMetalMid,
    metalBottom = BrushedMetalBottom,
    accentPrimary = Color(0xFF38BDF8),
    accentSecondary = SignalGold,
    accentSuccess = SignalGreen,
    accentDanger = RoseLive,
    badgeBg = Color(0xCC0D1626),
    badgeText = Color(0xFF7DD3FC),
    focusRingPrimary = Color(0xFF38E8FF),
    focusRingSecondary = SignalGold,
    focusTintOverlay = Color(0x2438BDF8),
    glassFillTop = DarkGlassTop,
    glassFillBottom = DarkGlassBottom,
    glassRimTop = DarkGlassRimTop,
    glassRimBottom = DarkGlassRimBottom,
    glassSheen = DarkGlassSheen,
    ambientOrbPrimary = DarkAmbientOrbPrimary,
    ambientOrbSecondary = DarkAmbientOrbSecondary
)

private val LightNeumorphicPalette = NeumorphicPalette(
    isDark = false,
    isIndustrial = false,
    base = LightNeumorphicBase,
    surface = LightNeumorphicSurface,
    raised = LightNeumorphicRaised,
    pressed = LightNeumorphicPressed,
    lightShadow = LightHighlightShadow,
    darkShadow = LightDeepShadow,
    bevelHighlight = LightBevelHighlight,
    bevelShade = LightBevelShade,
    metalTop = Color(0xFFE2E8F0),
    metalMid = Color(0xFFCBD5E1),
    metalBottom = Color(0xFF94A3B8),
    accentPrimary = DeepSapphire,
    accentSecondary = DeepAmber,
    accentSuccess = DeepEmerald,
    accentDanger = DeepRose,
    badgeBg = Color(0xE00F172A),
    badgeText = Color(0xFFF8FAFC),
    focusRingPrimary = Color(0xFFC2410C),
    focusRingSecondary = DeepSapphire,
    focusTintOverlay = Color(0x1E075985),
    glassFillTop = LightGlassTop,
    glassFillBottom = LightGlassBottom,
    glassRimTop = LightGlassRimTop,
    glassRimBottom = LightGlassRimBottom,
    glassSheen = LightGlassSheen,
    ambientOrbPrimary = LightAmbientOrbPrimary,
    ambientOrbSecondary = LightAmbientOrbSecondary
)

private val DarkIndustrialPalette = NeumorphicPalette(
    isDark = true,
    isIndustrial = true,
    base = IndustrialDarkBase,
    surface = IndustrialDarkSurface,
    raised = IndustrialDarkRaised,
    pressed = IndustrialDarkPressed,
    lightShadow = IndustrialDarkBevel,
    darkShadow = IndustrialDarkShadow,
    bevelHighlight = Color(0x47FFFFFF),
    bevelShade = Color(0x99000000),
    metalTop = Color(0xFF3E434E),
    metalMid = Color(0xFF282B33),
    metalBottom = Color(0xFF14161A),
    accentPrimary = IndustrialOrangeBright,
    accentSecondary = IndustrialMustard,
    accentSuccess = IndustrialGreenBright,
    accentDanger = IndustrialRed,
    badgeBg = Color(0xFF111317),
    badgeText = Color(0xFFF4F4F5),
    focusRingPrimary = IndustrialOrangeBright,
    focusRingSecondary = IndustrialMustard,
    focusTintOverlay = Color(0x2EFF5E1A),
    glassFillTop = Color(0xFF2B2F39),
    glassFillBottom = Color(0xFF1D2027),
    glassRimTop = Color(0xFF525866),
    glassRimBottom = IndustrialDarkRimBottom,
    glassSheen = Color(0x14FFFFFF),
    ambientOrbPrimary = Color(0x1AFF5E1A),
    ambientOrbSecondary = Color(0x14FACC15)
)

private val LightIndustrialPalette = NeumorphicPalette(
    isDark = false,
    isIndustrial = true,
    base = IndustrialLightBase,
    surface = IndustrialLightSurface,
    raised = IndustrialLightRaised,
    pressed = IndustrialLightPressed,
    lightShadow = IndustrialLightBevel,
    darkShadow = IndustrialLightShadow,
    bevelHighlight = Color(0xFFFFFFFF),
    bevelShade = Color(0x664A453B),
    metalTop = Color(0xFFE5E1D8),
    metalMid = Color(0xFFCFC9BC),
    metalBottom = Color(0xFF9C9688),
    accentPrimary = IndustrialOrange,
    accentSecondary = IndustrialCobalt,
    accentSuccess = IndustrialGreen,
    accentDanger = IndustrialRed,
    badgeBg = Color(0xFF18181B),
    badgeText = Color(0xFFF6F4EE),
    focusRingPrimary = IndustrialOrange,
    focusRingSecondary = IndustrialCobalt,
    focusTintOverlay = Color(0x22FF5200),
    glassFillTop = Color(0xFFFAF8F3),
    glassFillBottom = Color(0xFFEAE5DA),
    glassRimTop = Color(0xFFFFFFFF),
    glassRimBottom = IndustrialLightRimBottom,
    glassSheen = Color(0x26FFFFFF),
    ambientOrbPrimary = Color(0x16FF5200),
    ambientOrbSecondary = Color(0x121D4ED8)
)

val LocalNeumorphicPalette = staticCompositionLocalOf { DarkNeumorphicPalette }

private val DarkColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = Color.Black,
    secondary = LavenderViolet,
    onSecondary = TextWhitePrimary,
    tertiary = RoseLive,
    background = DarkNeumorphicBase,
    onBackground = TextWhitePrimary,
    surface = Color(0xFF101829),
    onSurface = TextWhitePrimary,
    surfaceVariant = Color(0xFF18243A),
    onSurfaceVariant = TextMutedSecondary,
    outline = DarkBorderHighlight,
    outlineVariant = Color(0xFF2D3A4F),
    error = Color(0xFFEF4444),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = DeepSapphire,
    onPrimary = Color.White,
    secondary = DeepViolet,
    onSecondary = Color.White,
    tertiary = DeepRose,
    background = LightNeumorphicBase,
    onBackground = Color(0xFF090D16),
    surface = Color(0xFFF4F8FD),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFDCE6F2),
    onSurfaceVariant = Color(0xFF1E293B),
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFF94A3B8),
    error = DeepRose,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

private val DarkIndustrialColorScheme = darkColorScheme(
    primary = IndustrialOrangeBright,
    onPrimary = Color(0xFF090A0C),
    secondary = IndustrialMustard,
    onSecondary = Color(0xFF111215),
    tertiary = IndustrialGreenBright,
    background = IndustrialDarkBase,
    onBackground = Color(0xFFF4F4F5),
    surface = IndustrialDarkSurface,
    onSurface = Color(0xFFF4F4F5),
    surfaceVariant = IndustrialDarkRaised,
    onSurfaceVariant = Color(0xFFA1A7B3),
    outline = IndustrialDarkBevel,
    outlineVariant = Color(0xFF323642),
    error = IndustrialRed,
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color.White
)

private val LightIndustrialColorScheme = lightColorScheme(
    primary = IndustrialOrange,
    onPrimary = Color.White,
    secondary = IndustrialCobalt,
    onSecondary = Color.White,
    tertiary = IndustrialGreen,
    background = IndustrialLightBase,
    onBackground = Color(0xFF18181B),
    surface = IndustrialLightSurface,
    onSurface = Color(0xFF18181B),
    surfaceVariant = IndustrialLightPressed,
    onSurfaceVariant = Color(0xFF47433B),
    outline = Color(0xFF9C9688),
    outlineVariant = Color(0xFFC8C2B5),
    error = IndustrialRed,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    designStyle: UiDesignStyle = UiDesignStyle.LIQUID_GLASS,
    content: @Composable () -> Unit,
) {
    val (colorScheme, neumorphicPalette) = when (designStyle) {
        UiDesignStyle.TACTILE_INDUSTRIAL -> {
            if (darkTheme) DarkIndustrialColorScheme to DarkIndustrialPalette
            else LightIndustrialColorScheme to LightIndustrialPalette
        }
        UiDesignStyle.LIQUID_GLASS -> {
            if (darkTheme) DarkColorScheme to DarkNeumorphicPalette
            else LightColorScheme to LightNeumorphicPalette
        }
    }

    CompositionLocalProvider(LocalNeumorphicPalette provides neumorphicPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
