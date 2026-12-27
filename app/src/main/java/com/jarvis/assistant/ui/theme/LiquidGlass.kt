package com.jarvis.assistant.ui.theme

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.assistant.persona.Persona
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Immutable
data class LiquidGlassConfig(
    val enabled: Boolean = true,
    val intensity: Float = 0.70f
)

@Immutable
data class LiquidBackdropColors(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color
)

val LocalLiquidGlass = staticCompositionLocalOf { LiquidGlassConfig() }

/**
 * Returns personality-driven animated gradient colors tuned for high readability in both dark and light mode.
 */
fun liquidBackdropColorsFor(persona: Persona?, isDark: Boolean, fallbackAccent: Color): LiquidBackdropColors =
    when (persona) {
        Persona.MAYA -> if (isDark) {
            LiquidBackdropColors(Color(0xFFF472B6), Color(0xFFFB7185), Color(0xFFC084FC))
        } else {
            LiquidBackdropColors(Color(0xFFF9A8D4), Color(0xFFFECDD3), Color(0xFFE9D5FF))
        }
        Persona.FRIDAY -> if (isDark) {
            LiquidBackdropColors(Color(0xFF22D3EE), Color(0xFF0EA5E9), Color(0xFF34D399))
        } else {
            LiquidBackdropColors(Color(0xFF67E8F9), Color(0xFFBAE6FD), Color(0xFFA7F3D0))
        }
        Persona.ULTRON -> if (isDark) {
            LiquidBackdropColors(Color(0xFFEF4444), Color(0xFFF97316), Color(0xFFB91C1C))
        } else {
            LiquidBackdropColors(Color(0xFFFCA5A5), Color(0xFFFED7AA), Color(0xFFFECACA))
        }
        Persona.VENOM -> if (isDark) {
            LiquidBackdropColors(Color(0xFFA855F7), Color(0xFF6366F1), Color(0xFF22D3EE))
        } else {
            LiquidBackdropColors(Color(0xFFD8B4FE), Color(0xFFC7D2FE), Color(0xFFCFFAFE))
        }
        Persona.JARVIS, null -> {
            val base = if (fallbackAccent != Color.Unspecified && fallbackAccent != Color.White) {
                fallbackAccent
            } else if (isDark) {
                Color(0xFF38BDF8)
            } else {
                Color(0xFF7DD3FC)
            }
            if (isDark) {
                LiquidBackdropColors(base, Color(0xFF818CF8), Color(0xFF64748B))
            } else {
                LiquidBackdropColors(base, Color(0xFFC4B5FD), Color(0xFFE2E8F0))
            }
        }
    }

/**
 * Smooth iOS-style spring press feedback for Liquid Glass pills, chips, and buttons.
 */
fun Modifier.liquidPressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.955f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "liquid_press_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Applies a layered iOS-style Liquid Glass surface (frosted translucent fill + soft top specular
 * highlight + thin luminous bevel edge border).
 *
 * Uses API-safe alpha layering so we do NOT stack multiple heavy RenderEffect blurs across cards;
 * the single hardware blur + AGSL refraction pass runs once on [LiquidGlassBackdrop].
 */
