package com.jarvis.assistant.ui.orb.renderers

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.jarvis.assistant.ui.orb.FibonacciSphere
import com.jarvis.assistant.ui.orb.OrbParticlePainter
import com.jarvis.assistant.ui.orb.OrbRenderContext
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.ui.orb.ParticleShape
import com.jarvis.assistant.ui.orb.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Style 1: White rotating 3D Fibonacci sphere of dots with optional rings and glow. */
object DotSphereRenderer {

    fun draw(scope: DrawScope, ctx: OrbRenderContext) {
        OrbParticlePainter.drawRadialGlow(
            scope = scope,
            center = ctx.center,
            radius = ctx.baseRadius * 1.48f,
            color = ctx.glow,
            strength = ctx.config.glowStrength,
            alpha = ctx.alpha
        )

        // Optional thin orbital rings around the sphere.
        if (ctx.config.showRings && ctx.config.ringCount > 0) {
            val rings = ctx.config.ringCount.coerceAtMost(6)
            for (i in 0 until rings) {
                val r = ctx.baseRadius * (1.12f + i * 0.095f)
                val ringAlpha = (ctx.alpha * (0.28f - i * 0.03f)).coerceIn(0.06f, 0.35f)
                scope.drawCircle(
                    color = ctx.primary.copy(alpha = ringAlpha),
                    radius = r,
                    center = ctx.center,
                    style = Stroke(width = 1.2f * ctx.densityScale)
                )
            }
        }

        if (!ctx.config.showParticles) {
            scope.drawCircle(
                color = ctx.primary.copy(alpha = (ctx.alpha * 0.4f).coerceIn(0f, 1f)),
                radius = ctx.baseRadius,
                center = ctx.center,
                style = Stroke(width = 2.0f * ctx.densityScale)
            )
            return
        }

        val points = FibonacciSphere.points
        val stride = when {
            ctx.effectiveParticleFactor >= 1.2f -> 1
            ctx.effectiveParticleFactor >= 0.7f -> 1
            ctx.effectiveParticleFactor >= 0.42f -> 2
            else -> 3
        }
        val maxDots = (points.size * (ctx.effectiveParticleFactor / 1.15f).coerceIn(0.25f, 1f)).toInt()
        val shape = ctx.config.particleShape
        var drawn = 0
        var i = 0
        while (i < points.size && drawn < maxDots) {
            val p = points[i]
            val radialBoost = when (ctx.state) {
                OrbState.LISTENING -> 1f + ctx.level * 0.16f * (1f - abs(p.y) * 0.35f)
                OrbState.HEARING_YOU -> 1f + ctx.level * 0.28f * (1f - abs(p.y))
                OrbState.SPEAKING -> {
                    val wave = sin(ctx.phase * 8.5f + p.y * 5f) * 0.045f
                    1f + ctx.level * 0.24f + wave * (0.4f + ctx.level)
                }
                else -> 1f
            }
            val scaled = Vec3(p.x * radialBoost, p.y * radialBoost, p.z * radialBoost)
            val proj = FibonacciSphere.project(
                scaled,
                ctx.rotY,
                ctx.rotX,
                ctx.center.x,
                ctx.center.y,
                ctx.baseRadius
            )
            val depthAlpha = (0.18f + proj.depth * 0.82f) * ctx.alpha
            val baseDot = (1.0f + proj.depth * 1.55f) * ctx.densityScale.coerceIn(0.85f, 1.35f)
            val dotRadius = when (ctx.state) {
                OrbState.SPEAKING -> baseDot * (1f + ctx.level * 0.45f)
                OrbState.HEARING_YOU -> baseDot * (1f + ctx.level * 0.25f)
                else -> baseDot
            }
            val useShape = if (shape == ParticleShape.DOT || drawn % 4 == 0) shape else ParticleShape.DOT
            OrbParticlePainter.drawParticle(
                scope = scope,
                shape = useShape,
                center = Offset(proj.x, proj.y),
                radius = dotRadius,
                color = ctx.primary.copy(alpha = depthAlpha.coerceIn(0.05f, 1f)),
                rotationRad = ctx.rotY + i * 0.1f
            )
            drawn++
            i += stride
        }

        // Extra subtle orbiting accent dots when user boosts particle amount above 1.1.
        if (ctx.effectiveParticleFactor > 1.1f) {
            val extras = 14
            for (k in 0 until extras) {
                val a = ctx.rotY * 0.8f + (2f * PI.toFloat() * k / extras)
                val r = ctx.baseRadius * (1.22f + sin(ctx.phase * 2f + k) * 0.05f)
                val pos = Offset(ctx.center.x + cos(a) * r, ctx.center.y + sin(a) * r)
                OrbParticlePainter.drawParticle(
                    scope = scope,
                    shape = shape,
                    center = pos,
                    radius = 2.0f * ctx.densityScale,
                    color = ctx.glow.copy(alpha = (ctx.alpha * 0.7f).coerceIn(0f, 1f)),
                    rotationRad = a
                )
            }
        }
    }
}
