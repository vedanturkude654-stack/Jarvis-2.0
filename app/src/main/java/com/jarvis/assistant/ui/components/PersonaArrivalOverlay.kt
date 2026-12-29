package com.jarvis.assistant.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.ui.theme.crystalAuraColorsFor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Multi-stage ~1.25s Anticipation -> Climax -> Settle persona arrival overlay triggered on every
 * voice command switch or quick pill tap, displaying custom effects + arrival badge:
 * - JARVIS: "JARVIS · SYSTEMS LOCKED"   (dual spinning reticles, corner brackets, cyan scanline)
 * - MAYA:   "MAYA · HEARTBEAT ONLINE"   (double heartbeat rings, rose-gold sheen, 14 rising mini-hearts)
 * - FRIDAY: "FRIDAY · RADAR LOCKED"     (360° radar sweep cone, dual sonar rings, 6 target blips, vertical scanline)
 * - ULTRON: "ULTRON · OVERRIDE ENGAGED" (micro jitter callback, 5 glitch bars, red flash, hex shockwave + 14 sparks)
 * - VENOM:  "VENOM · BONDED"            (whipping tendrils, dual ink splash rings, 12 magnetic droplets)
 */
@Composable
fun PersonaArrivalOverlay(
    persona: Persona,
    triggerToken: Int,
    onAuraFlash: (Float) -> Unit = {},
    onJitterChange: (Float, Float) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    if (triggerToken <= 0) return

    val progress = remember { Animatable(0f) }
    val aura = remember(persona) { crystalAuraColorsFor(persona) }

    LaunchedEffect(triggerToken, persona) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1250, easing = FastOutSlowInEasing)
        ) {
            val p = value
            val flash = if (p < 0.35f) (p / 0.35f) else ((1f - p) / 0.65f).coerceAtLeast(0f)
            onAuraFlash(flash)
            if (persona == Persona.ULTRON && p in 0.1f..0.45f) {
                val amp = (1f - ((p - 0.1f) / 0.35f)) * 10f
                val jx = sin(p * 190f) * amp
                val jy = cos(p * 230f) * amp * 0.65f
                onJitterChange(jx, jy)
            } else {
                onJitterChange(0f, 0f)
            }
        }
        onAuraFlash(0f)
        onJitterChange(0f, 0f)
    }

    val p = progress.value
    if (p <= 0f || p >= 1f) return

    val globalAlpha = when {
        p < 0.12f -> p / 0.12f
        p > 0.78f -> (1f - p) / 0.22f
        else -> 1f
    }.coerceIn(0f, 1f)

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize().graphicsLayer { alpha = globalAlpha }) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension * 0.44f
            when (persona) {
                Persona.JARVIS -> drawJarvisArrival(c, r, p)
                Persona.MAYA -> drawMayaArrival(c, r, p)
                Persona.FRIDAY -> drawFridayArrival(c, r, p)
                Persona.ULTRON -> drawUltronArrival(c, r, p)
                Persona.VENOM -> drawVenomArrival(c, r, p)
            }
        }

        // Glowing monospace arrival badge below the orb fading smoothly across 0.2f..0.85f.
        val badgeAlpha = when {
            p < 0.20f -> 0f
            p < 0.38f -> (p - 0.20f) / 0.18f
            p <= 0.72f -> 1f
            p <= 0.85f -> (0.85f - p) / 0.13f
            else -> 0f
        }.coerceIn(0f, 1f)

        if (badgeAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp)
                    .graphicsLayer {
                        alpha = badgeAlpha
                        val scale = 0.88f + badgeAlpha * 0.12f
                        scaleX = scale
                        scaleY = scale
                    }
                    .background(Color(0xFF05060A).copy(alpha = 0.40f), CircleShape)
                    .border(0.75.dp, aura.badgeAccent.copy(alpha = 0.72f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 5.dp)
            ) {
                Text(
                    text = arrivalBadgeText(persona),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    fontSize = 10.sp,
                    letterSpacing = 1.6.sp,
                    color = aura.badgeAccent
                )
            }
        }
    }
}