fun Modifier.liquidGlassSurface(
    shape: Shape,
    accent: Color = Color.Unspecified,
    emphasized: Boolean = false,
    borderWidth: Dp = 0.9.dp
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
    val tintColor = when {
        accent != Color.Unspecified && accent != Color.White -> accent
        palette.isDark -> Color(0xFF93C5FD)
        else -> Color(0xFF334155)
    }

    // Semi-transparent frosted fallback for < API 31 is slightly denser for readability.
    val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val fallbackBoost = if (supportsBlur) 1.0f else 1.25f

    val fillBrush = if (palette.isDark) {
        val topAlpha = ((if (emphasized) 0.22f else 0.13f) * k + 0.05f) * fallbackBoost
        val midAlpha = ((if (emphasized) 0.12f else 0.06f) * k + 0.03f) * fallbackBoost
        val botAlpha = ((if (emphasized) 0.16f else 0.09f) * k + 0.03f) * fallbackBoost
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = topAlpha.coerceAtMost(0.45f)),
                tintColor.copy(alpha = midAlpha.coerceAtMost(0.26f)),
                Color(0xFF0B0E14).copy(alpha = (0.34f + 0.12f * (1f - k)).coerceAtMost(0.65f)),
                Color.White.copy(alpha = (botAlpha * 0.45f).coerceAtMost(0.20f))
            )
        )
    } else {
        val topAlpha = (if (emphasized) 0.92f else 0.80f)
        val midAlpha = (if (emphasized) 0.78f else 0.66f) * (0.72f + 0.28f * k)
        val botAlpha = (if (emphasized) 0.82f else 0.70f)
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = topAlpha),
                androidx.compose.ui.graphics.lerp(Color.White, tintColor, (0.06f * k).coerceAtMost(0.12f)).copy(alpha = midAlpha),
                Color.White.copy(alpha = botAlpha)
            )
        )
    }

    val strokeBrush = if (palette.isDark) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = ((if (emphasized) 0.68f else 0.44f) * k + 0.12f).coerceAtMost(0.88f)),
                tintColor.copy(alpha = (0.28f * k + 0.08f).coerceAtMost(0.50f)),
                Color.White.copy(alpha = (0.14f * k + 0.04f).coerceAtMost(0.26f)),
                Color.White.copy(alpha = (0.34f * k + 0.08f).coerceAtMost(0.54f))
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.96f),
                tintColor.copy(alpha = (0.24f * k).coerceAtMost(0.38f)),
                Color.Black.copy(alpha = (0.10f * k).coerceAtMost(0.16f)),
                Color.White.copy(alpha = 0.74f)
            )
        )
    }

    val sheenAlpha = if (palette.isDark) (0.14f * k + 0.04f) else 0.42f

    this
        .clip(shape)
        .background(fillBrush, shape)
        .drawWithContent {
            drawContent()
            // Subtle iOS-style top specular inner highlight along the top edge.
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = sheenAlpha), Color.Transparent),
                    startY = 0f,
                    endY = size.height * 0.36f
                )
            )
        }
        .border(borderWidth, strokeBrush, shape)
}

/**
 * Single lifecycle-aware drifting gradient backdrop with API-tiered real optics:
 * - Android 13+ (API 33+): Hardware blur + AGSL RuntimeShader liquid lens refraction.
 * - Android 12 (API 31–32): Hardware RenderEffect blur only.
 * - Older (< API 31): Clean layered translucent gradient fallback.
 *
 * Automatically pauses gradient animation whenever the app lifecycle leaves RESUMED.
 */
