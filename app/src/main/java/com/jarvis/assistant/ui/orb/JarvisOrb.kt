package com.jarvis.assistant.ui.orb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.ui.orb.renderers.DotSphereRenderer
import com.jarvis.assistant.ui.orb.renderers.HeartRenderer
import com.jarvis.assistant.ui.orb.renderers.HexReactorRenderer
import com.jarvis.assistant.ui.orb.renderers.LightBurstRenderer
import com.jarvis.assistant.ui.orb.renderers.LiquidBlobRenderer
import com.jarvis.assistant.ui.orb.renderers.TechCoreRenderer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Native Compose Canvas orb hosting all 6 styles, smooth style morphing, burst shockwave, and battery saver. */
@Composable
fun JarvisOrb(
    state: OrbState,
    audioLevel: Float,
    dotColor: Color,
    persona: Persona,
    accentModeEnabled: Boolean,
    pulseEnabled: Boolean,
    contentDescriptionText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    orbConfig: OrbConfig = OrbConfig.DEFAULT
) {
    val activeStyle = orbConfig.styleFor(state)
    var rotY by remember { mutableFloatStateOf(0f) }
    var rotX by remember { mutableFloatStateOf(0.22f) }
    var phase by remember { mutableFloatStateOf(0f) }
    var smoothedLevel by remember { mutableFloatStateOf(0f) }
    var smoothedRadius by remember { mutableFloatStateOf(1f) }
    var smoothedAlpha by remember { mutableFloatStateOf(0.60f) }

    var previousStyle by remember { mutableStateOf(activeStyle) }
    var morphProgress by remember { mutableFloatStateOf(1f) }
    var lastPersona by remember { mutableStateOf(persona) }
    var arrivalProgress by remember { mutableFloatStateOf(1f) }

    // Smooth cross-morph and short burst whenever active style changes.
    LaunchedEffect(activeStyle) {
        if (activeStyle != previousStyle) {
            morphProgress = 0f
            val startNanos = withFrameNanos { it }
            val durationNanos = 540_000_000L
            while (morphProgress < 1f) {
                val now = withFrameNanos { it }
                morphProgress = ((now - startNanos).toFloat() / durationNanos).coerceIn(0f, 1f)
            }
            previousStyle = activeStyle
        }
    }

    // Persona handoff arrival sweep.
    LaunchedEffect(persona) {
        if (persona != lastPersona) {
            lastPersona = persona
            arrivalProgress = 0f
            val startNanos = withFrameNanos { it }
            val durationNanos = 580_000_000L
            while (arrivalProgress < 1f) {
                val now = withFrameNanos { it }
                arrivalProgress = ((now - startNanos).toFloat() / durationNanos).coerceIn(0f, 1f)
            }
        }
    }

    // Core animation loop with optional battery-saver ~28 fps frame throttle.
    LaunchedEffect(state, pulseEnabled, orbConfig.animationSpeed, orbConfig.micReactionStrength, orbConfig.rotateClockwise, orbConfig.batterySaver) {
        var lastNanos = 0L
        val minFrameNanos = if (orbConfig.batterySaver) 35_000_000L else 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L && minFrameNanos > 0L && (frameNanos - lastNanos) < minFrameNanos) {
                    return@withFrameNanos
                }
                val dt = if (lastNanos == 0L) 0.016f else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.06f)
                lastNanos = frameNanos

                val scaledLevel = if (pulseEnabled) (audioLevel * orbConfig.micReactionStrength).coerceIn(0f, 1f) else 0f
                smoothedLevel += (scaledLevel - smoothedLevel) * (dt * 12f).coerceAtMost(1f)

                val speed = orbConfig.animationSpeed
                val dir = if (orbConfig.rotateClockwise) 1f else -1f
                phase += dt * speed

                val rotSpeedY = when (state) {
                    OrbState.STANDBY -> 0.22f
                    OrbState.LISTENING -> 0.42f
                    OrbState.HEARING_YOU -> 0.56f + smoothedLevel * 0.45f
                    OrbState.WAITING_FOR_REPLY -> 0.34f
                    OrbState.THINKING -> 1.95f
                    OrbState.SPEAKING -> 0.62f + smoothedLevel * 0.55f
                }
                rotY += rotSpeedY * speed * dir * dt
                rotX = 0.22f + sin(phase * 0.38f) * 0.08f

                val targetRadius = when (state) {
                    OrbState.STANDBY -> 1f + if (pulseEnabled) sin(phase * 1.15f) * 0.032f else 0f
                    OrbState.LISTENING -> 1f + smoothedLevel * 0.16f
                    OrbState.HEARING_YOU -> 1.03f + smoothedLevel * 0.24f
                    OrbState.WAITING_FOR_REPLY -> 0.96f + if (pulseEnabled) sin(phase * 2.1f) * 0.035f else 0f
                    OrbState.THINKING -> 0.80f
                    OrbState.SPEAKING -> 1.02f + smoothedLevel * 0.26f + if (pulseEnabled) sin(phase * 5.8f) * 0.025f else 0f
                }
                val targetAlpha = when (state) {
                    OrbState.STANDBY -> 0.62f
                    OrbState.LISTENING -> 0.86f + smoothedLevel * 0.14f
                    OrbState.HEARING_YOU -> 0.96f
                    OrbState.WAITING_FOR_REPLY -> 0.78f
                    OrbState.THINKING -> 0.94f
                    OrbState.SPEAKING -> 1.0f
                }

                val damp = (dt * 7.5f).coerceAtMost(1f)
                smoothedRadius += (targetRadius - smoothedRadius) * damp
                smoothedAlpha += (targetAlpha - smoothedAlpha) * damp
            }
        }
    }

    val primaryColor = if (accentModeEnabled) orbConfig.resolvedPrimary(activeStyle) else dotColor
    val glowColor = if (accentModeEnabled) orbConfig.resolvedGlow(activeStyle) else dotColor

    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .testTag("jarvis_orb")
            .semantics { contentDescription = contentDescriptionText }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val baseRadius = min(size.width, size.height) * 0.34f * orbConfig.sizeScale * smoothedRadius
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            val densityScale = (density / 2.75f).coerceIn(0.75f, 1.45f)

            // During style transition, cross-fade outgoing (shrinking) and incoming (expanding) styles with a burst.
            if (morphProgress < 1f && previousStyle != activeStyle) {
                val outPrimary = if (accentModeEnabled) orbConfig.resolvedPrimary(previousStyle) else dotColor
                val outGlow = if (accentModeEnabled) orbConfig.resolvedGlow(previousStyle) else dotColor
                val outCtx = OrbRenderContext(
                    center = center,
                    baseRadius = baseRadius * (1f - morphProgress * 0.32f),
                    state = state,
                    level = smoothedLevel,
                    phase = phase,
                    rotY = rotY,
                    rotX = rotX,
                    alpha = (smoothedAlpha * (1f - morphProgress)).coerceIn(0f, 1f),
                    primary = outPrimary,
                    glow = outGlow,
                    config = orbConfig,
                    densityScale = densityScale
                )
                drawOrbStyle(this, previousStyle, outCtx)

                val inScale = 0.65f + 0.35f * morphProgress
                val inCtx = OrbRenderContext(
                    center = center,
                    baseRadius = baseRadius * inScale,
                    state = state,
                    level = smoothedLevel,
                    phase = phase,
                    rotY = rotY,
                    rotX = rotX,
                    alpha = (smoothedAlpha * morphProgress).coerceIn(0f, 1f),
                    primary = primaryColor,
                    glow = glowColor,
                    config = orbConfig,
                    densityScale = densityScale
                )
                drawOrbStyle(this, activeStyle, inCtx)
                drawMorphBurst(this, center, baseRadius, morphProgress, primaryColor, glowColor, densityScale)
            } else {
                val ctx = OrbRenderContext(
                    center = center,
                    baseRadius = baseRadius,
                    state = state,
                    level = smoothedLevel,
                    phase = phase,
                    rotY = rotY,
                    rotX = rotX,
                    alpha = smoothedAlpha,
                    primary = primaryColor,
                    glow = glowColor,
                    config = orbConfig,
                    densityScale = densityScale
                )
                drawOrbStyle(this, activeStyle, ctx)
            }
        }

        PersonaTransitionOverlay(
            persona = persona,
            arrivalProgress = arrivalProgress,
            color = primaryColor,
            modifier = Modifier.fillMaxSize()
        )
    }
}

