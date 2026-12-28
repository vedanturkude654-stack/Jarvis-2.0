package com.jarvis.assistant.ui.theme

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.assistant.persona.Persona
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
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
    val blob1: Color,
    val blob2: Color,
    val blob3: Color,
    val blob4: Color
)

val LocalLiquidGlass = staticCompositionLocalOf { LiquidGlassConfig() }

/**
 * Provides the sibling [LayerBackdrop] recorded by [LiquidGlassBackdrop] so every card,
 * button, chip, input bar, message box, and pill refracts the moving color blobs behind it
 * using Kyant's AndroidLiquidGlass (`io.github.kyant0:backdrop`) library.
 */
val LocalGlassBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** Very dark base behind the drifting color blobs so clear glass and rainbow rims stand out sharply. */
val LiquidDarkBase = Color(0xFF040406)

/**
 * Personality-driven 4-blob color palettes (Jarvis defaults to red, orange, blue, and crimson).
 */
fun liquidBackdropColorsFor(persona: Persona?, isDark: Boolean, fallbackAccent: Color = Color.Unspecified): LiquidBackdropColors =
    when (persona) {
        Persona.MAYA -> if (isDark) {
            LiquidBackdropColors(
                blob1 = Color(0xFFEC4899), // hot pink
                blob2 = Color(0xFFFB7185), // coral rose
                blob3 = Color(0xFFA855F7), // violet
                blob4 = Color(0xFFBE185D)  // deep magenta
            )
        } else {
            LiquidBackdropColors(
                blob1 = Color(0xFFF472B6),
                blob2 = Color(0xFFFDA4AF),
                blob3 = Color(0xFFC084FC),
                blob4 = Color(0xFFF9A8D4)
            )
        }
        Persona.FRIDAY -> if (isDark) {
            LiquidBackdropColors(
                blob1 = Color(0xFF06B6D4), // cyan
                blob2 = Color(0xFF2563EB), // electric blue
                blob3 = Color(0xFF14B8A6), // teal
                blob4 = Color(0xFF4F46E5)  // indigo
            )
        } else {
            LiquidBackdropColors(
                blob1 = Color(0xFF67E8F9),
                blob2 = Color(0xFF93C5FD),
                blob3 = Color(0xFF5EEAD4),
                blob4 = Color(0xFFA5B4FC)
            )
        }
        Persona.ULTRON -> if (isDark) {
            LiquidBackdropColors(
                blob1 = Color(0xFFDC2626), // crimson red
                blob2 = Color(0xFFF59E0B), // amber
                blob3 = Color(0xFFEA580C), // burnt orange
                blob4 = Color(0xFF991B1B)  // deep blood red
            )
        } else {
            LiquidBackdropColors(
                blob1 = Color(0xFFF87171),
                blob2 = Color(0xFFFCD34D),
                blob3 = Color(0xFFFDBA74),
                blob4 = Color(0xFFFCA5A5)
            )
        }
        Persona.VENOM -> if (isDark) {
            LiquidBackdropColors(
                blob1 = Color(0xFF9333EA), // violet
                blob2 = Color(0xFF4338CA), // indigo
                blob3 = Color(0xFF9F1239), // deep crimson
                blob4 = Color(0xFF0891B2)  // electric cyan
            )
        } else {
            LiquidBackdropColors(
                blob1 = Color(0xFFC084FC),
                blob2 = Color(0xFFA5B4FC),
                blob3 = Color(0xFFFDA4AF),
                blob4 = Color(0xFF67E8F9)
            )
        }
        Persona.JARVIS, null -> if (isDark) {
            // Exact requested default palette: red, orange, blue, crimson
            LiquidBackdropColors(
                blob1 = Color(0xFFEF4444), // red
                blob2 = Color(0xFFF97316), // orange
                blob3 = Color(0xFF2563EB), // blue
                blob4 = Color(0xFFBE123C)  // crimson
            )
        } else {
            LiquidBackdropColors(
                blob1 = Color(0xFFFCA5A5),
                blob2 = Color(0xFFFDBA74),
                blob3 = Color(0xFF93C5FD),
                blob4 = Color(0xFFFDA4AF)
            )
        }
    }

/**
 * Smooth iOS-style spring press feedback for clear glass pills, chips, and buttons.
 */
fun Modifier.liquidPressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.945f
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
 * Crystal-clear Liquid Glass powered by Kyant's AndroidLiquidGlass (`io.github.kyant0:backdrop`):
 * - Almost fully transparent (NO grey or white fill — only a soft top specular highlight).
 * - Very slight blur (`vibrancy()` + `blur(1.5..3.5dp)`).
 * - Real edge refraction bending the background with chromatic dispersion on Android 13+ (API 33+).
 * - Thin bright white rim + rainbow edge (pink on the left side, sky blue on the right).
 * - Large rounded corners + soft drop shadow.
 * - Falls back cleanly to simple clear translucency with rainbow rim on older versions.
 */
