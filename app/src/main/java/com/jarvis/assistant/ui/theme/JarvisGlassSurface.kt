package com.jarvis.assistant.ui.theme

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Thread-safe cached AGSL RuntimeShader holder for Android 13+ (API 33+) Lens optical glass.
 * Compiling the shader once keeps slider drags and animations smooth at 120 fps on Vivo T4 5G (OriginOS).
 */
object JarvisGlassShaderCache {

    private const val LENS_AGSL_SOURCE = """
        uniform shader content;
        uniform float2 resolution;
        uniform float refraction;
        uniform float dispersion;
        uniform float sheen;

        half4 main(float2 fragCoord) {
            float2 size = max(resolution, float2(1.0, 1.0));
            float2 uv = fragCoord / size;
            float2 centered = uv - float2(0.5, 0.5);
            float distEdge = max(abs(centered.x), abs(centered.y)) * 2.0;
            float rim = smoothstep(0.60, 1.0, distEdge);
            float2 dir = length(centered) > 0.0001 ? normalize(centered) : float2(0.0, 0.0);

            float bend = rim * refraction * 6.0;
            float chroma = rim * dispersion * 2.2;

            half4 baseC = content.eval(clamp(fragCoord - dir * bend, float2(0.0), size));
            half r = content.eval(clamp(fragCoord - dir * (bend + chroma), float2(0.0), size)).r;
            half b = content.eval(clamp(fragCoord - dir * (bend - chroma), float2(0.0), size)).b;

            float topSpec = pow(clamp(1.0 - uv.y, 0.0, 1.0), 5.0) * sheen * 0.14;
            half3 rgb = half3(r, baseC.g, b) + half3(topSpec);
            return half4(clamp(rgb, 0.0, 1.0), baseC.a);
        }
    """

    @Volatile private var cachedShader: RuntimeShader? = null

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun obtainLensShader(): RuntimeShader? {
        cachedShader?.let { return it }
        return synchronized(this) {
            cachedShader ?: runCatching {
                RuntimeShader(LENS_AGSL_SOURCE)
            }.getOrNull().also { cachedShader = it }
        }
    }
}

/**
 * Single reusable glass surface driven globally by [LocalJarvisGlassTheme].
 *
 * - Uses cached AGSL [RuntimeShader] + [RenderEffect] refraction on Android 13+ when `engine == LENS`.
 * - Falls back smoothly to translucent alpha-blur styling on Android 8–12 or when `engine == CLASSIC`.
 * - Strictly separates dock capsule geometry (`isBottomDock = true`) from Settings cards/dialogs (`isBottomDock = false`).
 * - Applies shader/blur effects strictly to the background plate so text and icons stay razor-sharp.
 */
