package com.jarvis.assistant.ui.theme

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.assistant.persona.Persona
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Deep obsidian canvas base used across all Full Transparent Crystal Glass screens. */
val CrystalObsidianBase = Color(0xFF05060A)

/** Ultra-transparent glass card fill (0% frost default). */
val CrystalGlassFill = Color.White.copy(alpha = 0.015f)

@Immutable
data class CrystalGlassConfig(
    val enabled: Boolean = true,
    val clarityBlurDp: Float = 0f,
    val elasticBounceEnabled: Boolean = true,
    val sfxMuted: Boolean = false,
    val personaAccentsEnabled: Boolean = true
)

val LocalCrystalGlass = staticCompositionLocalOf { CrystalGlassConfig() }

@Immutable
data class PersonaAuraColors(
    val primary: Color,
    val secondary: Color,
    val badgeAccent: Color
)

/** Dual-tone ambient radial aura palette for each of the 5 personas. */
fun crystalAuraColorsFor(persona: Persona): PersonaAuraColors = when (persona) {
    Persona.JARVIS -> PersonaAuraColors(
        primary = Color(0xFFEF4444),   // Red
        secondary = Color(0xFF2563EB), // Blue
        badgeAccent = Color(0xFF38BDF8)
    )
    Persona.MAYA -> PersonaAuraColors(
        primary = Color(0xFFEC4899),   // Magenta
        secondary = Color(0xFF8B5CF6), // Violet
        badgeAccent = Color(0xFFF472B6)
    )
    Persona.FRIDAY -> PersonaAuraColors(
        primary = Color(0xFF06B6D4),   // Cyan
        secondary = Color(0xFF1D4ED8), // Deep Blue
        badgeAccent = Color(0xFF22D3EE)
    )
    Persona.ULTRON -> PersonaAuraColors(
        primary = Color(0xFFDC2626),   // Crimson
        secondary = Color(0xFFF59E0B), // Amber
        badgeAccent = Color(0xFFEF4444)
    )
    Persona.VENOM -> PersonaAuraColors(
        primary = Color(0xFF9333EA),   // Purple
        secondary = Color(0xFF14B8A6), // Teal
        badgeAccent = Color(0xFFA855F7)
    )
}

/** Shared elastic bounce spring specification matching press squash & release overshoot. */
val ElasticBounceSpring: SpringSpec<Float> = spring(
    dampingRatio = Spring.DampingRatioMediumBouncy,
    stiffness = Spring.StiffnessMediumLow
)

// Pure 0% frost transparent crystal glass card
fun Modifier.crystalGlassCard(
    cornerRadius: Dp = 22.dp,
    blurDp: Dp = 0.dp,
    topHighlightAlpha: Float = 0.22f
): Modifier = this
    .clip(RoundedCornerShape(cornerRadius))
    .then(
        if (blurDp > 0.dp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Modifier.blur(blurDp)
        } else Modifier
    )
    .background(
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.025f),
                Color.White.copy(alpha = 0.010f)
            )
        )
    )
    .border(
        width = 0.75.dp,
        brush = Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = topHighlightAlpha),
                Color.White.copy(alpha = 0.08f)
            )
        ),
        shape = RoundedCornerShape(cornerRadius)
    )

// Elastic Squash & Stretch bounce press physics
fun Modifier.jellyPress(
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val cfg = LocalCrystalGlass.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val animateBounce = enabled && cfg.elasticBounceEnabled

    val scaleX by animateFloatAsState(
        targetValue = if (isPressed && animateBounce) 1.08f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "jellyScaleX"
    )
    val scaleY by animateFloatAsState(
        targetValue = if (isPressed && animateBounce) 0.89f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "jellyScaleY"
    )

    this
        .graphicsLayer {
            this.scaleX = scaleX
            this.scaleY = scaleY
        }
        .clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
}

/** Non-clickable variant for elements using their own clickable/combinedClickable handler. */
fun Modifier.jellyPressScale(
    interactionSource: InteractionSource,
    enabled: Boolean = true
): Modifier = composed {
    val cfg = LocalCrystalGlass.current
    val isPressed by interactionSource.collectIsPressedAsState()
    val active = enabled && cfg.elasticBounceEnabled
    val scaleX by animateFloatAsState(
        targetValue = if (isPressed && active) 1.08f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "jelly_ext_scale_x"
    )
    val scaleY by animateFloatAsState(
        targetValue = if (isPressed && active) 0.89f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "jelly_ext_scale_y"
    )
    this.graphicsLayer {
        this.scaleX = scaleX
        this.scaleY = scaleY
    }
}

