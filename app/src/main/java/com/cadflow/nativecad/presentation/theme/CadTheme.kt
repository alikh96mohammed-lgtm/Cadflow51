package com.cadflow.nativecad.presentation.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import com.cadflow.nativecad.domain.model.AppFontStyle
import com.cadflow.nativecad.domain.model.AppLanguage

private val ObsidianFuturisticColors = darkColorScheme(
    primary = Color(0xFF38BDF8),          // Electric Cyan
    onPrimary = Color(0xFF04131E),
    primaryContainer = Color(0xFF0C2D42),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = Color(0xFF34D399),        // Neon Mint
    onSecondary = Color(0xFF032219),
    secondaryContainer = Color(0xFF0A2E23),
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = Color(0xFFA78BFA),         // Soft Futuristic Violet
    onTertiary = Color(0xFF1A0F36),
    background = Color(0xFF05080F),       // Deep Obsidian Canvas
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF0C121E),          // Frosted Glass Dark
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF141D2E),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF24324B),
    error = Color(0xFFFB7185)
)

private val FieldSunlightColors = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF075985),
    secondary = Color(0xFF059669),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD1FAE5),
    onSecondaryContainer = Color(0xFF065F46),
    tertiary = Color(0xFF7C3AED),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    error = Color(0xFFE11D48)
)

@Composable
fun CadFlowNativeTheme(
    sunlightMode: Boolean = false,
    language: AppLanguage = AppLanguage.EN,
    fontStyle: AppFontStyle = AppFontStyle.GEOMETRIC,
    content: @Composable () -> Unit
) {
    val family = when (fontStyle) {
        AppFontStyle.GEOMETRIC -> FontFamily.SansSerif
        AppFontStyle.TECHNICAL -> FontFamily.Monospace
        AppFontStyle.EDITORIAL -> FontFamily.Serif
    }
    val base = Typography()
    val customTypo = Typography(
        displayLarge = base.displayLarge.copy(fontFamily = family),
        headlineMedium = base.headlineMedium.copy(fontFamily = family),
        titleLarge = base.titleLarge.copy(fontFamily = family),
        titleMedium = base.titleMedium.copy(fontFamily = family),
        titleSmall = base.titleSmall.copy(fontFamily = family),
        bodyLarge = base.bodyLarge.copy(fontFamily = family),
        bodyMedium = base.bodyMedium.copy(fontFamily = family),
        bodySmall = base.bodySmall.copy(fontFamily = family),
        labelLarge = base.labelLarge.copy(fontFamily = family),
        labelMedium = base.labelMedium.copy(fontFamily = family),
        labelSmall = base.labelSmall.copy(fontFamily = family)
    )
    val dir = if (language == AppLanguage.AR) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides dir) {
        MaterialTheme(
            colorScheme = if (sunlightMode) FieldSunlightColors else ObsidianFuturisticColors,
            typography = customTypo,
            content = content
        )
    }
}
