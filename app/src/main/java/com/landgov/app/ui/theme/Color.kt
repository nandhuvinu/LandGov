package com.landgov.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.landgov.app.data.model.LandUseCategory

val CivicNavy = Color(0xFF0F2A4A)
val CivicNavyDark = Color(0xFF0A1D33)
val CivicNavyLight = Color(0xFF163A66)

val EmeraldGov = Color(0xFF1B7A4B)
val EmeraldBright = Color(0xFF10B981)
val EmeraldLight = Color(0xFFD1FAE5)
val EmeraldDarkBg = Color(0xFF064E3B)

val AmberGov = Color(0xFFD97706)
val AmberLight = Color(0xFFFEF3C7)
val AlertRed = Color(0xFFDC2626)
val AlertRedLight = Color(0xFFFEE2E2)
val SkyInfo = Color(0xFF0284C7)
val PurpleGov = Color(0xFF7C3AED)

val LightBackground = Color(0xFFF8FAFC)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFF1F5F9)
val LightOutline = Color(0xFFCBD5E1)
val LightOutlineSubtle = Color(0xFFE2E8F0)
val SlateTextPrimary = Color(0xFF0F172A)
val SlateTextSecondary = Color(0xFF475569)

val DarkBackground = Color(0xFF020617)
val DarkSurface = Color(0xFF0F172A)
val DarkSurfaceVariant = Color(0xFF1E293B)
val DarkOutline = Color(0xFF334155)
val DarkTextPrimary = Color(0xFFF8FAFC)
val DarkTextSecondary = Color(0xFF94A3B8)

val LandGovLightColorScheme = lightColorScheme(
    primary = CivicNavy,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE7F7),
    onPrimaryContainer = CivicNavyDark,
    secondary = EmeraldGov,
    onSecondary = Color.White,
    secondaryContainer = EmeraldLight,
    onSecondaryContainer = EmeraldDarkBg,
    tertiary = SkyInfo,
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = SlateTextPrimary,
    surface = LightSurface,
    onSurface = SlateTextPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = SlateTextSecondary,
    outline = LightOutline,
    outlineVariant = LightOutlineSubtle,
    error = AlertRed,
    onError = Color.White,
    errorContainer = AlertRedLight,
    onErrorContainer = Color(0xFF7F1D1D)
)

val LandGovDarkColorScheme = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = CivicNavyDark,
    primaryContainer = CivicNavyLight,
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = EmeraldBright,
    onSecondary = EmeraldDarkBg,
    secondaryContainer = EmeraldDarkBg,
    onSecondaryContainer = EmeraldLight,
    tertiary = Color(0xFF38BDF8),
    onTertiary = Color(0xFF082F49),
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkTextSecondary,
    outline = DarkOutline,
    outlineVariant = Color(0xFF1E293B),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

fun landUseColor(category: LandUseCategory): Color = when (category) {
    LandUseCategory.RESIDENTIAL -> Color(0xFF0EA5E9)
    LandUseCategory.AGRICULTURAL -> Color(0xFF16A34A)
    LandUseCategory.COMMERCIAL -> Color(0xFFF59E0B)
    LandUseCategory.INDUSTRIAL -> Color(0xFF8B5CF6)
    LandUseCategory.GOVERNMENT -> Color(0xFFDC2626)
}

fun landUseColorHex(category: LandUseCategory): String = when (category) {
    LandUseCategory.RESIDENTIAL -> "#0EA5E9"
    LandUseCategory.AGRICULTURAL -> "#16A34A"
    LandUseCategory.COMMERCIAL -> "#F59E0B"
    LandUseCategory.INDUSTRIAL -> "#8B5CF6"
    LandUseCategory.GOVERNMENT -> "#DC2626"
}
