package com.jarvis.assistant.ui.orb

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.jarvis.assistant.persona.Persona
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Draws a crisp flat arrival shockwave/geometry burst (no glow or gradients) during persona handoffs. */
@Composable
fun PersonaTransitionOverlay(
    persona: Persona,
    arrivalProgress: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    if (arrivalProgress >= 1f) return
    val t = arrivalProgress.coerceIn(0f, 1f)
    val inv = 1f - t

    Canvas(modifier = modifier) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        val maxR = min(size.width, size.height) * 0.48f

        // Expanding transition ring sweeping across the canvas.
        drawCircle(
            color = color.copy(alpha = (inv * 0.72f).coerceIn(0f, 1f)),
            radius = maxR * (0.18f + t * 0.82f),
            center = center,
            style = Stroke(width = (3.0f * inv).coerceAtLeast(0.8f))
        )

        when (persona) {
            Persona.JARVIS -> drawRadialLock(this, center, maxR, t, color)
            Persona.MAYA -> drawHeartbeatBloom(this, center, maxR, t, color)
            Persona.FRIDAY -> drawReticleSnap(this, center, maxR, t, color)
            Persona.ULTRON -> drawHexLock(this, center, maxR, t, color)
            Persona.VENOM -> drawSymbioteSurge(this, center, maxR, t, color)
        }
    }
}

private fun drawRadialLock(scope: DrawScope, c: Offset, maxR: Float, t: Float, color: Color) {
    val inv = 1f - t
    val r = maxR * (0.78f - t * 0.28f)
    for (i in 0 until 24) {
        val a = (2.0 * PI * i / 24).toFloat()
        val p = Offset(c.x + cos(a) * r, c.y + sin(a) * r)
        scope.drawCircle(color.copy(alpha = inv * 0.9f), radius = 2.0f + inv * 1.5f, center = p)
    }
}

private fun drawHeartbeatBloom(scope: DrawScope, c: Offset, maxR: Float, t: Float, color: Color) {
    val inv = 1f - t
    val r1 = maxR * (0.15f + t * 0.55f)
    val r2 = maxR * (0.10f + (t - 0.15f).coerceAtLeast(0f) * 0.65f)
    scope.drawCircle(color.copy(alpha = inv * 0.65f), r1, c, style = Stroke(2.2f))
    if (t > 0.15f) {
        scope.drawCircle(color.copy(alpha = inv * 0.45f), r2, c, style = Stroke(1.4f))
    }
}

private fun drawReticleSnap(scope: DrawScope, c: Offset, maxR: Float, t: Float, color: Color) {
    val inv = 1f - t
    val span = maxR * (0.85f - t * 0.32f)
    val tick = maxR * 0.12f
    for (i in 0 until 4) {
        val a = (PI / 2.0 * i).toFloat()
        val start = Offset(c.x + cos(a) * (span - tick), c.y + sin(a) * (span - tick))
        val end = Offset(c.x + cos(a) * span, c.y + sin(a) * span)
        scope.drawLine(color.copy(alpha = inv * 0.95f), start, end, strokeWidth = 2.4f)
    }
}

private fun drawHexLock(scope: DrawScope, c: Offset, maxR: Float, t: Float, color: Color) {
    val inv = 1f - t
    val r = maxR * (0.90f - t * 0.40f)
    val pts = Array(6) { i ->
        val a = (PI / 3.0 * i + t * 0.55f).toFloat()
        Offset(c.x + cos(a) * r, c.y + sin(a) * r)
    }
    for (i in 0 until 6) {
        scope.drawLine(color.copy(alpha = inv * 0.9f), pts[i], pts[(i + 1) % 6], strokeWidth = 2.0f)
    }
}

private fun drawSymbioteSurge(scope: DrawScope, c: Offset, maxR: Float, t: Float, color: Color) {
    val inv = 1f - t
    val count = 18
    for (i in 0 until count) {
        val a = (2.0 * PI * i / count + t * 0.4).toFloat()
        val wave = sin(a * 4f + t * 8f) * maxR * 0.08f
        val r = maxR * (0.28f + t * 0.55f) + wave
        val p = Offset(c.x + cos(a) * r, c.y + sin(a) * r)
        scope.drawCircle(color.copy(alpha = inv * 0.85f), radius = 2.8f + inv * 2.2f, center = p)
    }
}