@Composable
fun JarvisGlassSurface(
    modifier: Modifier = Modifier,
    isBottomDock: Boolean = false,
    emphasized: Boolean = false,
    tintColor: Color = Color.Unspecified,
    maxCornerDp: Float = if (isBottomDock) 32f else 24f,
    borderWidth: Dp = 0.75.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val glass = LocalJarvisGlassTheme.current
    val palette = LocalJarvisPalette.current

    val cornerDp by remember(glass.cornerRoundnessFraction, isBottomDock, maxCornerDp) {
        derivedStateOf {
            if (isBottomDock) glass.dockCornerRadiusDp(maxCornerDp)
            else glass.cardCornerRadiusDp(maxCornerDp)
        }
    }
    val effectiveEngine by remember(glass.engine) {
        derivedStateOf { glass.effectiveEngine() }
    }
    val topTintAlpha by remember(glass.tintAlpha, emphasized, palette.isDark) {
        derivedStateOf {
            val base = glass.tintAlpha + if (emphasized) 0.03f else 0f
            if (palette.isDark) base.coerceIn(0.008f, 0.34f) else (base * 0.7f + 0.06f).coerceIn(0.06f, 0.36f)
        }
    }
    val bottomTintAlpha by remember(topTintAlpha) {
        derivedStateOf { (topTintAlpha * 0.42f).coerceAtLeast(0.004f) }
    }
    val sheenTop by remember(glass.borderSheenAlpha, emphasized) {
        derivedStateOf { (glass.borderSheenAlpha + if (emphasized) 0.14f else 0f).coerceIn(0.08f, 0.85f) }
    }
    val sheenBottom by remember(glass.borderSheenAlpha) {
        derivedStateOf { (glass.borderSheenAlpha * 0.36f).coerceIn(0.04f, 0.35f) }
    }

    val shape = RoundedCornerShape(cornerDp.dp)
    val fillBase = if (palette.isDark) Color.White else Color.Black
    val strokeBase = if (tintColor != Color.Unspecified) tintColor else if (palette.isDark) Color.White else Color.Black

    val borderBrush = if (effectiveEngine == GlassEngine.LENS && glass.dispersionStrength > 0.08f && tintColor == Color.Unspecified) {
        val d = glass.dispersionStrength.coerceIn(0f, 1f)
        Brush.horizontalGradient(
            listOf(
                Color(0xFFEC4899).copy(alpha = (sheenTop * (0.40f + 0.45f * d)).coerceAtMost(0.80f)),
                strokeBase.copy(alpha = sheenTop),
                Color(0xFF38BDF8).copy(alpha = (sheenTop * (0.42f + 0.48f * d)).coerceAtMost(0.82f))
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                strokeBase.copy(alpha = sheenTop),
                strokeBase.copy(alpha = sheenBottom)
            )
        )
    }

    Box(modifier = modifier.clip(shape)) {
        // Dedicated glass background plate so foreground text/controls remain razor-sharp.
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    val blurPx = (glass.blurRadiusDp * density).coerceAtLeast(0f)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && effectiveEngine == GlassEngine.LENS) {
                        val shader = JarvisGlassShaderCache.obtainLensShader()
                        if (shader != null && size.width > 1f && size.height > 1f &&
                            (glass.refractionStrength > 0.02f || glass.dispersionStrength > 0.02f)
                        ) {
                            runCatching {
                                shader.setFloatUniform("resolution", size.width, size.height)
                                shader.setFloatUniform("refraction", glass.refractionStrength)
                                shader.setFloatUniform("dispersion", glass.dispersionStrength)
                                shader.setFloatUniform("sheen", glass.borderSheenAlpha)
                                val shaderFx = RenderEffect.createRuntimeShaderEffect(shader, "content")
                                renderEffect = if (blurPx > 0.5f) {
                                    val blurFx = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                                    RenderEffect.createChainEffect(shaderFx, blurFx).asComposeRenderEffect()
                                } else {
                                    shaderFx.asComposeRenderEffect()
                                }
                            }
                        } else if (blurPx > 0.5f) {
                            renderEffect = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                                .asComposeRenderEffect()
                        } else {
                            renderEffect = null
                        }
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.5f) {
                        renderEffect = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                            .asComposeRenderEffect()
                    } else {
                        renderEffect = null
                    }
                }
                .background(
                    Brush.verticalGradient(
                        listOf(
                            fillBase.copy(alpha = topTintAlpha),
                            fillBase.copy(alpha = bottomTintAlpha)
                        )
                    ),
                    shape
                )
                .border(width = borderWidth, brush = borderBrush, shape = shape)
        )
        content()
    }
}

