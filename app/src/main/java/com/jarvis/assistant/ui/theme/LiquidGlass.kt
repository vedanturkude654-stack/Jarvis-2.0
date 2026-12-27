package com.jarvis.assistant.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Immutable
data class LiquidGlassConfig(
    val enabled: Boolean = true,
    val intensity: Float = 0.70f
)

val LocalLiquidGlass = staticCompositionLocalOf { LiquidGlassConfig() }

/**
 * Applies a layered Liquid Glass surface (frosted translucent fill + specular diagonal sheen
 * + luminous bevel edge highlight) when enabled, or falls back cleanly to a flat monochrome border.
 */
fun Modifier.liquidGlassSurface(
    shape: Shape,
    accent: Color = Color.Unspecified,
    emphasized: Boolean = false,
    borderWidth: Dp = 1.dp
): Modifier = composed {
    val palette = LocalJarvisPalette.current
    val glass = LocalLiquidGlass.current
    if (!glass.enabled) {
        return@composed this
            .clip(shape)
            .background(
                if (emphasized) palette.foreground.copy(alpha = if (palette.isDark) 0.12f else 0.08f)
                else palette.background.copy(alpha = 0.96f),
                shape
            )
            .border(borderWidth, if (emphasized) palette.foreground else palette.hairline, shape)
    }

    val k = glass.intensity.coerceIn(0.25f, 1.0f)
    val tintColor = if (accent != Color.Unspecified) accent else if (palette.isDark) Color(0xFF93C5FD) else Color(0xFF334155)

    val fillBrush = if (palette.isDark) {
        val topAlpha = (if (emphasized) 0.24f else 0.14f) * k + 0.04f
        val midAlpha = (if (emphasized) 0.13f else 0.07f) * k + 0.02f
        val botAlpha = (if (emphasized) 0.18f else 0.10f) * k + 0.03f
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = topAlpha),
                tintColor.copy(alpha = midAlpha),
                Color.White.copy(alpha = botAlpha * 0.55f)
            )
        )
    } else {
        val topAlpha = (if (emphasized) 0.90f else 0.78f)
        val botAlpha = (if (emphasized) 0.72f else 0.56f) * (0.65f + 0.35f * k)
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = topAlpha),
                tintColor.copy(alpha = 0.08f * k),
                Color.White.copy(alpha = botAlpha)
            )
        )
    }

    val strokeBrush = if (palette.isDark) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (if (emphasized) 0.62f else 0.42f) * k + 0.10f),
                tintColor.copy(alpha = 0.22f * k + 0.06f),
                Color.White.copy(alpha = 0.14f * k + 0.04f),
                Color.White.copy(alpha = 0.30f * k + 0.06f)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.95f),
                tintColor.copy(alpha = 0.28f * k),
                Color.Black.copy(alpha = 0.12f * k),
                Color.White.copy(alpha = 0.65f)
            )
        )
    }

    this
        .clip(shape)
        .background(fillBrush, shape)
        .border(borderWidth, strokeBrush, shape)
}

/**
 * Soft drifting ambient refraction orbs drawn behind Liquid Glass panels so frosted translucency
 * feels genuinely dimensional on both dark and light themes.
 */
@Composable
fun LiquidGlassBackdrop(
    baseBackground: Color,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val glass = LocalLiquidGlass.current
    if (!glass.enabled) {
        Canvas(modifier = modifier.fillMaxSize()) {
            drawRect(color = baseBackground)
        }
        return
    }

    val k = glass.intensity.coerceIn(0.25f, 1.0f)
    val transition = rememberInfiniteTransition(label = "liquid_glass_bg")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "glass_phase"
    )

    val primaryGlow = if (accentColor != Color.Unspecified) accentColor else Color(0xFF38BDF8)
    val secondaryGlow = if (palette.isDark) Color(0xFF818CF8) else Color(0xFF7DD3FC)
    val tertiaryGlow = if (palette.isDark) Color(0xFF0EA5E9) else Color(0xFFC4B5FD)

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = baseBackground)
        val w = size.width
        val h = size.height
        val baseRadius = maxOf(w, h) * 0.48f

        val c1 = Offset(
            x = w * (0.28f + 0.14f * cos(phase)),
            y = h * (0.24f + 0.08f * sin(phase))
        )
        val c2 = Offset(
            x = w * (0.76f + 0.12f * sin(phase + 1.4f)),
            y = h * (0.72f + 0.08f * cos(phase + 1.1f))
        )
        val c3 = Offset(
            x = w * (0.50f + 0.16f * cos(phase + 2.8f)),
            y = h * (0.50f + 0.10f * sin(phase + 2.2f))
        )

        val alphaPrimary = (if (palette.isDark) 0.17f else 0.18f) * k
        val alphaSecondary = (if (palette.isDark) 0.14f else 0.16f) * k
        val alphaTertiary = (if (palette.isDark) 0.09f else 0.12f) * k

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryGlow.copy(alpha = alphaPrimary), Color.Transparent),
                center = c1,
                radius = baseRadius
            ),
            radius = baseRadius,
            center = c1
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondaryGlow.copy(alpha = alphaSecondary), Color.Transparent),
                center = c2,
                radius = baseRadius * 0.92f
            ),
            radius = baseRadius * 0.92f,
            center = c2
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tertiaryGlow.copy(alpha = alphaTertiary), Color.Transparent),
                center = c3,
                radius = baseRadius * 0.80f
            ),
            radius = baseRadius * 0.80f,
            center = c3
        )
    }
}
