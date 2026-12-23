package com.jarvis.assistant.ui.orb.renderers

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.jarvis.assistant.ui.orb.OrbParticlePainter
import com.jarvis.assistant.ui.orb.OrbRenderContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Style 5: White-purple luminous centre with curved streaks shooting outward. */
object LightBurstRenderer {

    fun draw(scope: DrawScope, ctx: OrbRenderContext) {
        val c = ctx.center
        val rBase = ctx.baseRadius

        OrbParticlePainter.drawRadialGlow(
            scope = scope,
            center = c,
            radius = rBase * 1.65f,
            color = ctx.glow,
            strength = (ctx.config.glowStrength * 1.15f).coerceAtMost(1f),
            alpha = ctx.alpha
        )

        // Optional thin halo rings framing the burst.
        if (ctx.config.showRings && ctx.config.ringCount > 0) {
            val rings = ctx.config.ringCount.coerceAtMost(6)
            for (i in 0 until rings) {
                val r = rBase * (0.48f + i * 0.18f)
                scope.drawCircle(
                    color = ctx.glow.copy(alpha = (ctx.alpha * (0.28f - i * 0.03f)).coerceIn(0.05f, 0.35f)),
                    radius = r,
                    center = c,
                    style = Stroke(width = 1.0f * ctx.densityScale)
                )
            }
        }

        // Curved streaks shooting outward with smooth fade.
        val streakCount = (if (ctx.config.batterySaver) 12 else 22 * ctx.effectiveParticleFactor)
            .toInt().coerceIn(8, 36)
        for (i in 0 until streakCount) {
            val seed = i * 1.37f
            val cycle = ((ctx.phase * (0.55f + (i % 4) * 0.14f) + seed * 0.19f) % 1f)
            val baseAngle = ctx.rotY * 0.55f + (2f * PI.toFloat() * i / streakCount)
            val innerR = rBase * (0.14f + cycle * 0.35f)
            val outerR = rBase * (0.42f + cycle * 0.92f + ctx.level * 0.24f)
            val curveBend = (if (i % 2 == 0) 0.42f else -0.42f) * ctx.dir
            val midR = (innerR + outerR) * 0.52f
            val midA = baseAngle + curveBend * (0.45f + cycle * 0.5f)
            val endA = baseAngle + curveBend

            val start = Offset(c.x + cos(baseAngle) * innerR, c.y + sin(baseAngle) * innerR)
            val control = Offset(c.x + cos(midA) * midR, c.y + sin(midA) * midR)
            val end = Offset(c.x + cos(endA) * outerR, c.y + sin(endA) * outerR)

            val path = Path().apply {
                moveTo(start.x, start.y)
                quadraticTo(control.x, control.y, end.x, end.y)
            }
            val fade = sin(cycle * PI.toFloat()).coerceIn(0f, 1f)
            val streakColor = if (i % 2 == 0) ctx.primary else ctx.glow
            scope.drawPath(
                path = path,
                color = streakColor.copy(alpha = (fade * ctx.alpha * 0.92f).coerceIn(0f, 1f)),
                style = Stroke(width = (1.6f + fade * 2.1f + ctx.level * 1.2f) * ctx.densityScale, cap = StrokeCap.Round)
            )
            if (ctx.config.showParticles && fade > 0.25f) {
                OrbParticlePainter.drawParticle(
                    scope = scope,
                    shape = ctx.config.particleShape,
                    center = end,
                    radius = (1.8f + fade * 1.6f) * ctx.densityScale,
                    color = Color.White.copy(alpha = (fade * ctx.alpha).coerceIn(0f, 1f)),
                    rotationRad = endA
                )
            }
        }

        // Intense white-purple core.
        val coreR = rBase * (0.34f + ctx.level * 0.14f)
        val coreBrush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.98f * ctx.alpha).coerceIn(0f, 1f)),
                ctx.primary.copy(alpha = (0.85f * ctx.alpha).coerceIn(0f, 1f)),
                ctx.glow.copy(alpha = (0.45f * ctx.alpha).coerceIn(0f, 1f)),
                Color.Transparent
            ),
            center = c,
            radius = coreR * 1.6f
        )
        scope.drawCircle(brush = coreBrush, radius = coreR * 1.6f, center = c)
    }
}
