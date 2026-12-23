package com.jarvis.assistant.ui.orb.renderers

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.jarvis.assistant.ui.orb.OrbParticlePainter
import com.jarvis.assistant.ui.orb.OrbRenderContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Style 3: Cyan tactical core with segmented rings, sweeping scan line, crosshairs, and particles. */
object TechCoreRenderer {

    fun draw(scope: DrawScope, ctx: OrbRenderContext) {
        val c = ctx.center
        val rBase = ctx.baseRadius

        OrbParticlePainter.drawRadialGlow(
            scope = scope,
            center = c,
            radius = rBase * 1.48f,
            color = ctx.glow,
            strength = ctx.config.glowStrength,
            alpha = ctx.alpha
        )

        // Core disc and pulsing inner reticle.
        val coreR = rBase * (0.30f + ctx.level * 0.12f)
        scope.drawCircle(
            color = ctx.primary.copy(alpha = (0.28f * ctx.alpha).coerceIn(0f, 1f)),
            radius = coreR * 1.35f,
            center = c
        )
        scope.drawCircle(
            color = ctx.primary.copy(alpha = (0.92f * ctx.alpha).coerceIn(0f, 1f)),
            radius = coreR,
            center = c,
            style = Stroke(width = 2.6f * ctx.densityScale)
        )
        scope.drawCircle(
            color = Color.White.copy(alpha = (0.75f * ctx.alpha).coerceIn(0f, 1f)),
            radius = coreR * 0.38f,
            center = c
        )

        // Precision crosshairs spanning the inner field.
        val crossOuter = rBase * 1.08f
        val crossGap = coreR * 1.25f
        val crossColor = ctx.primary.copy(alpha = (0.55f * ctx.alpha).coerceIn(0f, 1f))
        val crossStroke = 1.3f * ctx.densityScale
        scope.drawLine(crossColor, Offset(c.x - crossOuter, c.y), Offset(c.x - crossGap, c.y), crossStroke)
        scope.drawLine(crossColor, Offset(c.x + crossGap, c.y), Offset(c.x + crossOuter, c.y), crossStroke)
        scope.drawLine(crossColor, Offset(c.x, c.y - crossOuter), Offset(c.x, c.y - crossGap), crossStroke)
        scope.drawLine(crossColor, Offset(c.x, c.y + crossGap), Offset(c.x, c.y + crossOuter), crossStroke)

        // Segmented rotating rings.
        if (ctx.config.showRings && ctx.config.ringCount > 0) {
            val rings = ctx.config.ringCount.coerceAtMost(6)
            for (idx in 0 until rings) {
                val r = rBase * (0.56f + idx * 0.145f + ctx.level * 0.04f)
                val segs = 3 + (idx % 3)
                val sweep = (360f / segs) * 0.62f
                val step = 360f / segs
                val spinDeg = Math.toDegrees((ctx.rotY * (if (idx % 2 == 0) 0.9f else -0.7f)).toDouble()).toFloat()
                val ringAlpha = (ctx.alpha * (0.85f - idx * 0.10f)).coerceIn(0.22f, 0.95f)
                val topLeft = Offset(c.x - r, c.y - r)
                val arcSize = Size(r * 2f, r * 2f)
                for (s in 0 until segs) {
                    scope.drawArc(
                        color = (if (idx % 2 == 0) ctx.primary else ctx.glow).copy(alpha = ringAlpha),
                        startAngle = spinDeg + s * step,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = (if (idx == 1) 3.0f else 1.8f) * ctx.densityScale)
                    )
                }
            }
        }

        // Sweeping horizontal scan line constrained inside the tech circle.
        val scanLimit = rBase * 0.96f
        val scanOffset = sin(ctx.phase * 1.9f) * scanLimit * 0.85f
        val halfChord = sqrt((scanLimit * scanLimit - scanOffset * scanOffset).coerceAtLeast(0f))
        scope.drawLine(
            color = ctx.primary.copy(alpha = (0.78f * ctx.alpha).coerceIn(0f, 1f)),
            start = Offset(c.x - halfChord, c.y + scanOffset),
            end = Offset(c.x + halfChord, c.y + scanOffset),
            strokeWidth = 1.9f * ctx.densityScale
        )

        // Orbiting telemetry particles.
        if (ctx.config.showParticles) {
            val count = (20 * ctx.effectiveParticleFactor).toInt().coerceIn(4, 36)
            for (i in 0 until count) {
                val track = i % 3
                val orbitR = rBase * (0.68f + track * 0.22f + ctx.level * 0.06f)
                val speed = if (track % 2 == 0) 0.85f else -0.65f
                val a = ctx.rotY * speed + (2f * PI.toFloat() * i / count)
                val p = Offset(c.x + cos(a) * orbitR, c.y + sin(a) * orbitR)
                val sz = (1.6f + (i % 3) * 0.85f) * ctx.densityScale * (1f + ctx.level * 0.25f)
                OrbParticlePainter.drawParticle(
                    scope = scope,
                    shape = ctx.config.particleShape,
                    center = p,
                    radius = sz,
                    color = (if (i % 3 == 0) Color.White else ctx.primary).copy(alpha = (ctx.alpha * 0.85f).coerceIn(0f, 1f)),
                    rotationRad = a
                )
            }
        }
    }
}