/**
 * Custom dark liquid-sphere slider thumb (radial gradient + inner specular highlight) reused across
 * both the Glassmorphic Customizer and Settings screens. Uses `derivedStateOf` to avoid frame drops.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiquidSphereSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    accent: Color = Color(0xFF38BDF8),
    testTag: String = "",
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val glass = LocalJarvisGlassTheme.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val thumbScale by remember(pressed, glass.springDamping) {
        derivedStateOf { if (pressed) 1.16f else 1f }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp,
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            )
            Text(
                text = valueLabel,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                letterSpacing = 0.6.sp,
                color = accent,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.wrapContentWidth()
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            interactionSource = interactionSource,
            colors = SliderDefaults.colors(
                thumbColor = Color.Transparent,
                activeTrackColor = accent,
                inactiveTrackColor = if (palette.isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.12f)
            ),
            thumb = {
                Canvas(
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer {
                            scaleX = thumbScale
                            scaleY = thumbScale
                        }
                ) {
                    val r = size.minDimension / 2f
                    // Dark liquid-sphere radial body
                    drawCircle(
                        brush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0xFF283044),
                                0.55f to Color(0xFF0E121B),
                                0.88f to Color(0xFF05070C),
                                1.0f to accent.copy(alpha = 0.72f)
                            ),
                            center = Offset(size.width * 0.38f, size.height * 0.34f),
                            radius = r * 1.1f
                        ),
                        radius = r
                    )
                    // Outer thin specular glass rim
                    drawCircle(
                        color = Color.White.copy(alpha = 0.42f),
                        radius = r - 0.8.dp.toPx(),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
                    )
                    // Inner crisp liquid specular highlight dot
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color.White.copy(alpha = 0.90f), Color.Transparent),
                            center = Offset(size.width * 0.36f, size.height * 0.32f),
                            radius = r * 0.42f
                        ),
                        radius = r * 0.42f,
                        center = Offset(size.width * 0.36f, size.height * 0.32f)
                    )
                }
            },
            track = { sliderState ->
                SliderDefaults.Track(
                    sliderState = sliderState,
                    modifier = Modifier.height(4.dp),
                    drawStopIndicator = null,
                    thumbTrackGapSize = 0.dp,
                    colors = SliderDefaults.colors(
                        activeTrackColor = accent,
                        inactiveTrackColor = if (palette.isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.12f)
                    )
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
        )
    }
}

/** Bouncy capsule toggle driven by [LocalJarvisGlassTheme.springDamping]. */
@Composable
fun GlassBouncyToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    contentDescriptionText: String,
    accent: Color = Color(0xFF38BDF8),
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val glass = LocalJarvisGlassTheme.current
    val crystal = LocalCrystalGlass.current
    val haptics = LocalJarvisHaptics.current
    val damping = glass.springDamping.coerceIn(0.40f, 0.95f)

    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 24.dp else 4.dp,
        animationSpec = spring(dampingRatio = damping, stiffness = 420f),
        label = "glass_bouncy_thumb"
    )
    val thumbStretch = remember { Animatable(1f) }
    LaunchedEffect(checked) {
        if (crystal.elasticBounceEnabled) {
            thumbStretch.snapTo(1f)
            thumbStretch.animateTo(1.28f, tween(80))
            thumbStretch.animateTo(1f, spring(dampingRatio = damping, stiffness = 420f))
        } else {
            thumbStretch.snapTo(1f)
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
            .semantics { contentDescription = contentDescriptionText }
            .jellyPressScale(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch
            ) {
                haptics.toggle(!checked)
                onCheckedChange(!checked)
            }
            .padding(horizontal = 4.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        JarvisGlassSurface(
            isBottomDock = true,
            emphasized = checked,
            tintColor = if (checked) accent else Color.Unspecified,
            maxCornerDp = 16f,
            modifier = Modifier
                .width(46.dp)
                .height(26.dp)
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .align(Alignment.CenterStart)
                    .size(18.dp)
                    .graphicsLayer {
                        scaleX = thumbStretch.value
                        scaleY = 1f / (0.88f + 0.12f * thumbStretch.value)
                    }
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colorStops = if (checked) {
                                arrayOf(
                                    0.0f to Color.White,
                                    0.72f to palette.foreground,
                                    1.0f to accent.copy(alpha = 0.85f)
                                )
                            } else {
                                arrayOf(
                                    0.0f to Color(0xFF94A3B8),
                                    1.0f to palette.secondary.copy(alpha = 0.70f)
                                )
                            }
                        )
                    )
            )
        }
    }
}

/** Segmented engine selector (`Lens` Android 13+ / `Classic` Android 8+). */
@Composable
fun GlassEngineSegmentedSelector(
    selected: GlassEngine,
    onSelect: (GlassEngine) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    JarvisGlassSurface(
        isBottomDock = true,
        maxCornerDp = 24f,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            GlassEngine.entries.forEach { option ->
                val active = option == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                        .testTag("glass_engine_${option.id}")
                        .jellyPress {
                            haptics.tap()
                            onSelect(option)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (active) {
                        JarvisGlassSurface(
                            isBottomDock = true,
                            emphasized = true,
                            tintColor = Color(0xFF38BDF8),
                            maxCornerDp = 20f,
                            modifier = Modifier.matchParentSize()
                        ) {}
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = option.label,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                            fontSize = 13.sp,
                            color = if (active) palette.foreground else palette.secondary
                        )
                        Text(
                            text = option.subtitle,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            color = if (active) Color(0xFF38BDF8) else palette.secondary.copy(alpha = 0.72f)
                        )
                    }
                }
            }
        }
    }
}
