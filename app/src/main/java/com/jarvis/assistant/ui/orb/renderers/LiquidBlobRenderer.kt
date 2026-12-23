package com.jarvis.assistant.ui.orb.renderers

import androidx.compose.ui.geometry.Offset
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

/** Style 6: Purple wobbling organic outline, dark centre, reaching tendrils, and surrounding dots. */
object LiquidBlobRenderer {

    fun draw(scope: DrawScope, ctx: OrbRenderContext) {
        val c = ctx.center
        val rBase = ctx.baseRadius

        OrbParticlePainter.drawRadialGlow(
            scope = scope,
            center = c,
            radius = rBase * 1.55f,
            color = ctx.glow,
            strength = ctx.config.glowStrength,
            alpha = ctx.alpha
        )

        // Optional wobbling outer rings.
        if (ctx.config.showRings && ctx.config.ringCount > 0) {
            val rings = ctx.config.ringCount.coerceAtMost(6)
            for (rIdx in 1..rings) {
                val scale = 1.04f + rIdx * 0.11f
                val ringPath = buildBlobPath(c, rBase * scale, ctx.phase + rIdx * 0.6f, ctx.level * 0.8f, ctx.dir)
                scope.drawPath(
                    path = ringPath,
                    color = ctx.glow.copy(alpha = (ctx.alpha * (0.34f - rIdx * 0.04f)).coerceIn(0.06f, 0.4f)),
                    style = Stroke(width = 1.3f * ctx.densityScale)
                )
            }
        }

        // Reaching organic tendrils from the membrane perimeter.
        val tendrilCount = if (ctx.config.batterySaver) 5 else 8
        for (i in 0 until tendrilCount) {
            val a = ctx.rotY * 0.42f + (2f * PI.toFloat() * i / tendrilCount)
            val wobble = sin(ctx.phase * 2.1f + i * 1.7f) * 0.18f
            val startR = rBase * (0.76f + sin(a * 3f + ctx.phase * 1.5f) * 0.08f)
            val ctrlR = rBase * (1.02f + ctx.level * 0.14f)
            val endR = rBase * (1.22f + wobble + ctx.level * 0.25f)

            val start = Offset(c.x + cos(a) * startR, c.y + sin(a) * startR)
            val ctrl = Offset(c.x + cos(a + wobble) * ctrlR, c.y + sin(a + wobble) * ctrlR)
            val end = Offset(c.x + cos(a - wobble * 0.5f) * endR, c.y + sin(a - wobble * 0.5f) * endR)

            val tendril = Path().apply {
                moveTo(start.x, start.y)
                quadraticTo(ctrl.x, ctrl.y, end.x, end.y)
            }
            scope.drawPath(
                path = tendril,
                color = ctx.primary.copy(alpha = (ctx.alpha * 0.72f).coerceIn(0f, 1f)),
                style = Stroke(width = (2.6f + ctx.level * 1.2f) * ctx.densityScale, cap = StrokeCap.Round)
            )
            scope.drawCircle(
                color = ctx.glow.copy(alpha = (ctx.alpha * 0.9f).coerceIn(0f, 1f)),
                radius = 2.5f * ctx.densityScale,
                center = end
            )
        }

        // Main wobbling blob with dark deep centre and vivid purple rim.
        val blobPath = buildBlobPath(c, rBase * 0.88f, ctx.phase, ctx.level, ctx.dir)
        val darkCore = Color(0xFF0A0312).copy(alpha = (0.94f * ctx.alpha).coerceIn(0f, 1f))
        scope.drawPath(path = blobPath, color = darkCore)
        scope.drawPath(
            path = blobPath,
            color = ctx.glow.copy(alpha = (0.40f * ctx.alpha).coerceIn(0f, 1f)),
            style = Stroke(width = 7.5f * ctx.densityScale)
        )
        scope.drawPath(
            path = blobPath,
            color = ctx.primary.copy(alpha = (0.96f * ctx.alpha).coerceIn(0f, 1f)),
            style = Stroke(width = (3.0f + ctx.level * 1.4f) * ctx.densityScale)
        )

        // Subtle inner membrane ripple.
        val innerPath = buildBlobPath(c, rBase * 0.48f, -ctx.phase * 1.2f, ctx.level * 0.7f, -ctx.dir)
        scope.drawPath(
            path = innerPath,
            color = ctx.primary.copy(alpha = (0.36f * ctx.alpha).coerceIn(0f, 1f)),
            style = Stroke(width = 1.4f * ctx.densityScale)
        )

        // Surrounding floating dots/particles.
        if (ctx.config.showParticles) {
            val count = (20 * ctx.effectiveParticleFactor).toInt().coerceIn(5, 36)
            for (i in 0 until count) {
                val a = ctx.rotY * 0.35f + (2f * PI.toFloat() * i / count) + sin(ctx.phase + i) * 0.14f
                val r = rBase * (1.02f + (i % 4) * 0.11f + sin(ctx.phase * 1.8f + i * 2f) * 0.05f + ctx.level * 0.08f)
                val p = Offset(c.x + cos(a) * r, c.y + sin(a) * r)
                OrbParticlePainter.drawParticle(
                    scope = scope,
                    shape = ctx.config.particleShape,
                    center = p,
                    radius = (1.6f + (i % 3) * 0.9f) * ctx.densityScale,
                    color = (if (i % 2 == 0) ctx.primary else ctx.glow).copy(alpha = (ctx.alpha * 0.85f).coerceIn(0f, 1f)),
                    rotationRad = a
                )
            }
        }
    }

    private fun buildBlobPath(
        center: Offset,
        radius: Float,
        phase: Float,
        level: Float,
        dir: Float
    ): Path {
        val steps = 72
        val path = Path()
        for (i in 0..steps) {
            val a = (2.0 * PI * i / steps).toFloat()
            val wobble = sin(a * 3f + phase * 1.6f * dir) * (0.09f + level * 0.12f) +
                cos(a * 5f - phase * 1.25f * dir) * (0.05f + level * 0.08f) +
                sin(a * 7f + phase * 2.1f) * (0.025f + level * 0.04f)
            val r = radius * (1f + wobble)
            val x = center.x + cos(a) * r
            val y = center.y + sin(a) * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }
}
