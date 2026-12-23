package com.jarvis.assistant.ui.orb.renderers

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.jarvis.assistant.ui.orb.OrbParticlePainter
import com.jarvis.assistant.ui.orb.OrbRenderContext
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.ui.orb.ParticleShape
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Style 2: Pulsing pink heart core with concentric tick rings and rising floating hearts. */
object HeartRenderer {

    fun draw(scope: DrawScope, ctx: OrbRenderContext) {
        val beatRate = when (ctx.state) {
            OrbState.STANDBY -> 1.8f
            OrbState.LISTENING -> 2.8f
            OrbState.HEARING_YOU -> 3.6f
            OrbState.THINKING -> 5.0f
            OrbState.SPEAKING -> 4.2f
            OrbState.WAITING_FOR_REPLY -> 2.4f
        }
        val beat = (sin(ctx.phase * beatRate) * 0.5f + 0.5f)
        val pulse = 1f + beat * 0.08f + ctx.level * 0.18f

        OrbParticlePainter.drawRadialGlow(
            scope = scope,
            center = ctx.center,
            radius = ctx.baseRadius * 1.55f * pulse,
            color = ctx.glow,
            strength = ctx.config.glowStrength,
            alpha = ctx.alpha
        )

        // Concentric tick rings around the heart.
        if (ctx.config.showRings && ctx.config.ringCount > 0) {
            val rings = ctx.config.ringCount.coerceAtMost(6)
            for (rIdx in 0 until rings) {
                val r = ctx.baseRadius * (0.98f + rIdx * 0.14f + ctx.level * 0.05f)
                val ringAlpha = (ctx.alpha * (0.48f - rIdx * 0.06f)).coerceIn(0.10f, 0.55f)
                scope.drawCircle(
                    color = ctx.primary.copy(alpha = ringAlpha * 0.45f),
                    radius = r,
                    center = ctx.center,
                    style = Stroke(width = 1.1f * ctx.densityScale)
                )
                val ticks = if (ctx.config.batterySaver) 16 else 28 + rIdx * 6
                val spin = ctx.rotY * (if (rIdx % 2 == 0) 0.55f else -0.45f)
                for (t in 0 until ticks) {
                    val a = spin + (2f * PI.toFloat() * t / ticks)
                    val inner = r - (if (t % 4 == 0) 7f else 3.5f) * ctx.densityScale
                    val outer = r + (if (t % 4 == 0) 4f else 1.5f) * ctx.densityScale
                    scope.drawLine(
                        color = ctx.primary.copy(alpha = ringAlpha * (if (t % 4 == 0) 1f else 0.55f)),
                        start = Offset(ctx.center.x + cos(a) * inner, ctx.center.y + sin(a) * inner),
                        end = Offset(ctx.center.x + cos(a) * outer, ctx.center.y + sin(a) * outer),
                        strokeWidth = (if (t % 4 == 0) 2.0f else 1.1f) * ctx.densityScale
                    )
                }
            }
        }

        // Main pulsing heart outline + soft translucent fill + bright inner heart.
        val heartScale = (ctx.baseRadius / 20f) * pulse
        val outerHeart = buildHeartPath(ctx.center, heartScale)
        scope.drawPath(
            path = outerHeart,
            color = ctx.glow.copy(alpha = (0.28f * ctx.alpha).coerceIn(0f, 0.55f))
        )
        scope.drawPath(
            path = outerHeart,
            color = ctx.primary.copy(alpha = (0.95f * ctx.alpha).coerceIn(0f, 1f)),
            style = Stroke(width = (3.2f + ctx.level * 1.4f) * ctx.densityScale)
        )

        val innerHeart = buildHeartPath(ctx.center, heartScale * (0.58f + beat * 0.08f))
        scope.drawPath(
            path = innerHeart,
            color = Color.White.copy(alpha = (0.45f * ctx.alpha + beat * 0.25f).coerceIn(0f, 0.85f))
        )

        // Floating rising mini-hearts (or user-chosen particle shape).
        if (ctx.config.showParticles) {
            val count = (12 * ctx.effectiveParticleFactor).toInt().coerceIn(3, 24)
            val shape = if (ctx.config.particleShape == ParticleShape.DOT) {
                ParticleShape.HEART
            } else {
                ctx.config.particleShape
            }
            for (i in 0 until count) {
                val seed = i * 1.618f
                val life = ((ctx.phase * (0.28f + (i % 3) * 0.08f) + seed * 0.17f) % 1f)
                val riseY = ctx.center.y + ctx.baseRadius * 0.35f - life * ctx.baseRadius * 1.65f
                val swayX = ctx.center.x + sin(seed * 3.1f + ctx.phase * 1.5f) * ctx.baseRadius * (0.35f + life * 0.55f)
                val fade = sin(life * PI.toFloat()).coerceIn(0f, 1f)
                val pSize = (3.8f + (i % 3) * 1.6f) * ctx.densityScale * (0.7f + fade * 0.5f)
                OrbParticlePainter.drawParticle(
                    scope = scope,
                    shape = shape,
                    center = Offset(swayX, riseY),
                    radius = pSize,
                    color = (if (i % 2 == 0) ctx.primary else ctx.glow).copy(alpha = (fade * ctx.alpha * 0.85f).coerceIn(0f, 1f)),
                    rotationRad = sin(ctx.phase + seed) * 0.4f
                )
            }
        }
    }

    private fun buildHeartPath(center: Offset, scale: Float): Path {
        val path = Path()
        val steps = 72
        for (i in 0..steps) {
            val t = (2.0 * PI * i / steps).toFloat()
            val hx = 16f * sin(t) * sin(t) * sin(t)
            val hy = -(13f * cos(t) - 5f * cos(2f * t) - 2f * cos(3f * t) - cos(4f * t))
            val x = center.x + hx * scale
            val y = center.y + hy * scale
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }
}