fun Modifier.clearLiquidGlass(
    shape: CornerBasedShape,
    backdrop: Backdrop? = null,
    emphasized: Boolean = false,
    borderWidth: Dp = 1.1.dp,
    shadowRadius: Dp = 20.dp
): Modifier = composed {
    val palette = LocalJarvisPalette.current
    val glass = LocalLiquidGlass.current
    val activeBackdrop = backdrop ?: LocalGlassBackdrop.current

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

    // Rainbow chromatic edge: pink on the left, crisp bright white across center/top, sky blue on the right.
    val rainbowEdgeBrush = Brush.horizontalGradient(
        0.00f to Color(0xFFFF6EC7).copy(alpha = (if (emphasized) 0.94f else 0.78f) * (0.65f + 0.35f * k)),
        0.24f to Color.White.copy(alpha = if (emphasized) 0.85f else 0.68f),
        0.50f to Color.White.copy(alpha = if (emphasized) 0.92f else 0.76f),
        0.76f to Color.White.copy(alpha = if (emphasized) 0.85f else 0.68f),
        1.00f to Color(0xFF38BDF8).copy(alpha = (if (emphasized) 0.96f else 0.82f) * (0.65f + 0.35f * k))
    )

    // Thin bright white rim (stronger along the top edge to simulate glass thickness catching light).
    val whiteRimBrush = Brush.verticalGradient(
        0.00f to Color.White.copy(alpha = if (emphasized) 0.82f else 0.64f),
        0.35f to Color.White.copy(alpha = 0.16f),
        0.85f to Color.White.copy(alpha = 0.10f),
        1.00f to Color.White.copy(alpha = 0.32f)
    )

    val topHighlightAlpha = if (palette.isDark) {
        (if (emphasized) 0.11f else 0.07f) * (0.6f + 0.4f * k)
    } else {
        if (emphasized) 0.22f else 0.14f
    }

    val shadowColor = Color.Black.copy(alpha = if (palette.isDark) 0.50f else 0.18f)

    val baseModifier = if (activeBackdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val blurDp = (1.5f + 2.0f * k).dp
        val refractionHeightDp = (if (emphasized) 16f else 12f).dp
        val refractionAmountDp = (if (emphasized) 26f else 20f).dp
        this.drawBackdrop(
            backdrop = activeBackdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(blurDp.toPx())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    lens(
                        refractionHeight = refractionHeightDp.toPx(),
                        refractionAmount = refractionAmountDp.toPx(),
                        depthEffect = true,
                        chromaticAberration = true
                    )
                }
            },
            highlight = {
                Highlight(
                    width = if (emphasized) 1.0.dp else 0.75.dp,
                    blurRadius = 0.6.dp,
                    alpha = if (emphasized) 0.92f else 0.78f
                )
            },
            shadow = {
                Shadow(
                    radius = shadowRadius,
                    offset = DpOffset(0.dp, 6.dp),
                    color = shadowColor
                )
            },
            // Intentionally NO grey or white fill — only a soft top highlight gradient.
            onDrawSurface = {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = topHighlightAlpha), Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.34f
                    )
                )
            }
        )
    } else {
        // Older Android (< 12) or screens without a LayerBackdrop yet: clear translucency + soft shadow.
        this
            .shadow(
                elevation = if (emphasized) 12.dp else 8.dp,
                shape = shape,
                ambientColor = shadowColor,
                spotColor = shadowColor,
                clip = false
            )
            .clip(shape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = topHighlightAlpha),
                        Color.Transparent
                    )
                ),
                shape = shape
            )
    }

    baseModifier
        .drawWithContent {
            drawContent()
            // Subtle inner top specular reflection strip without clouding the glass center.
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = topHighlightAlpha * 0.9f), Color.Transparent),
                    startY = 0f,
                    endY = size.height * 0.24f
                )
            )
        }
        .border(borderWidth, rainbowEdgeBrush, shape)
        .border(0.5.dp, whiteRimBrush, shape)
}

/**
 * Backward-compatible helper used by existing Home cards (TaskProgressCard, GroundedAnswerPanel)
 * and un-redesigned screens (SettingsScreen, MonochromeControls).
 * Automatically upgrades to Kyant's real clear glass + refraction whenever [LocalGlassBackdrop] is provided.
 */
fun Modifier.liquidGlassSurface(
    shape: Shape,
    accent: Color = Color.Unspecified,
    emphasized: Boolean = false,
    borderWidth: Dp = 1.dp
): Modifier = composed {
    val activeBackdrop = LocalGlassBackdrop.current
    if (activeBackdrop != null) {
        val cornerShape = (shape as? CornerBasedShape) ?: RoundedCornerShape(24.dp)
        return@composed this.clearLiquidGlass(
            shape = cornerShape,
            backdrop = activeBackdrop,
            emphasized = emphasized,
            borderWidth = borderWidth,
            shadowRadius = if (emphasized) 22.dp else 16.dp
        )
    }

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
    val rainbowEdge = Brush.horizontalGradient(
        0.00f to Color(0xFFFF6EC7).copy(alpha = (0.68f * k + 0.12f).coerceAtMost(0.88f)),
        0.50f to Color.White.copy(alpha = (0.52f * k + 0.14f).coerceAtMost(0.75f)),
        1.00f to Color(0xFF38BDF8).copy(alpha = (0.72f * k + 0.12f).coerceAtMost(0.90f))
    )
    this
        .clip(shape)
        .background(
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (palette.isDark) 0.07f * k else 0.16f),
                    Color.Transparent
                )
            ),
            shape
        )
        .border(borderWidth, rainbowEdge, shape)
}