private fun arrivalBadgeText(persona: Persona): String = when (persona) {
    Persona.JARVIS -> "JARVIS · SYSTEMS LOCKED"
    Persona.MAYA -> "MAYA · HEARTBEAT ONLINE"
    Persona.FRIDAY -> "FRIDAY · RADAR LOCKED"
    Persona.ULTRON -> "ULTRON · OVERRIDE ENGAGED"
    Persona.VENOM -> "VENOM · BONDED"
}

/** 1. JARVIS: Dual counter-spinning holographic reticles, snapping corner brackets, horizontal cyan scanline. */
private fun DrawScope.drawJarvisArrival(c: Offset, r: Float, p: Float) {
    val cyan = Color(0xFF38BDF8)
    val s = 2.4f
    // Dual counter-spinning reticles
    rotate(degrees = p * 260f, pivot = c) {
        val sz = Size(r * 2.1f, r * 2.1f)
        val tl = Offset(c.x - r * 1.05f, c.y - r * 1.05f)
        drawArc(cyan.copy(alpha = 0.85f), 0f, 52f, false, tl, sz, style = Stroke(s, cap = StrokeCap.Round))
        drawArc(cyan.copy(alpha = 0.85f), 180f, 52f, false, tl, sz, style = Stroke(s, cap = StrokeCap.Round))
    }
    rotate(degrees = -p * 220f, pivot = c) {
        val sz = Size(r * 1.72f, r * 1.72f)
        val tl = Offset(c.x - r * 0.86f, c.y - r * 0.86f)
        drawArc(Color.White.copy(alpha = 0.72f), 45f, 45f, false, tl, sz, style = Stroke(s * 0.8f, cap = StrokeCap.Round))
        drawArc(Color.White.copy(alpha = 0.72f), 225f, 45f, false, tl, sz, style = Stroke(s * 0.8f, cap = StrokeCap.Round))
    }
    // Snapping corner brackets
    val pad = r * (1.28f - p.coerceAtMost(0.45f) * 0.45f)
    val len = r * 0.22f
    listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f).forEach { (sx, sy) ->
        val corner = Offset(c.x + sx * pad, c.y + sy * pad)
        drawLine(cyan, corner, Offset(corner.x - sx * len, corner.y), strokeWidth = 3f, cap = StrokeCap.Round)
        drawLine(cyan, corner, Offset(corner.x, corner.y - sy * len), strokeWidth = 3f, cap = StrokeCap.Round)
    }
    // Horizontal cyan laser scanline sweep
    val scanY = (c.y - r * 1.15f) + (r * 2.3f * p)
    drawLine(
        brush = Brush.horizontalGradient(listOf(Color.Transparent, cyan, Color.White, cyan, Color.Transparent)),
        start = Offset(0f, scanY),
        end = Offset(size.width, scanY),
        strokeWidth = 3.2f
    )
}

/** 2. MAYA: Double heartbeat shock rings, diagonal rose-gold sheen sweep, 14 rising/swaying mini-hearts. */
private fun DrawScope.drawMayaArrival(c: Offset, r: Float, p: Float) {
    val rose = Color(0xFFF472B6)
    val gold = Color(0xFFFDE68A)
    // Double heartbeat rings
    val ring1 = r * (0.4f + p * 1.35f)
    val ring2 = r * (0.2f + (p - 0.16f).coerceAtLeast(0f) * 1.4f)
    drawCircle(rose.copy(alpha = (1f - p) * 0.75f), ring1, c, style = Stroke(3.2f))
    if (p > 0.16f) {
        drawCircle(Color(0xFFC084FC).copy(alpha = (1f - p) * 0.65f), ring2, c, style = Stroke(2.4f))
    }
    // Diagonal rose-gold sheen sweep
    val sheenX = -size.width * 0.4f + size.width * 1.8f * p
    drawLine(
        brush = Brush.linearGradient(
            listOf(Color.Transparent, gold.copy(alpha = 0.25f), rose.copy(alpha = 0.35f), Color.Transparent),
            start = Offset(sheenX - 60f, 0f),
            end = Offset(sheenX + 60f, size.height)
        ),
        start = Offset(sheenX - 80f, 0f),
        end = Offset(sheenX + 120f, size.height),
        strokeWidth = 64f
    )
    // 10 rising & swaying mini-hearts
    for (i in 0 until 10) {
        val seed = i * 1.73f
        val xBase = c.x + sin(seed * 2.1f) * r * 0.95f
        val sway = sin(p * 8f + seed) * r * 0.08f
        val rise = (p * r * 1.8f) + (i % 4) * 16f
        val pos = Offset(xBase + sway, c.y + r * 0.85f - rise)
        val heartAlpha = (1f - p) * 0.85f
        drawPath(miniHeart(pos, r * 0.0045f + (i % 3) * 0.001f * r), color = if (i % 2 == 0) rose.copy(alpha = heartAlpha) else Color(0xFFFBCFE8).copy(alpha = heartAlpha))
    }
}

