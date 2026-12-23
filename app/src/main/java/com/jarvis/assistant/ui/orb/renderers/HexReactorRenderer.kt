package com.jarvis.assistant.ui.orb.renderers

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.jarvis.assistant.ui.orb.OrbParticlePainter
import com.jarvis.assistant.ui.orb.OrbRenderContext
import com.jarvis.assistant.ui.orb.ParticleShape
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Style 4: Red glowing hexagon reactor with broken counter-rotating arcs and flying sparks. */
object HexReactorRenderer {

    fun draw(scope: DrawScope, ctx: OrbRenderContext) {
        val c = ctx.center
        val rBase = ctx.baseRadius

        OrbParticlePainter.drawRadialGlow(
            scope = scope,
            center = c,
            radius = rBase * 1.56f,
            color = ctx.glow,
            strength = (ctx.config.glowStrength * 1.15f).coerceAtMost(1f),
            alpha = ctx.alpha
        )

        // Broken counter-rotating outer arcs.
        if (ctx.config.showRings && ctx.config.ringCount > 0) {
            val rings = ctx.config.ringCount.coerceAtMost(6)
            for (idx in 0 until rings) {
                val r = rBase * (0.95f + idx * 0.13f + ctx.level * 0.05f)
                val arcCount = 4 + (idx % 2) * 2
                val sweep = (360f / arcCount) * 0.48f
                val step = 360f / arcCount
                val deg = Math.toDegrees((ctx.rotY * (if (idx % 2 == 0) 1.05f else -0.82f)).toDouble()).toFloat()
                val topLeft = Offset(c.x - r, c.y - r)
                val arcSize = Size(r * 2f, r * 2f)
                for (aIdx in 0 until arcCount) {
                    scope.drawArc(
                        color = (if (aIdx % 2 == 0) ctx.primary else ctx.glow)
                            .copy(alpha = (ctx.alpha * (0.85f - idx * 0.11f)).coerceIn(0.18f, 0.95f)),
                        startAngle = deg + aIdx * step,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = (2.6f - idx * 0.25f).coerceAtLeast(1.1f) * ctx.densityScale)
                    )
                }
            }
        }

        // Layered glowing hexagon core.
        val layers = 3
        for (layer in 1..layers) {
            val hexR = rBase * (0.28f * layer + ctx.level * 0.05f * layer)
            val rot = ctx.rotY * (if (layer % 2 == 0) -0.75f else 0.55f)
            val pts = Array(6) { i ->
                val a = rot + (PI.toFloat() / 3f) * i
                Offset(c.x + cos(a) * hexR, c.y + sin(a) * hexR)
            }
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until 6) lineTo(pts[i].x, pts[i].y)
                close()
            }
            if (layer == 1) {
                scope.drawPath(path, ctx.primary.copy(alpha = (0.42f * ctx.alpha).coerceIn(0f, 0.8f)))
                scope.drawPath(path, Color.White.copy(alpha = (0.55f * ctx.alpha).coerceIn(0f, 0.8f)), style = Stroke(1.6f * ctx.densityScale))
            } else {
                scope.drawPath(
                    path,
                    ctx.primary.copy(alpha = (ctx.alpha * (0.95f - layer * 0.12f)).coerceIn(0.25f, 1f)),
                    style = Stroke(width = (if (layer == 2) 2.8f else 2.0f) * ctx.densityScale)
                )
            }
            pts.forEach { p ->
                scope.drawCircle(
                    color = Color.White.copy(alpha = (0.75f * ctx.alpha).coerceIn(0f, 1f)),
                    radius = (1.8f + layer * 0.5f) * ctx.densityScale,
                    center = p
                )
            }
        }

        // Sparks radiating out from reactor vertices.
        if (ctx.config.showParticles) {
            val count = (18 * ctx.effectiveParticleFactor).toInt().coerceIn(4, 32)
            val sparkShape = if (ctx.config.particleShape == ParticleShape.DOT) ParticleShape.SPARK else ctx.config.particleShape
            for (i in 0 until count) {
                val seed = i * 2.399f
                val life = ((ctx.phase * (0.65f + (i % 4) * 0.18f) + seed * 0.13f) % 1f)
                val angle = ctx.rotY * 0.45f + (2f * PI.toFloat() * i / count)
                val dist = rBase * (0.52f + life * 0.92f + ctx.level * 0.12f)
                val p = Offset(c.x + cos(angle) * dist, c.y + sin(angle) * dist)
                val fade = (1f - life).coerceIn(0f, 1f)
                OrbParticlePainter.drawParticle(
                    scope = scope,
                    shape = sparkShape,
                    center = p,
                    radius = (2.4f + fade * 2.2f) * ctx.densityScale,
                    color = (if (i % 3 == 0) Color.White else ctx.glow).copy(alpha = (fade * ctx.alpha).coerceIn(0f, 1f)),
                    rotationRad = angle
                )
            }
        }
    }
}