/**
 * Very dark base with 4 large, soft, slowly moving color blobs (Jarvis: red, orange, blue, crimson).
 * Changes colors per active personality and pauses animation automatically when the app is not visible.
 * Pass [layerBackdrop] on the Home screen so Kyant's Backdrop library records this as a sibling layer
 * (never wrapping glass children inside the same `layerBackdrop` to avoid circular RenderThread crashes).
 */
@Composable
fun LiquidGlassBackdrop(
    baseBackground: Color,
    accentColor: Color,
    persona: Persona? = null,
    layerBackdrop: LayerBackdrop? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val glass = LocalLiquidGlass.current
    val resolvedBase = if (palette.isDark) LiquidDarkBase else baseBackground

    val backdropModifier = if (layerBackdrop != null) {
        modifier.fillMaxSize().layerBackdrop(layerBackdrop)
    } else {
        modifier.fillMaxSize()
    }

    if (!glass.enabled) {
        Canvas(modifier = backdropModifier) {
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

    var phase by remember { mutableFloatStateOf(0.35f) }
    LaunchedEffect(isVisible) {
        if (!isVisible) return@LaunchedEffect
        var lastNanos = 0L
        val radPerSec = ((2.0 * PI) / 22.0).toFloat()
        val minFrameNs = 42_000_000L // ~24 fps cap cuts GPU/battery draw on slow-drifting blobs
        while (true) {
            withFrameNanos { now ->
                if (lastNanos == 0L) {
                    lastNanos = now
                } else if (now - lastNanos >= minFrameNs) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    phase = (phase + dt * radPerSec) % (2.0 * PI).toFloat()
                    lastNanos = now
                }
            }
        }
    }

    val colors = remember(persona, palette.isDark, accentColor) {
        liquidBackdropColorsFor(persona, palette.isDark, accentColor)
    }

    Canvas(modifier = backdropModifier) {
        drawRect(color = resolvedBase)
        val w = size.width
        val h = size.height
        val baseRadius = maxOf(w, h) * 0.46f

        val c1 = Offset(
            x = w * (0.20f + 0.16f * cos(phase)),
            y = h * (0.18f + 0.10f * sin(phase))
        )
        val c2 = Offset(
            x = w * (0.82f + 0.14f * sin(phase + 1.4f)),
            y = h * (0.26f + 0.12f * cos(phase + 0.9f))
        )
        val c3 = Offset(
            x = w * (0.24f + 0.15f * sin(phase + 2.6f)),
            y = h * (0.78f + 0.10f * cos(phase + 2.1f))
        )
        val c4 = Offset(
            x = w * (0.78f + 0.14f * cos(phase + 3.8f)),
            y = h * (0.74f + 0.11f * sin(phase + 3.3f))
        )

        val alphaMain = (if (palette.isDark) 0.56f else 0.46f) * (0.65f + 0.35f * k)
        val alphaMid = (if (palette.isDark) 0.48f else 0.40f) * (0.65f + 0.35f * k)

        // Draw 4 lush, ultra-soft radial colour blobs so they shimmer directly behind the clear glass edges.
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to colors.blob1.copy(alpha = alphaMain),
                    0.45f to colors.blob1.copy(alpha = alphaMain * 0.52f),
                    1.0f to Color.Transparent
                ),
                center = c1,
                radius = baseRadius * 0.96f
            ),
            radius = baseRadius * 0.96f,
            center = c1
        )
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to colors.blob2.copy(alpha = alphaMid),
                    0.45f to colors.blob2.copy(alpha = alphaMid * 0.50f),
                    1.0f to Color.Transparent
                ),
                center = c2,
                radius = baseRadius * 0.88f
            ),
            radius = baseRadius * 0.88f,
            center = c2
        )
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to colors.blob3.copy(alpha = alphaMain),
                    0.45f to colors.blob3.copy(alpha = alphaMain * 0.52f),
                    1.0f to Color.Transparent
                ),
                center = c3,
                radius = baseRadius * 1.02f
            ),
            radius = baseRadius * 1.02f,
            center = c3
        )
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to colors.blob4.copy(alpha = alphaMid),
                    0.45f to colors.blob4.copy(alpha = alphaMid * 0.50f),
                    1.0f to Color.Transparent
                ),
                center = c4,
                radius = baseRadius * 0.92f
            ),
            radius = baseRadius * 0.92f,
            center = c4
        )
    }
}
