package com.jarvis.assistant.ui.orb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.persona.Persona
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Custom full-orb activation animation triggered whenever switching personality (especially by voice).
 * Features dual shockwaves, persona-specific geometric crest, glow flash, and floating label.
 */
@Composable
fun PersonaTransitionOverlay(
    persona: Persona,
    displayName: String,
    arrivalProgress: Float,
    color: Color,
    glowColor: Color = color,
    modifier: Modifier = Modifier
) {
    if (arrivalProgress >= 1f) return
    val t = arrivalProgress.coerceIn(0f, 1f)
    val inv = 1f - t
    // Fast rise then smooth fade for the badge text.
    val labelAlpha = when {
        t < 0.22f -> (t / 0.22f)
        t > 0.72f -> ((1f - t) / 0.28f)
        else -> 1f
    }.coerceIn(0f, 1f)

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            val maxR = min(size.width, size.height) * 0.49f

            // Core radial energy flash on handoff.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowColor.copy(alpha = (inv * 0.48f).coerceIn(0f, 1f)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxR * (0.28f + t * 0.85f)
                ),
                radius = maxR * (0.28f + t * 0.85f),
                center = center
            )

            // Primary expanding shockwave ring.
            drawCircle(
                color = color.copy(alpha = (inv * 0.88f).coerceIn(0f, 1f)),
                radius = maxR * (0.14f + t * 0.86f),
                center = center,
                style = Stroke(width = (4.2f * inv + 0.8f))
            )

            // Secondary trailing pulse ring.
            if (t > 0.12f) {
                val t2 = ((t - 0.12f) / 0.88f).coerceIn(0f, 1f)
                val inv2 = 1f - t2
                drawCircle(
                    color = glowColor.copy(alpha = (inv2 * 0.62f).coerceIn(0f, 1f)),
                    radius = maxR * (0.10f + t2 * 0.78f),
                    center = center,
                    style = Stroke(width = (2.4f * inv2 + 0.6f))
                )
            }

            when (persona) {
                Persona.JARVIS -> drawRadialLock(this, center, maxR, t, color, glowColor)
                Persona.MAYA -> drawHeartbeatBloom(this, center, maxR, t, color, glowColor)
                Persona.FRIDAY -> drawReticleSnap(this, center, maxR, t, color, glowColor)
                Persona.ULTRON -> drawHexLock(this, center, maxR, t, color, glowColor)
                Persona.VENOM -> drawSymbioteSurge(this, center, maxR, t, color, glowColor)
            }
        }

        Text(
            text = "ACTIVATING ${displayName.uppercase()}",
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            letterSpacing = 2.6.sp,
            color = color.copy(alpha = labelAlpha),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
        )
    }
}

private fun drawRadialLock(scope: DrawScope, c: Offset, maxR: Float, t: Float, color: Color, glow: Color) {
    val inv = 1f - t
    val r = maxR * (0.86f - t * 0.34f)
    for (i in 0 until 32) {
        val a = (2.0 * PI * i / 32 + t * 0.85).toFloat()
        val p = Offset(c.x + cos(a) * r, c.y + sin(a) * r)
        scope.drawCircle(
            color = (if (i % 2 == 0) color else glow).copy(alpha = inv * 0.95f),
            radius = 2.2f + inv * 2.4f,
            center = p
        )
    }
}

private fun drawHeartbeatBloom(scope: DrawScope, c: Offset, maxR: Float, t: Float, color: Color, glow: Color) {
    val inv = 1f - t
    val scale = maxR * (0.35f + t * 0.52f)
    val path = Path()
    val steps = 48
    for (i in 0..steps) {
        val theta = (2.0 * PI * i / steps).toFloat()
        val hx = 16f * sin(theta) * sin(theta) * sin(theta)
        val hy = -(13f * cos(theta) - 5f * cos(2f * theta) - 2f * cos(3f * theta) - cos(4f * theta))
        val px = c.x + (hx / 18f) * scale
        val py = c.y + (hy / 18f) * scale
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
    scope.drawPath(path, color.copy(alpha = inv * 0.85f), style = Stroke(width = 3.2f * inv + 1f))
    scope.drawCircle(glow.copy(alpha = inv * 0.45f), maxR * (0.20f + t * 0.62f), c, style = Stroke(1.8f))
}

private fun drawReticleSnap(scope: DrawScope, c: Offset, maxR: Float, t: Float, color: Color, glow: Color) {
    val inv = 1f - t
    val span = maxR * (0.94f - t * 0.40f)
    val tick = maxR * 0.16f
    for (i in 0 until 8) {
        val a = (PI / 4.0 * i + t * 0.45).toFloat()
        val start = Offset(c.x + cos(a) * (span - tick), c.y + sin(a) * (span - tick))
        val end = Offset(c.x + cos(a) * span, c.y + sin(a) * span)
        scope.drawLine((if (i % 2 == 0) color else glow).copy(alpha = inv * 0.95f), start, end, strokeWidth = 2.8f)
    }
}

private fun drawHexLock(scope: DrawScope, c: Offset, maxR: Float, t: Float, color: Color, glow: Color) {
    val inv = 1f - t
    for (ring in 0 until 2) {
        val sign = if (ring == 0) 1f else -1f
        val r = maxR * ((if (ring == 0) 0.96f else 0.64f) - t * 0.36f)
        val pts = Array(6) { i ->
            val a = (PI / 3.0 * i + t * 0.85f * sign).toFloat()
            Offset(c.x + cos(a) * r, c.y + sin(a) * r)
        }
        val strokeColor = if (ring == 0) color else glow
        for (i in 0 until 6) {
            scope.drawLine(strokeColor.copy(alpha = inv * 0.92f), pts[i], pts[(i + 1) % 6], strokeWidth = 2.8f - ring)
        }
    }
}

private fun drawSymbioteSurge(scope: DrawScope, c: Offset, maxR: Float, t: Float, color: Color, glow: Color) {
    val inv = 1f - t
    val count = 24
    for (i in 0 until count) {
        val a = (2.0 * PI * i / count + t * 0.65).toFloat()
        val wave = sin(a * 5f + t * 11f) * maxR * 0.11f
        val r1 = maxR * (0.20f + t * 0.48f) + wave
        val r2 = r1 + maxR * 0.24f * inv
        val p1 = Offset(c.x + cos(a) * r1, c.y + sin(a) * r1)
        val p2 = Offset(c.x + cos(a + 0.08f) * r2, c.y + sin(a + 0.08f) * r2)
        scope.drawLine(
            color = (if (i % 2 == 0) color else glow).copy(alpha = inv * 0.9f),
            start = p1,
            end = p2,
            strokeWidth = 3.2f * inv + 1f
        )
    }
}
