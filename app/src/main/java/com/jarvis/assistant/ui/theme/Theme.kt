package com.jarvis.assistant.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Immutable
data class JarvisPalette(
    val background: Color,
    val foreground: Color,
    val secondary: Color,
    val hairline: Color,
    val isDark: Boolean
)

val LocalJarvisPalette = staticCompositionLocalOf {
    JarvisPalette(
        background = JarvisColors.Black,
        foreground = JarvisColors.White,
        secondary = JarvisColors.SecondaryGray,
        hairline = JarvisColors.HairlineDark,
        isDark = true
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = JarvisColors.White,
    onPrimary = CrystalObsidianBase,
    background = CrystalObsidianBase,
    onBackground = JarvisColors.White,
    surface = CrystalObsidianBase,
    onSurface = JarvisColors.White,
    surfaceVariant = CrystalObsidianBase,
    onSurfaceVariant = JarvisColors.SecondaryGray,
    outline = JarvisColors.HairlineDark,
    outlineVariant = JarvisColors.HairlineDark
)

private val LightColorScheme = lightColorScheme(
    primary = JarvisColors.Black,
    onPrimary = JarvisColors.White,
    background = JarvisColors.White,
    onBackground = JarvisColors.Black,
    surface = JarvisColors.White,
    onSurface = JarvisColors.Black,
    surfaceVariant = JarvisColors.White,
    onSurfaceVariant = JarvisColors.SecondaryGray,
    outline = JarvisColors.HairlineLight,
    outlineVariant = JarvisColors.HairlineLight
)

@Composable
fun JarvisTheme(
    darkTheme: Boolean,
    liquidGlassEnabled: Boolean = true,
    liquidGlassIntensity: Float = 0.70f,
    hapticFeedbackEnabled: Boolean = true,
    glassClarityBlurDp: Float = 0f,
    elasticBounceEnabled: Boolean = true,
    sfxMuted: Boolean = false,
    personaAccentsEnabled: Boolean = true,
    glassDockConfig: GlassDockConfig = GlassDockConfig(),
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) {
        JarvisPalette(
            background = CrystalObsidianBase,
            foreground = JarvisColors.White,
            secondary = JarvisColors.SecondaryGray,
            hairline = JarvisColors.HairlineDark,
            isDark = true
        )
    } else {
        JarvisPalette(
            background = JarvisColors.White,
            foreground = JarvisColors.Black,
            secondary = JarvisColors.SecondaryGray,
            hairline = JarvisColors.HairlineLight,
            isDark = false
        )
    }

    val view = LocalView.current
    val haptics = androidx.compose.runtime.remember(view, hapticFeedbackEnabled) {
        JarvisHaptics.from(view.context, view, hapticFeedbackEnabled)
    }
    val glassConfig = androidx.compose.runtime.remember(liquidGlassEnabled, liquidGlassIntensity) {
        LiquidGlassConfig(enabled = liquidGlassEnabled, intensity = liquidGlassIntensity)
    }
    val crystalConfig = androidx.compose.runtime.remember(
        liquidGlassEnabled,
        glassClarityBlurDp,
        elasticBounceEnabled,
        sfxMuted,
        personaAccentsEnabled
    ) {
        CrystalGlassConfig(
            enabled = liquidGlassEnabled,
            clarityBlurDp = glassClarityBlurDp,
            elasticBounceEnabled = elasticBounceEnabled,
            sfxMuted = sfxMuted,
            personaAccentsEnabled = personaAccentsEnabled
        )
    }

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = palette.background.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = palette.background.toArgb()
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(
        LocalJarvisPalette provides palette,
        LocalLiquidGlass provides glassConfig,
        LocalCrystalGlass provides crystalConfig,
        LocalJarvisGlassTheme provides glassDockConfig,
        LocalJarvisHaptics provides haptics
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            typography = JarvisTypography,
            content = content
        )
    }
}
