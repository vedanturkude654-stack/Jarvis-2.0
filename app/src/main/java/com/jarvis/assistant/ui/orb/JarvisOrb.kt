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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Native Compose Canvas orb hosting all 6 styles, per-personality motion physics,
 * distinct listening/thinking/speaking state animations, and custom personality switching bursts.
 */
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
    personaDisplayName: String = persona.label.replaceFirstChar { it.uppercase() },
    switchTriggerToken: Int = 0,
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
    var lastSwitchToken by remember { mutableStateOf(switchTriggerToken) }
    var arrivalProgress by remember { mutableFloatStateOf(1f) }

    // Smooth cross-morph and short burst whenever active style changes across states or personalities.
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

    // Custom dramatic personality switch animation triggered by persona changes or voice switch token.
    LaunchedEffect(persona, switchTriggerToken) {
        if (persona != lastPersona || switchTriggerToken != lastSwitchToken) {
            lastPersona = persona
            lastSwitchToken = switchTriggerToken
            arrivalProgress = 0f
            val startNanos = withFrameNanos { it }
            val durationNanos = 1_100_000_000L
            while (arrivalProgress < 1f) {
                val now = withFrameNanos { it }
                arrivalProgress = ((now - startNanos).toFloat() / durationNanos).coerceIn(0f, 1f)
            }
        }
    }

    // Personality-tuned motion speed and pulse cadence.
    val personaSpeedMult = when (persona) {
        Persona.JARVIS -> 1.0f
        Persona.MAYA -> 0.85f
        Persona.FRIDAY -> 1.25f
        Persona.ULTRON -> 1.45f
        Persona.VENOM -> 1.55f
    }

    // Core animation loop with optional battery-saver ~28 fps frame throttle.
    LaunchedEffect(
        state,
        persona,
        pulseEnabled,
        orbConfig.animationSpeed,
        orbConfig.micReactionStrength,
        orbConfig.rotateClockwise,
        orbConfig.batterySaver
    ) {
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

                val speed = orbConfig.animationSpeed * personaSpeedMult
                val dir = if (orbConfig.rotateClockwise) 1f else -1f
                phase += dt * speed

                val rotSpeedY = when (state) {
                    OrbState.STANDBY -> 0.22f
                    OrbState.LISTENING -> 0.44f
                    OrbState.HEARING_YOU -> 0.58f + smoothedLevel * 0.48f
                    OrbState.WAITING_FOR_REPLY -> 0.36f
                    OrbState.THINKING -> 2.15f
                    OrbState.SPEAKING -> 0.68f + smoothedLevel * 0.60f
                }
                rotY += rotSpeedY * speed * dir * dt
                rotX = 0.22f + sin(phase * 0.38f) * (if (persona == Persona.VENOM) 0.16f else 0.08f)

                val pulseWave = if (pulseEnabled) when (persona) {
                    Persona.MAYA -> (abs(sin(phase * 2.2f)) * 0.055f) // double-beat heart pulse
                    Persona.ULTRON -> (sin(phase * 3.4f) * 0.025f)   // crisp reactor hum
                    Persona.VENOM -> (sin(phase * 4.2f) * 0.050f)    // wild symbiote surge
                    else -> (sin(phase * 1.3f) * 0.032f)
                } else 0f

                val targetRadius = when (state) {
                    OrbState.STANDBY -> 1f + pulseWave
                    OrbState.LISTENING -> 1f + smoothedLevel * 0.18f + pulseWave * 0.5f
                    OrbState.HEARING_YOU -> 1.04f + smoothedLevel * 0.26f
                    OrbState.WAITING_FOR_REPLY -> 0.96f + pulseWave
                    OrbState.THINKING -> 0.84f + abs(sin(phase * 2.8f)) * 0.06f
                    OrbState.SPEAKING -> 1.03f + smoothedLevel * 0.28f + pulseWave
                }
                val targetAlpha = when (state) {
                    OrbState.STANDBY -> 0.68f
                    OrbState.LISTENING -> 0.88f + smoothedLevel * 0.12f
                    OrbState.HEARING_YOU -> 0.96f
                    OrbState.WAITING_FOR_REPLY -> 0.82f
                    OrbState.THINKING -> 0.95f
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

            if (morphProgress < 1f && previousStyle != activeStyle) {
                val outPrimary = if (accentModeEnabled) orbConfig.resolvedPrimary(previousStyle) else dotColor
                val outGlow = if (accentModeEnabled) orbConfig.resolvedGlow(previousStyle) else dotColor
                drawOrbStyle(
                    this,
                    previousStyle,
                    OrbRenderContext(
                        center, baseRadius * (1f - morphProgress * 0.32f), state, smoothedLevel,
                        phase, rotY, rotX, (smoothedAlpha * (1f - morphProgress)).coerceIn(0f, 1f),
                        outPrimary, outGlow, orbConfig, densityScale
                    )
                )
                drawOrbStyle(
                    this,
                    activeStyle,
                    OrbRenderContext(
                        center, baseRadius * (0.65f + 0.35f * morphProgress), state, smoothedLevel,
                        phase, rotY, rotX, (smoothedAlpha * morphProgress).coerceIn(0f, 1f),
                        primaryColor, glowColor, orbConfig, densityScale
                    )
                )
                drawMorphBurst(this, center, baseRadius, morphProgress, primaryColor, glowColor, densityScale)
            } else {
                drawOrbStyle(
                    this,
                    activeStyle,
                    OrbRenderContext(
                        center, baseRadius, state, smoothedLevel, phase, rotY, rotX,
                        smoothedAlpha, primaryColor, glowColor, orbConfig, densityScale
                    )
                )
            }

            // Distinct per-personality listening, thinking, and speaking ring/wave animations.
            if (state != OrbState.STANDBY) {
                drawPersonaStateSignature(
                    scope = this,
                    persona = persona,
                    state = state,
                    center = center,
                    radius = baseRadius,
                    phase = phase,
                    level = smoothedLevel,
                    primary = primaryColor,
                    glow = glowColor,
                    densityScale = densityScale
                )
            }
        }

        PersonaTransitionOverlay(
            persona = persona,
            displayName = personaDisplayName,
            arrivalProgress = arrivalProgress,
            color = primaryColor,
            glowColor = glowColor,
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

/** Draws each personality's signature animation overlay during listening, thinking, and speaking. */
private fun drawPersonaStateSignature(
    scope: DrawScope,
    persona: Persona,
    state: OrbState,
    center: Offset,
    radius: Float,
    phase: Float,
    level: Float,
    primary: Color,
    glow: Color,
    densityScale: Float
) {
    val isListening = state == OrbState.LISTENING || state == OrbState.HEARING_YOU
    val isThinking = state == OrbState.THINKING || state == OrbState.WAITING_FOR_REPLY
    val outer = radius * 1.18f

    when (persona) {
        Persona.JARVIS -> {
            val count = if (isThinking) 18 else 12
            val sweep = phase * (if (isThinking) 2.6f else 1.2f)
            for (i in 0 until count) {
                val a = (2f * PI.toFloat() * i / count) + sweep
                val amp = if (isListening) (1f + level * 0.25f) else if (isThinking) 0.94f else (1f + abs(sin(phase * 5f + i)) * 0.2f)
                val p = Offset(center.x + cos(a) * outer * amp, center.y + sin(a) * outer * amp)
                scope.drawCircle(primary.copy(alpha = 0.6f), radius = 2.0f * densityScale, center = p)
            }
        }
        Persona.MAYA -> {
            val beat = (abs(sin(phase * if (isThinking) 3.0f else 2.2f))) * 0.14f
            scope.drawCircle(
                color = glow.copy(alpha = 0.42f + beat),
                radius = outer * (0.98f + beat + level * 0.18f),
                center = center,
                style = Stroke(width = 1.8f * densityScale)
            )
            if (isListening || !isThinking) {
                for (i in 0 until 6) {
                    val a = phase * 0.9f + i * (PI.toFloat() / 3f)
                    val p = Offset(center.x + cos(a) * outer * 1.08f, center.y + sin(a) * outer * 1.08f)
                    scope.drawCircle(primary.copy(alpha = 0.72f), radius = (2.6f + level * 2.2f) * densityScale, center = p)
                }
            }
        }
        Persona.FRIDAY -> {
            val segments = if (isThinking) 8 else 16
            val spin = phase * (if (isThinking) 3.4f else 1.5f)
            for (i in 0 until segments) {
                val a = (2f * PI.toFloat() * i / segments) + spin
                val bar = (if (isListening) 0.08f + level * 0.22f else if (isThinking) 0.14f else 0.08f + abs(sin(phase * 8f + i * 0.9f)) * 0.24f) * radius
                val p1 = Offset(center.x + cos(a) * outer, center.y + sin(a) * outer)
                val p2 = Offset(center.x + cos(a) * (outer + bar), center.y + sin(a) * (outer + bar))
                scope.drawLine((if (i % 2 == 0) primary else glow).copy(alpha = 0.85f), p1, p2, strokeWidth = 2.4f * densityScale)
            }
        }
        Persona.ULTRON -> {
            val spin = phase * (if (isThinking) -3.2f else 1.1f)
            val pts = Array(6) { i ->
                val a = (PI.toFloat() / 3f * i) + spin
                val r = outer * (1f + if (isListening) level * 0.16f else if (isThinking) 0.05f else abs(sin(phase * 6f)) * 0.12f)
                Offset(center.x + cos(a) * r, center.y + sin(a) * r)
            }
            for (i in 0 until 6) {
                scope.drawLine(primary.copy(alpha = 0.78f), pts[i], pts[(i + 1) % 6], strokeWidth = 2.2f * densityScale)
            }
        }
        Persona.VENOM -> {
            val tendrils = if (isThinking) 10 else 14
            for (i in 0 until tendrils) {
                val a = (2f * PI.toFloat() * i / tendrils) + phase * (if (isThinking) 2.9f else 1.8f)
                val wobble = sin(phase * 6f + i * 1.4f) * radius * (if (isListening) 0.10f else 0.18f)
                val p1 = Offset(center.x + cos(a) * (radius * 0.95f), center.y + sin(a) * (radius * 0.95f))
                val p2 = Offset(center.x + cos(a + 0.16f) * (outer + wobble + level * radius * 0.2f), center.y + sin(a + 0.16f) * (outer + wobble + level * radius * 0.2f))
                scope.drawLine((if (i % 2 == 0) primary else glow).copy(alpha = 0.75f), p1, p2, strokeWidth = 2.4f * densityScale)
            }
        }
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
