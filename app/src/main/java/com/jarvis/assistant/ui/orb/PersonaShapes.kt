package com.jarvis.assistant.ui.orb

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Procedural monochrome/accent visualizers for optional persona shapes. */
object PersonaShapes {

    fun drawHeartPulse(
        scope: DrawScope,
        center: Offset,
        baseRadius: Float,
        color: Color,
        alphaScale: Float,
        phase: Float,
        level: Float
    ) {
        val count = 180
        val pulse = 1f + sin(phase * 2.2f) * 0.04f + level * 0.18f
        val scale = (baseRadius / 18f) * pulse
        for (i in 0 until count) {
            val t = (2.0 * PI * i / count).toFloat()
            val hx = 16f * sin(t) * sin(t) * sin(t)
            val hy = -(13f * cos(t) - 5f * cos(2f * t) - 2f * cos(3f * t) - cos(4f * t))
            val ringMod = if (i % 3 == 0) 0.78f else 1f
            val x = center.x + hx * scale * ringMod
            val y = center.y + hy * scale * ringMod
            val dotR = (if (i % 3 == 0) 1.5f else 2.2f) * (1f + level * 0.35f)
            val alpha = (alphaScale * (if (i % 3 == 0) 0.5f else 0.9f)).coerceIn(0f, 1f)
            scope.drawCircle(color.copy(alpha = alpha), dotR, Offset(x, y))
        }
    }

    fun drawHudRings(
        scope: DrawScope,
        center: Offset,
        baseRadius: Float,
        color: Color,
        alphaScale: Float,
        rotY: Float,
        level: Float
    ) {
        val ringRadii = floatArrayOf(0.55f, 0.78f, 1.0f, 1.15f + level * 0.14f)
        ringRadii.forEachIndexed { idx, factor ->
            val r = baseRadius * factor
            val strokeWidth = if (idx == 2) 2.2f else 1.3f
            scope.drawCircle(
                color = color.copy(alpha = (alphaScale * (0.35f + idx * 0.15f)).coerceIn(0f, 1f)),
                radius = r,
                center = center,
                style = Stroke(width = strokeWidth)
            )
            val tickCount = 12 + idx * 6
            val dir = if (idx % 2 == 0) 1f else -1f
            for (k in 0 until tickCount) {
                val angle = rotY * dir * (0.6f + idx * 0.25f) + (2f * PI.toFloat() * k / tickCount)
                val tx = center.x + cos(angle) * r
                val ty = center.y + sin(angle) * r
                val dotR = if (k % 3 == 0) 2.4f + level * 1.4f else 1.3f
                scope.drawCircle(
                    color = color.copy(alpha = alphaScale.coerceIn(0f, 1f)),
                    radius = dotR,
                    center = Offset(tx, ty)
                )
            }
        }
    }

    fun drawHexCore(
        scope: DrawScope,
        center: Offset,
        baseRadius: Float,
        color: Color,
        alphaScale: Float,
        rotY: Float,
        level: Float
    ) {
        val layers = 4
        for (layer in 1..layers) {
            val r = baseRadius * (layer * 0.28f + level * 0.05f * layer)
            val rot = rotY * (if (layer % 2 == 0) 0.8f else -0.55f)
            val pts = Array(6) { i ->
                val a = rot + (PI.toFloat() / 3f) * i
                Offset(center.x + cos(a) * r, center.y + sin(a) * r)
            }
            for (i in 0 until 6) {
                val a = pts[i]
                val b = pts[(i + 1) % 6]
                scope.drawLine(
                    color = color.copy(alpha = (alphaScale * (0.3f + layer * 0.16f)).coerceIn(0f, 1f)),
                    start = a,
                    end = b,
                    strokeWidth = if (layer == layers) 2f else 1.2f
                )
                scope.drawCircle(
                    color = color.copy(alpha = alphaScale.coerceIn(0f, 1f)),
                    radius = (1.6f + layer * 0.45f) * (1f + level * 0.25f),
                    center = a
                )
            }
        }
    }

    fun drawOrganicBlob(
        scope: DrawScope,
        center: Offset,
        baseRadius: Float,
        color: Color,
        alphaScale: Float,
        phase: Float,
        level: Float
    ) {
        val rings = 6
        for (ring in 1..rings) {
            val t = ring.toFloat() / rings
            val dots = 24 + ring * 10
            val ringR = baseRadius * (0.25f + t * 0.82f)
            for (i in 0 until dots) {
                val angle = (2f * PI.toFloat() * i / dots) + phase * 0.35f * (if (ring % 2 == 0) 1f else -1f)
                val wobble = sin(angle * 3f + phase * 1.4f + ring) * (0.08f + level * 0.14f) +
                    cos(angle * 5f - phase * 1.1f) * (0.04f + level * 0.08f)
                val r = ringR * (1f + wobble)
                val px = center.x + cos(angle) * r
                val py = center.y + sin(angle) * r
                val size = (1.2f + sqrt(t) * 1.6f) * (1f + level * 0.3f)
                scope.drawCircle(
                    color = color.copy(alpha = (alphaScale * (0.25f + t * 0.7f)).coerceIn(0f, 1f)),
                    radius = size,
                    center = Offset(px, py)
                )
            }
        }
    }
}