@Composable
fun LiquidGlassBackdrop(
    baseBackground: Color,
    accentColor: Color,
    persona: Persona? = null,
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
    val lifecycleOwner = LocalLifecycleOwner.current
    var isVisible by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isVisible = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isVisible = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Frame-driven phase that freezes cleanly (zero CPU/GPU work) while app is paused or hidden.
    var phase by remember { mutableFloatStateOf(0.4f) }
    LaunchedEffect(isVisible) {
        if (!isVisible) return@LaunchedEffect
        var lastNanos = 0L
        val radPerSec = ((2.0 * PI) / 18.0).toFloat()
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    phase = (phase + dt * radPerSec) % (2.0 * PI).toFloat()
                }
                lastNanos = now
            }
        }
    }

    val colors = remember(persona, palette.isDark, accentColor) {
        liquidBackdropColorsFor(persona, palette.isDark, accentColor)
    }

    val opticsModifier = remember(k, isVisible) {
        buildBackdropOpticsModifier(intensity = k)
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .then(opticsModifier)
    ) {
        drawRect(color = baseBackground)
        val w = size.width
        val h = size.height
        val baseRadius = maxOf(w, h) * 0.50f

        val c1 = Offset(
            x = w * (0.26f + 0.16f * cos(phase)),
            y = h * (0.22f + 0.09f * sin(phase))
        )
        val c2 = Offset(
            x = w * (0.78f + 0.13f * sin(phase + 1.5f)),
            y = h * (0.74f + 0.09f * cos(phase + 1.2f))
        )
        val c3 = Offset(
            x = w * (0.50f + 0.18f * cos(phase + 2.9f)),
            y = h * (0.48f + 0.12f * sin(phase + 2.3f))
        )

        val alphaPrimary = (if (palette.isDark) 0.28f else 0.34f) * k
        val alphaSecondary = (if (palette.isDark) 0.22f else 0.28f) * k
        val alphaTertiary = (if (palette.isDark) 0.16f else 0.22f) * k

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colors.primary.copy(alpha = alphaPrimary), Color.Transparent),
                center = c1,
                radius = baseRadius
            ),
            radius = baseRadius,
            center = c1
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colors.secondary.copy(alpha = alphaSecondary), Color.Transparent),
                center = c2,
                radius = baseRadius * 0.94f
            ),
            radius = baseRadius * 0.94f,
            center = c2
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colors.tertiary.copy(alpha = alphaTertiary), Color.Transparent),
                center = c3,
                radius = baseRadius * 0.84f
            ),
            radius = baseRadius * 0.84f,
            center = c3
        )
    }
}

private fun buildBackdropOpticsModifier(intensity: Float): Modifier {
    val blurPx = (24f + 36f * intensity).coerceIn(18f, 64f)
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
            Modifier.graphicsLayer {
                if (size.width > 1f && size.height > 1f) {
                    renderEffect = createApi33RefractionAndBlurEffect(
                        width = size.width,
                        height = size.height,
                        blurPx = blurPx,
                        refractionStrength = 6f + 10f * intensity
                    ).asComposeRenderEffect()
                }
            }
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            Modifier.graphicsLayer {
                renderEffect = createApi31BlurEffect(blurPx).asComposeRenderEffect()
            }
        }
        else -> Modifier
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun createApi31BlurEffect(blurPx: Float): RenderEffect =
    RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createApi33RefractionAndBlurEffect(
    width: Float,
    height: Float,
    blurPx: Float,
    refractionStrength: Float
): RenderEffect {
    val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
    return runCatching {
        val shader = RuntimeShader(AGSL_LIQUID_LENS_SHADER).apply {
            setFloatUniform("uSize", width, height)
            setFloatUniform("uStrength", refractionStrength)
        }
        val refract = RenderEffect.createRuntimeShaderEffect(shader, "content")
        RenderEffect.createChainEffect(refract, blur)
    }.getOrDefault(blur)
}

/**
 * Lightweight AGSL liquid lens refraction shader (Android 13+ / API 33+):
 * gently bends ambient light through soft specular waves with subtle RGB dispersion near edges.
 */
private const val AGSL_LIQUID_LENS_SHADER = """
    uniform shader content;
    uniform float2 uSize;
    uniform float uStrength;

    half4 main(float2 coord) {
        float2 uv = coord / max(uSize, float2(1.0));
        float2 centered = uv - 0.5;
        float dist = length(centered);
        float wave = sin(uv.x * 6.28318 + uv.y * 4.71238) * 0.5 +
                     cos(uv.y * 6.28318 - uv.x * 3.14159) * 0.5;
        float2 offset = normalize(centered + 0.0001) * (dist * dist) * uStrength * (0.65 + 0.35 * wave);
        half r = content.eval(coord + offset * 1.15).r;
        half g = content.eval(coord + offset).g;
        half b = content.eval(coord + offset * 0.85).b;
        half a = content.eval(coord).a;
        return half4(r, g, b, a);
    }
"""
