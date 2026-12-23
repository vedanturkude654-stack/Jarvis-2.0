package com.jarvis.assistant.ui.orb

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Shared frame parameters passed to every Compose Canvas orb renderer. */
data class OrbRenderContext(
    val center: Offset,
    val baseRadius: Float,
    val state: OrbState,
    val level: Float,
    val phase: Float,
    val rotY: Float,
    val rotX: Float,
    val alpha: Float,
    val primary: Color,
    val glow: Color,
    val config: OrbConfig,
    val densityScale: Float
) {
    /** Effective particle multiplier factoring in battery saver mode. */
    val effectiveParticleFactor: Float
        get() = config.particleAmount * (if (config.batterySaver) 0.45f else 1f)

    /** Direction sign (+1 clockwise, -1 counter-clockwise). */
    val dir: Float
        get() = if (config.rotateClockwise) 1f else -1f
}

/** Shared Canvas helpers for radial glow halos and DOT / HEART / STAR / SPARK particles. */
object OrbParticlePainter {

    fun drawRadialGlow(
        scope: DrawScope,
        center: Offset,
        radius: Float,
        color: Color,
        strength: Float,
        alpha: Float
    ) {
        if (strength <= 0.01f || alpha <= 0.01f || radius <= 1f) return
        val peak = (strength * 0.46f * alpha).coerceIn(0f, 0.72f)
        val brush = Brush.radialGradient(
            colors = listOf(
                color.copy(alpha = peak),
                color.copy(alpha = peak * 0.32f),
                Color.Transparent
            ),
            center = center,
            radius = radius
        )
        scope.drawCircle(brush = brush, radius = radius, center = center)
    }

    fun drawParticle(
        scope: DrawScope,
        shape: ParticleShape,
        center: Offset,
        radius: Float,
        color: Color,
        rotationRad: Float = 0f
    ) {
        if (radius <= 0.2f || color.alpha <= 0.01f) return
        when (shape) {
            ParticleShape.DOT -> scope.drawCircle(color = color, radius = radius, center = center)
            ParticleShape.HEART -> drawMiniHeart(scope, center, radius * 1.45f, color)
            ParticleShape.STAR -> drawStar(scope, center, radius * 1.55f, color, rotationRad)
            ParticleShape.SPARK -> drawSpark(scope, center, radius * 1.85f, color, rotationRad)
        }
    }

    fun drawMiniHeart(scope: DrawScope, center: Offset, size: Float, color: Color) {
        val path = Path().apply {
            val s = size * 0.55f
            moveTo(center.x, center.y + s * 0.9f)
            cubicTo(
                center.x - s * 1.5f, center.y + s * 0.05f,
                center.x - s * 1.25f, center.y - s * 1.15f,
                center.x, center.y - s * 0.42f
            )
            cubicTo(
                center.x + s * 1.25f, center.y - s * 1.15f,
                center.x + s * 1.5f, center.y + s * 0.05f,
                center.x, center.y + s * 0.9f
            )
            close()
        }
        scope.drawPath(path = path, color = color)
    }

    private fun drawStar(scope: DrawScope, center: Offset, outerR: Float, color: Color, rot: Float) {
        val innerR = outerR * 0.44f
        val path = Path()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outerR else innerR
            val a = rot - (PI.toFloat() / 2f) + (PI.toFloat() * i / 5f)
            val x = center.x + cos(a) * r
            val y = center.y + sin(a) * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        scope.drawPath(path = path, color = color)
    }

    private fun drawSpark(scope: DrawScope, center: Offset, len: Float, color: Color, rot: Float) {
        val path = Path()
        val mid = len * 0.24f
        for (i in 0 until 8) {
            val r = if (i % 2 == 0) len else mid
            val a = rot + (PI.toFloat() * i / 4f)
            val x = center.x + cos(a) * r
            val y = center.y + sin(a) * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        scope.drawPath(path = path, color = color)
    }
}