/**
 * Full Transparent Crystal Glass surface overload supporting arbitrary [Shape], emphasized state,
 * and persona accent tinting using the exact `0.025f -> 0.010f` fill and `0.22f -> 0.08f` border.
 */
fun Modifier.crystalGlassCard(
    shape: Shape,
    emphasized: Boolean = false,
    tintColor: Color = Color.Unspecified,
    borderWidth: Dp = 0.75.dp
): Modifier = composed {
    val cfg = LocalCrystalGlass.current
    val palette = LocalJarvisPalette.current
    val blurDp = if (cfg.enabled) cfg.clarityBlurDp.coerceIn(0f, 22f) else 0f

    val topFillAlpha = when {
        !palette.isDark -> if (emphasized) 0.14f else 0.08f
        blurDp > 1f -> (0.025f + (blurDp / 22f) * 0.055f).coerceAtMost(0.08f)
        emphasized -> 0.045f
        else -> 0.025f
    }
    val bottomFillAlpha = when {
        !palette.isDark -> topFillAlpha * 0.5f
        blurDp > 1f -> (0.010f + (blurDp / 22f) * 0.045f).coerceAtMost(0.055f)
        emphasized -> 0.020f
        else -> 0.010f
    }
    val fillTint = if (palette.isDark) Color.White else Color.Black
    val borderTopAlpha = if (emphasized) 0.34f else 0.22f
    val borderBottomAlpha = if (emphasized) 0.14f else 0.08f
    val borderColor = if (tintColor != Color.Unspecified) tintColor else if (palette.isDark) Color.White else Color.Black

    this
        .clip(shape)
        .background(
            Brush.verticalGradient(
                listOf(
                    fillTint.copy(alpha = topFillAlpha),
                    fillTint.copy(alpha = bottomFillAlpha)
                )
            ),
            shape
        )
        .border(
            width = borderWidth,
            brush = Brush.verticalGradient(
                listOf(
                    borderColor.copy(alpha = borderTopAlpha),
                    borderColor.copy(alpha = borderBottomAlpha)
                )
            ),
            shape = shape
        )
}

/**
 * Full-screen deep obsidian (#05060A) backdrop with a faint architectural micro-grid and a
 * slowly breathing dual-tone radial ambient aura colored by the active persona.
 * Applies safe optional frost blur (`Modifier.blur`) on API 31+ when `clarityBlurDp > 0`.
 * Automatically pauses animation when the app is not visible.
 */