private fun drawOrbStyle(scope: DrawScope, style: OrbStyle, ctx: OrbRenderContext) {
    when (style) {
        OrbStyle.DOT_SPHERE -> DotSphereRenderer.draw(scope, ctx)
        OrbStyle.HEART -> HeartRenderer.draw(scope, ctx)
        OrbStyle.TECH_CORE -> TechCoreRenderer.draw(scope, ctx)
        OrbStyle.HEX_REACTOR -> HexReactorRenderer.draw(scope, ctx)
        OrbStyle.LIGHT_BURST -> LightBurstRenderer.draw(scope, ctx)
        OrbStyle.LIQUID_BLOB -> LiquidBlobRenderer.draw(scope, ctx)
    }
}

private fun drawMorphBurst(
    scope: DrawScope,
    center: Offset,
    baseRadius: Float,
    t: Float,
    primary: Color,
    glow: Color,
    densityScale: Float
) {
    val inv = (1f - t).coerceIn(0f, 1f)
    val ringR = baseRadius * (0.28f + t * 1.15f)
    scope.drawCircle(
        color = primary.copy(alpha = inv * 0.8f),
        radius = ringR,
        center = center,
        style = Stroke(width = (3.0f * inv + 0.6f) * densityScale)
    )
    val count = 14
    for (i in 0 until count) {
        val a = (2f * PI.toFloat() * i / count) + t * 0.4f
        val d1 = baseRadius * (0.35f + t * 0.72f)
        val d2 = d1 + baseRadius * (0.26f * inv)
        scope.drawLine(
            color = (if (i % 2 == 0) primary else glow).copy(alpha = inv * 0.85f),
            start = Offset(center.x + cos(a) * d1, center.y + sin(a) * d1),
            end = Offset(center.x + cos(a) * d2, center.y + sin(a) * d2),
            strokeWidth = 2.0f * densityScale
        )
    }
}
