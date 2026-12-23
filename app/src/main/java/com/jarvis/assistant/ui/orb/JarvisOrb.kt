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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.jarvis.assistant.persona.Persona
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/** Native Compose Canvas persona visualizer with damped state motion and 580 ms arrival handoff animation. */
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
    modifier: Modifier = Modifier
) {
    var rotY by remember { mutableFloatStateOf(0f) }
    var rotX by remember { mutableFloatStateOf(0.22f) }
    var phase by remember { mutableFloatStateOf(0f) }
    var smoothedLevel by remember { mutableFloatStateOf(0f) }
    var smoothedRadius by remember { mutableFloatStateOf(1f) }
    var smoothedAlpha by remember { mutableFloatStateOf(0.42f) }
    var lastPersona by remember { mutableStateOf(persona) }
    var arrivalProgress by remember { mutableFloatStateOf(1f) }

    val targetColor = if (accentModeEnabled) persona.accentColor else dotColor
    val shape = if (accentModeEnabled) persona.shape else VisualizerShape.PARTICLE_SPHERE

    // Trigger a 580 ms arriving animation on every persona handoff.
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

    LaunchedEffect(state, pulseEnabled) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = frameNanos

                val rawLevel = if (pulseEnabled) audioLevel.coerceIn(0f, 1f) else 0f
                smoothedLevel += (rawLevel - smoothedLevel) * (dt * 12f).coerceAtMost(1f)
                phase += dt

                val rotSpeedY = when (state) {
                    OrbState.STANDBY -> 0.18f
                    OrbState.LISTENING -> 0.34f
                    OrbState.HEARING_YOU -> 0.48f + smoothedLevel * 0.4f
                    OrbState.WAITING_FOR_REPLY -> 0.30f
                    OrbState.THINKING -> 1.65f
                    OrbState.SPEAKING -> 0.56f + smoothedLevel * 0.45f
                }
                rotY += rotSpeedY * dt
                rotX = 0.22f + sin(phase * 0.38f) * 0.08f

                val targetRadius = when (state) {
                    OrbState.STANDBY -> 1f + if (pulseEnabled) sin(phase * 1.15f) * 0.025f else 0f
                    OrbState.LISTENING -> 1f + smoothedLevel * 0.16f
                    OrbState.HEARING_YOU -> 1.03f + smoothedLevel * 0.22f
                    OrbState.WAITING_FOR_REPLY -> 0.96f + if (pulseEnabled) sin(phase * 2.1f) * 0.03f else 0f
                    OrbState.THINKING -> 0.72f
                    OrbState.SPEAKING -> 1.02f + smoothedLevel * 0.26f + if (pulseEnabled) sin(phase * 6.0f) * 0.02f else 0f
                }
                val targetAlpha = when (state) {
                    OrbState.STANDBY -> 0.42f
                    OrbState.LISTENING -> 0.78f + smoothedLevel * 0.16f
                    OrbState.HEARING_YOU -> 0.92f
                    OrbState.WAITING_FOR_REPLY -> 0.65f
                    OrbState.THINKING -> 0.86f
                    OrbState.SPEAKING -> 0.98f
                }

                val damp = (dt * 7.5f).coerceAtMost(1f)
                smoothedRadius += (targetRadius - smoothedRadius) * damp
                smoothedAlpha += (targetAlpha - smoothedAlpha) * damp
            }
        }
    }

    // Brief collapse/expand curve during persona arrival.
    val arrivalScale = if (arrivalProgress < 1f) {
        0.55f + 0.45f * arrivalProgress
    } else {
        1f
    }
    val arrivalAlpha = if (arrivalProgress < 1f) {
        (0.25f + 0.75f * arrivalProgress).coerceIn(0f, 1f)
    } else {
        1f
    }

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
            val baseRadius = min(size.width, size.height) * 0.34f * smoothedRadius * arrivalScale
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            val effectiveAlpha = smoothedAlpha * arrivalAlpha
            val densityScale = density / 2.75f

            when (shape) {
                VisualizerShape.PARTICLE_SPHERE -> {
                    val points = FibonacciSphere.points
                    val activeLevel = smoothedLevel
                    for (i in points.indices) {
                        val p = points[i]
                        val radialBoost = when (state) {
                            OrbState.LISTENING -> 1f + activeLevel * 0.14f * (1f - abs(p.y) * 0.35f)
                            OrbState.HEARING_YOU -> 1f + activeLevel * 0.26f * (1f - abs(p.y))
                            OrbState.SPEAKING -> {
                                val wave = sin(phase * 9f + p.y * 5f) * 0.04f
                                1f + activeLevel * 0.22f + wave * (0.4f + activeLevel)
                            }
                            else -> 1f
                        }
                        val scaledPoint = Vec3(p.x * radialBoost, p.y * radialBoost, p.z * radialBoost)
                        val proj = FibonacciSphere.project(scaledPoint, rotY, rotX, center.x, center.y, baseRadius)
                        val depthAlpha = (0.20f + proj.depth * 0.80f) * effectiveAlpha
                        val baseDot = (0.95f + proj.depth * 1.45f) * densityScale.coerceIn(0.85f, 1.35f)
                        val dotRadius = when (state) {
                            OrbState.SPEAKING -> baseDot * (1f + activeLevel * 0.48f)
                            OrbState.HEARING_YOU -> baseDot * (1f + activeLevel * 0.24f)
                            else -> baseDot
                        }
                        drawCircle(
                            color = targetColor.copy(alpha = depthAlpha.coerceIn(0.05f, 1f)),
                            radius = dotRadius,
                            center = Offset(proj.x, proj.y)
                        )
                    }
                }
                VisualizerShape.HEART_PULSE -> PersonaShapes.drawHeartPulse(
                    this, center, baseRadius, targetColor, effectiveAlpha, phase, smoothedLevel
                )
                VisualizerShape.HUD_RINGS -> PersonaShapes.drawHudRings(
                    this, center, baseRadius, targetColor, effectiveAlpha, rotY, smoothedLevel
                )
                VisualizerShape.HEX_CORE -> PersonaShapes.drawHexCore(
                    this, center, baseRadius, targetColor, effectiveAlpha, rotY, smoothedLevel
                )
                VisualizerShape.ORGANIC_BLOB -> PersonaShapes.drawOrganicBlob(
                    this, center, baseRadius, targetColor, effectiveAlpha, phase, smoothedLevel
                )
            }
        }

        PersonaTransitionOverlay(
            persona = persona,
            arrivalProgress = arrivalProgress,
            color = targetColor,
            modifier = Modifier.fillMaxSize()
        )
    }
}