private fun miniHeart(center: Offset, scale: Float): Path = Path().apply {
    for (i in 0..24) {
        val t = (i.toFloat() / 24f) * (2f * PI.toFloat())
        val x = 16f * sin(t) * sin(t) * sin(t)
        val y = -(13f * cos(t) - 5f * cos(2f * t) - 2f * cos(3f * t) - cos(4f * t))
        if (i == 0) moveTo(center.x + x * scale, center.y + y * scale)
        else lineTo(center.x + x * scale, center.y + y * scale)
    }
    close()
}

/** 3. FRIDAY: 360° rotating cyan radar sweep cone, dual sonar rings, 6 sequential target blips, vertical scanline. */
private fun DrawScope.drawFridayArrival(c: Offset, r: Float, p: Float) {
    val cyan = Color(0xFF22D3EE)
    // 360° rotating sweep cone
    rotate(degrees = p * 360f, pivot = c) {
        drawArc(
            brush = Brush.radialGradient(listOf(cyan.copy(alpha = 0.42f), Color.Transparent), c, r * 1.25f),
            startAngle = -35f,
            sweepAngle = 35f,
            useCenter = true,
            topLeft = Offset(c.x - r * 1.25f, c.y - r * 1.25f),
            size = Size(r * 2.5f, r * 2.5f)
        )
    }
    // Dual expanding sonar echo rings
    drawCircle(cyan.copy(alpha = (1f - p) * 0.85f), r * (0.25f + p * 1.3f), c, style = Stroke(2.6f))
    if (p > 0.22f) {
        val p2 = (p - 0.22f) / 0.78f
        drawCircle(Color(0xFF38BDF8).copy(alpha = (1f - p2) * 0.7f), r * (0.25f + p2 * 1.25f), c, style = Stroke(2.0f))
    }
    // 6 sequential target-lock blips
    for (i in 0 until 6) {
        val appear = i * 0.11f
        if (p >= appear) {
            val ang = i * (PI.toFloat() / 3f) + 0.35f
            val dist = r * (0.62f + (i % 2) * 0.24f)
            val pos = Offset(c.x + cos(ang) * dist, c.y + sin(ang) * dist)
            drawCircle(Color(0xFFE0F2FE), 6f, pos)
            drawCircle(cyan.copy(alpha = 0.7f), 14f, pos, style = Stroke(1.6f))
        }
    }
    // Vertical scanline
    val scanX = (c.x - r * 1.15f) + (r * 2.3f * p)
    drawLine(cyan.copy(alpha = 0.45f), Offset(scanX, 0f), Offset(scanX, size.height), strokeWidth = 2.2f)
}