@Composable
fun CrystalGlassBackdrop(
    persona: Persona,
    modifier: Modifier = Modifier,
    auraCenterYFraction: Float = 0.38f,
    auraFlashAlpha: Float = 0f
) {
    val palette = LocalJarvisPalette.current
    val cfg = LocalCrystalGlass.current
    val aura = remember(persona, cfg.personaAccentsEnabled) {
        if (cfg.personaAccentsEnabled) {
            crystalAuraColorsFor(persona)
        } else {
            PersonaAuraColors(
                primary = Color.White.copy(alpha = 0.35f),
                secondary = Color(0xFF94A3B8).copy(alpha = 0.28f),
                badgeAccent = Color.White
            )
        }
    }
    val baseBg = if (palette.isDark) CrystalObsidianBase else palette.background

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

    var phase by remember { mutableFloatStateOf(0.4f) }
    LaunchedEffect(isVisible) {
        if (!isVisible) return@LaunchedEffect
        var lastNanos = 0L
        val radPerSec = ((2.0 * PI) / 18.0).toFloat()
        val minFrameNs = 33_000_000L // ~30 fps for silky slow drift with low GPU draw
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

    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && cfg.clarityBlurDp > 0.5f) {
        Modifier.blur((cfg.clarityBlurDp * 0.45f).dp)
    } else {
        Modifier
    }

    Box(modifier = modifier.fillMaxSize().background(baseBg)) {
        // 1. Rich corner-anchored dual-tone ambient aura (upper-left primary, lower-right secondary).
        Canvas(modifier = Modifier.fillMaxSize().then(blurModifier)) {
            val w = size.width
            val h = size.height
            val baseR = maxOf(w, h) * 0.62f
            val boost = (auraFlashAlpha * 0.30f).coerceIn(0f, 0.35f)
            val a1 = (if (palette.isDark) 0.42f else 0.22f) + boost
            val a2 = (if (palette.isDark) 0.44f else 0.20f) + boost

            val c1 = Offset(
                x = w * (0.14f + 0.06f * cos(phase)),
                y = h * (0.14f + 0.04f * sin(phase))
            )
            val c2 = Offset(
                x = w * (0.86f + 0.06f * sin(phase + 1.2f)),
                y = h * (0.82f + 0.05f * cos(phase + 0.8f))
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to aura.primary.copy(alpha = a1),
                        0.40f to aura.primary.copy(alpha = a1 * 0.48f),
                        0.75f to aura.primary.copy(alpha = a1 * 0.14f),
                        1.0f to Color.Transparent
                    ),
                    center = c1,
                    radius = baseR * 0.92f
                ),
                radius = baseR * 0.92f,
                center = c1
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to aura.secondary.copy(alpha = a2),
                        0.42f to aura.secondary.copy(alpha = a2 * 0.50f),
                        0.78f to aura.secondary.copy(alpha = a2 * 0.16f),
                        1.0f to Color.Transparent
                    ),
                    center = c2,
                    radius = baseR * 0.98f
                ),
                radius = baseR * 0.98f,
                center = c2
            )

            // Floating luminous bokeh rings drifting gently behind the glass layers.
            val ringStroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
            val bokehSpecs = listOf(
                Triple(0.22f, 0.30f, 38.dp),
                Triple(0.78f, 0.24f, 26.dp),
                Triple(0.18f, 0.68f, 30.dp),
                Triple(0.82f, 0.62f, 44.dp),
                Triple(0.50f, 0.16f, 22.dp)
            )
            bokehSpecs.forEachIndexed { idx, (bx, by, radDp) ->
                val dx = sin(phase + idx * 1.4f) * 14.dp.toPx()
                val dy = cos(phase * 0.9f + idx * 1.9f) * 12.dp.toPx()
                val bc = Offset(w * bx + dx, h * by + dy)
                val bTint = if (idx % 2 == 0) aura.primary else aura.secondary
                drawCircle(bTint.copy(alpha = if (palette.isDark) 0.10f else 0.08f), radDp.toPx(), bc, style = ringStroke)
                drawCircle(bTint.copy(alpha = if (palette.isDark) 0.045f else 0.03f), radDp.toPx() * 0.68f, bc)
            }
        }

        // 2. Fine square architectural micro-grid matching the preview screenshot.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 20.dp.toPx()
            val lineColor = if (palette.isDark) {
                Color.White.copy(alpha = 0.036f)
            } else {
                Color.Black.copy(alpha = 0.035f)
            }
            val stroke = 0.55.dp.toPx()
            var x = 0f
            while (x <= size.width) {
                drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
                x += step
            }
            var y = 0f
            while (y <= size.height) {
                drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke)
                y += step
            }
        }
    }
}

/** Clean inset rounded crystal-glass section card with uppercase header label. */
@Composable
fun CrystalGlassInsetSection(
    header: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalJarvisPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = header.uppercase(),
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Medium,
            fontSize = 10.5.sp,
            letterSpacing = 1.6.sp,
            color = palette.foreground.copy(alpha = 0.52f),
            modifier = Modifier.padding(start = 10.dp, top = 16.dp, bottom = 8.dp)
        )
        JarvisGlassSurface(
            isBottomDock = false,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

/** Crisp 0.5.dp hairline divider strictly inside inset crystal-glass cards. */
@Composable
fun CrystalHairline(modifier: Modifier = Modifier) {
    val palette = LocalJarvisPalette.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(0.5.dp)
            .background(
                if (palette.isDark) Color.White.copy(alpha = 0.06f)
                else Color.Black.copy(alpha = 0.08f)
            )
    )
}