/** 4. ULTRON: 5 jagged crimson glitch tear bars, red bezel flash, inward hex collapse -> shockwave + 12 spark embers. */
private fun DrawScope.drawUltronArrival(c: Offset, r: Float, p: Float) {
    val red = Color(0xFFEF4444)
    val amber = Color(0xFFF59E0B)
    // Red bezel flash
    if (p < 0.45f) {
        val flashA = (1f - p / 0.45f) * 0.28f
        drawRect(red.copy(alpha = flashA))
    }
    // 5 jagged crimson glitch tear bars
    if (p in 0.08f..0.62f) {
        for (i in 0 until 5) {
            val barY = c.y - r * 0.9f + (i * r * 0.45f) + sin(p * 60f + i) * 14f
            val barW = size.width * (0.28f + ((i * 37) % 40) / 100f)
            val barX = (size.width - barW) * ((sin(p * 42f + i * 2f) + 1f) * 0.5f)
            drawRect(red.copy(alpha = 0.42f), topLeft = Offset(barX, barY), size = Size(barW, 5f + (i % 3) * 3f))
        }
    }
    // Inward hex collapse -> outward shockwave slam
    val hexR = if (p < 0.35f) r * (1.5f - (p / 0.35f) * 1.05f) else r * (0.45f + ((p - 0.35f) / 0.65f) * 1.2f)
    val path = Path().apply {
        for (i in 0 until 6) {
            val a = i * (PI.toFloat() / 3f) + p * 1.4f
            val px = c.x + cos(a) * hexR
            val py = c.y + sin(a) * hexR
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
    drawPath(path, color = (if (p < 0.35f) red else amber).copy(alpha = (1f - p * 0.7f).coerceIn(0f, 1f)), style = Stroke(3.6f))
    // 12 outward-flying spark dots
    if (p >= 0.32f) {
        val sp = (p - 0.32f) / 0.68f
        for (i in 0 until 12) {
            val ang = i * (2f * PI.toFloat() / 12f) + 0.15f
            val dist = r * (0.35f + sp * (0.9f + (i % 3) * 0.25f))
            val pos = Offset(c.x + cos(ang) * dist, c.y + sin(ang) * dist)
            drawCircle(if (i % 2 == 0) amber else red, radius = (5.5f * (1f - sp)).coerceAtLeast(1.5f), center = pos)
        }
    }
}

/** 5. VENOM: Whipping dark-violet tendrils, dual organic ink splash rings, 12 magnetic droplets snapping back in. */
private fun DrawScope.drawVenomArrival(c: Offset, r: Float, p: Float) {
    val purple = Color(0xFF9333EA)
    val teal = Color(0xFF14B8A6)
    // Dual organic ink splash rings
    val r1 = r * (0.5f + p * 1.15f)
    val r2 = r * (0.35f + p * 0.9f)
    drawCircle(purple.copy(alpha = (1f - p) * 0.72f), r1, c, style = Stroke(4.5f))
    drawCircle(teal.copy(alpha = (1f - p) * 0.58f), r2, c, style = Stroke(2.6f))
    // Whipping tendrils
    for (i in 0 until 8) {
        val a = i * (2f * PI.toFloat() / 8f) + p * 2.2f
        val reach = r * (0.6f + sin(p * PI.toFloat()) * 0.85f)
        val end = Offset(c.x + cos(a) * reach, c.y + sin(a) * reach)
        val ctrl = Offset(c.x + cos(a + 0.45f) * reach * 0.65f, c.y + sin(a + 0.45f) * reach * 0.65f)
        val path = Path().apply { moveTo(c.x, c.y); quadraticTo(ctrl.x, ctrl.y, end.x, end.y) }
        drawPath(path, color = (if (i % 2 == 0) Color(0xFFA855F7) else teal).copy(alpha = (1f - p * 0.6f)), style = Stroke(4f, cap = StrokeCap.Round))
    }
    // 12 magnetic droplets splattering outward then snapping back into the core
    val distFactor = sin(p * PI.toFloat())
    for (i in 0 until 12) {
        val ang = i * (2f * PI.toFloat() / 12f) + 0.2f
        val dist = r * (0.28f + distFactor * (0.85f + (i % 3) * 0.22f))
        val pos = Offset(c.x + cos(ang) * dist, c.y + sin(ang) * dist)
        drawCircle(if (i % 3 == 0) teal else Color(0xFFA855F7), 5.5f + (i % 3) * 2.5f, pos)
        drawCircle(Color(0xFF0A0614), 2.5f, pos)
    }
}
