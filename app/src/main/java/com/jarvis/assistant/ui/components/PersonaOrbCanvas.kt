package com.jarvis.assistant.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.ui.theme.crystalAuraColorsFor
import com.jarvis.assistant.ui.theme.jellyPress
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 5 genuinely distinct custom animated Canvas persona core geometries:
 * 1. JARVIS — 3D rotating dotted Fibonacci sphere + subtle outer concentric rings.
 * 2. MAYA   — Layered glowing heart pulse + concentric tick-mark rings + orbiting mini-hearts.
 * 3. FRIDAY — Tactical radar core + counter-rotating segmented arcs, crosshairs, target blips & center iris.
 * 4. ULTRON — Nested glowing crimson hexagons + vertex nodes, spark stars & outer orbital arcs.
 * 5. VENOM  — Morphing dark fluid symbiote blob + electric violet edge glow, inner contour & drifting tendrils.
 */
@Composable
fun PersonaOrbCanvas(
    persona: Persona,
    state: OrbState = OrbState.STANDBY,
    audioLevel: Float = 0f,
    pulseEnabled: Boolean = true,
    contentDescriptionText: String = "",
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isVisible by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isVisible = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isVisible = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isVisible) {
        if (!isVisible) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last == 0L) {
                    last = now
                } else {
                    val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    last = now
                    val speed = when (state) {
                        OrbState.THINKING, OrbState.WAITING_FOR_REPLY -> 1.8f
                        OrbState.SPEAKING -> 1.45f
                        OrbState.LISTENING, OrbState.HEARING_YOU -> 1.25f
                        OrbState.STANDBY -> 1.0f
                    }
                    time = (time + dt * speed) % 3600f
                }
            }
        }
    }

    val crystalCfg = com.jarvis.assistant.ui.theme.LocalCrystalGlass.current
    val fibPoints = remember { generateFibonacciUnitPoints(700) }
    val aura = remember(persona, crystalCfg.personaAccentsEnabled) {
        if (crystalCfg.personaAccentsEnabled) {
            crystalAuraColorsFor(persona)
        } else {
            com.jarvis.assistant.ui.theme.PersonaAuraColors(
                primary = Color.White.copy(alpha = 0.42f),
                secondary = Color(0xFF94A3B8).copy(alpha = 0.30f),
                badgeAccent = Color.White
            )
        }
    }
    val energy = (audioLevel.coerceIn(0f, 1f) * 0.9f) + when (state) {
        OrbState.SPEAKING -> 0.40f
        OrbState.LISTENING, OrbState.HEARING_YOU -> 0.28f
        OrbState.THINKING, OrbState.WAITING_FOR_REPLY -> 0.30f
        OrbState.STANDBY -> 0.0f
    }

    val interactionMod = if (onClick != null) {
        modifier.jellyPress(onClick = onClick)
    } else {
        modifier
    }

    Box(
        modifier = interactionMod.semantics {
            if (contentDescriptionText.isNotBlank()) contentDescription = contentDescriptionText
        }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = (size.minDimension * 0.44f).coerceAtLeast(10f)
            val center = Offset(size.width / 2f, size.height / 2f)
            val breath = if (pulseEnabled) 1f + sin(time * 2.2f) * (0.025f + energy * 0.06f) else 1f
            val r = radius * breath

            // Subtle core backdrop glow
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to aura.primary.copy(alpha = 0.20f + energy * 0.16f),
                        0.55f to aura.secondary.copy(alpha = 0.09f + energy * 0.08f),
                        1.0f to Color.Transparent
                    ),
                    center = center,
                    radius = r * 1.28f
                ),
                radius = r * 1.28f,
                center = center
            )

            when (persona) {
                Persona.JARVIS -> drawJarvisFibonacciCore(center, r, time, energy, fibPoints, aura.primary, aura.secondary)
                Persona.MAYA -> drawMayaHeartCore(center, r, time, energy, aura.primary, aura.secondary)
                Persona.FRIDAY -> drawFridayRadarCore(center, r, time, energy, aura.primary, aura.secondary)
                Persona.ULTRON -> drawUltronHexCore(center, r, time, energy, aura.primary, aura.secondary)
                Persona.VENOM -> drawVenomSymbioteCore(center, r, time, energy, aura.primary, aura.secondary)
            }
        }
    }
}

private data class Vec3(val x: Float, val y: Float, val z: Float)

private fun generateFibonacciUnitPoints(count: Int): List<Vec3> {
    val pts = ArrayList<Vec3>(count)
    val goldenAngle = PI * (3.0 - sqrt(5.0))
    for (i in 0 until count) {
        val y = 1f - (i.toFloat() / (count - 1).toFloat()) * 2f
        val rad = sqrt((1f - y * y).coerceAtLeast(0f))
        val theta = (goldenAngle * i).toFloat()
        pts.add(Vec3(cos(theta) * rad, y, sin(theta) * rad))
    }
    return pts
}

/** 1. JARVIS: Pure silver/white 3D rotating dotted Fibonacci sphere + 3 faint concentric rings. */
private fun DrawScope.drawJarvisFibonacciCore(
    center: Offset,
    r: Float,
    time: Float,
    energy: Float,
    points: List<Vec3>,
    primary: Color,
    secondary: Color
) {
    val ringStroke = (r * 0.0085f).coerceAtLeast(0.75f)
    // 3 thin, faint, complete concentric circular rings matching the preview screenshot.
    drawCircle(Color.White.copy(alpha = 0.16f + energy * 0.08f), r * 0.90f, center, style = Stroke(ringStroke))
    drawCircle(Color.White.copy(alpha = 0.12f + energy * 0.06f), r * 1.03f, center, style = Stroke(ringStroke))
    drawCircle(Color.White.copy(alpha = 0.08f + energy * 0.05f), r * 1.15f, center, style = Stroke(ringStroke))

    val rotY = time * 0.55f
    val rotX = 0.28f + sin(time * 0.35f) * 0.14f
    val cosY = cos(rotY); val sinY = sin(rotY)
    val cosX = cos(rotX); val sinX = sin(rotX)
    val sphereR = r * (0.72f + energy * 0.05f)

    for (p in points) {
        val x1 = p.x * cosY - p.z * sinY
        val z1 = p.x * sinY + p.z * cosY
        val y2 = p.y * cosX - z1 * sinX
        val z2 = p.y * sinX + z1 * cosX

        val depth = (z2 + 1f) * 0.5f // 0 back -> 1 front
        val persp = 0.78f + depth * 0.30f
        val px = center.x + x1 * sphereR * persp
        val py = center.y + y2 * sphereR * persp
        val dotR = (r * 0.0042f + depth * r * 0.0085f) * (1f + energy * 0.20f)
        val dotColor = if (depth > 0.65f) Color.White else Color(0xFFD6DCE8)
        drawCircle(
            color = dotColor.copy(alpha = (0.10f + depth * 0.86f).coerceIn(0f, 1f)),
            radius = dotR.coerceAtLeast(0.75f),
            center = Offset(px, py)
        )
    }
}

/** 2. MAYA: Layered glowing heart pulse + concentric tick-mark rings + orbiting mini-hearts. */
private fun DrawScope.drawMayaHeartCore(
    center: Offset,
    r: Float,
    time: Float,
    energy: Float,
    magenta: Color,
    violet: Color
) {
    // Double heartbeat timing
    val beatPhase = (time * 1.15f) % 1.0f
    val pulse = when {
        beatPhase < 0.14f -> sin((beatPhase / 0.14f) * PI).toFloat() * 0.14f
        beatPhase in 0.20f..0.34f -> sin(((beatPhase - 0.20f) / 0.14f) * PI).toFloat() * 0.09f
        else -> 0f
    } * (1f + energy * 0.6f)

    // Concentric tick-mark ring
    val tickR = r * 0.98f
    val ticks = 48
    for (i in 0 until ticks) {
        val ang = (i.toFloat() / ticks) * (2.0 * PI).toFloat() + time * 0.18f
        val len = if (i % 4 == 0) r * 0.09f else r * 0.045f
        val x1 = center.x + cos(ang) * (tickR - len)
        val y1 = center.y + sin(ang) * (tickR - len)
        val x2 = center.x + cos(ang) * tickR
        val y2 = center.y + sin(ang) * tickR
        val tint = if (i % 2 == 0) magenta else violet
        drawLine(tint.copy(alpha = if (i % 4 == 0) 0.62f else 0.28f), Offset(x1, y1), Offset(x2, y2), strokeWidth = (r * 0.014f).coerceAtLeast(1f))
    }

    drawCircle(violet.copy(alpha = 0.24f), r * 0.80f, center, style = Stroke((r * 0.012f).coerceAtLeast(0.8f)))

    // Layered glowing heart shapes
    val hScale = r * (0.040f + pulse * 0.028f)
    val outerHeart = buildHeartPath(center, hScale * 1.24f)
    val midHeart = buildHeartPath(center, hScale * 1.0f)
    val innerHeart = buildHeartPath(center, hScale * 0.66f)
    drawPath(outerHeart, color = violet.copy(alpha = 0.28f), style = Stroke((r * 0.028f).coerceAtLeast(1.4f)))
    drawPath(midHeart, brush = Brush.linearGradient(listOf(magenta, violet)), style = Stroke((r * 0.036f).coerceAtLeast(1.6f)))
    drawPath(innerHeart, brush = Brush.radialGradient(listOf(Color(0xFFFBCFE8), magenta.copy(alpha = 0.55f), Color.Transparent), center = center, radius = r * 0.55f))

    // Orbiting mini-hearts
    for (i in 0 until 4) {
        val ang = time * 0.85f + i * (PI / 2.0).toFloat()
        val ox = center.x + cos(ang) * (r * 0.88f)
        val oy = center.y + sin(ang) * (r * 0.88f)
        drawPath(buildHeartPath(Offset(ox, oy), r * 0.0055f), color = Color(0xFFF9A8D4).copy(alpha = 0.88f))
    }
}

private fun buildHeartPath(center: Offset, scale: Float): Path {
    val path = Path()
    val steps = 60
    for (i in 0..steps) {
        val t = (i.toFloat() / steps) * (2f * PI.toFloat())
        val x = 16f * sin(t) * sin(t) * sin(t)
        val y = -(13f * cos(t) - 5f * cos(2f * t) - 2f * cos(3f * t) - cos(4f * t))
        val px = center.x + x * scale
        val py = center.y + y * scale
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
    return path
}

/** 3. FRIDAY: Tactical radar core with counter-rotating segmented arcs, crosshairs, target blips & center iris. */
private fun DrawScope.drawFridayRadarCore(
    center: Offset,
    r: Float,
    time: Float,
    energy: Float,
    cyan: Color,
    deepBlue: Color
) {
    val s = (r * 0.015f).coerceAtLeast(1f)
    // Concentric range rings
    drawCircle(deepBlue.copy(alpha = 0.35f), r * 1.00f, center, style = Stroke(s))
    drawCircle(cyan.copy(alpha = 0.25f), r * 0.72f, center, style = Stroke(s * 0.9f))
    drawCircle(cyan.copy(alpha = 0.32f), r * 0.44f, center, style = Stroke(s))

    // Crosshairs
    drawLine(cyan.copy(alpha = 0.32f), Offset(center.x - r, center.y), Offset(center.x + r, center.y), strokeWidth = s * 0.8f)
    drawLine(cyan.copy(alpha = 0.32f), Offset(center.x, center.y - r), Offset(center.x, center.y + r), strokeWidth = s * 0.8f)

    // Counter-rotating segmented arcs
    rotate(degrees = time * 42f, pivot = center) {
        val outerSize = Size(r * 1.88f, r * 1.88f)
        val outerTL = Offset(center.x - r * 0.94f, center.y - r * 0.94f)
        for (i in 0 until 3) {
            drawArc(cyan.copy(alpha = 0.78f), i * 120f, 58f, false, outerTL, outerSize, style = Stroke(s * 2.2f, cap = StrokeCap.Round))
        }
    }
    rotate(degrees = -time * 58f, pivot = center) {
        val midSize = Size(r * 1.24f, r * 1.24f)
        val midTL = Offset(center.x - r * 0.62f, center.y - r * 0.62f)
        for (i in 0 until 4) {
            drawArc(deepBlue.copy(alpha = 0.88f), i * 90f, 38f, false, midTL, midSize, style = Stroke(s * 2.0f, cap = StrokeCap.Round))
        }
    }

    // Target blips
    val blips = listOf(0.62f to 0.5f, 0.80f to 2.1f, 0.50f to 3.8f, 0.72f to 5.1f)
    blips.forEachIndexed { idx, (dist, baseAng) ->
        val ang = baseAng + time * 0.14f
        val pos = Offset(center.x + cos(ang) * r * dist, center.y + sin(ang) * r * dist)
        val blink = 0.45f + 0.55f * ((sin(time * 4.5f + idx * 1.7f) + 1f) * 0.5f)
        drawCircle(Color(0xFF67E8F9).copy(alpha = blink), (r * 0.032f).coerceAtLeast(2f), pos)
        drawCircle(cyan.copy(alpha = blink * 0.45f), (r * 0.068f).coerceAtLeast(3.5f), pos, style = Stroke(s * 0.8f))
    }

    // Center iris
    val irisR = r * (0.21f + energy * 0.06f)
    drawCircle(
        brush = Brush.radialGradient(listOf(Color.White, cyan, deepBlue.copy(alpha = 0.4f), Color.Transparent), center, irisR * 1.5f),
        radius = irisR * 1.5f,
        center = center
    )
    drawCircle(Color(0xFFE0F2FE), irisR * 0.45f, center)
}

/** 4. ULTRON: Nested glowing crimson hexagons with vertex nodes, cross-spark stars & outer orbital arcs. */
private fun DrawScope.drawUltronHexCore(
    center: Offset,
    r: Float,
    time: Float,
    energy: Float,
    crimson: Color,
    amber: Color
) {
    val s = (r * 0.016f).coerceAtLeast(1f)
    // Outer orbital arcs
    rotate(degrees = time * 30f, pivot = center) {
        val sz = Size(r * 2.02f, r * 2.02f)
        val tl = Offset(center.x - r * 1.01f, center.y - r * 1.01f)
        drawArc(amber.copy(alpha = 0.60f), 10f, 80f, false, tl, sz, style = Stroke(s * 1.6f, cap = StrokeCap.Round))
        drawArc(crimson.copy(alpha = 0.80f), 190f, 100f, false, tl, sz, style = Stroke(s * 2.0f, cap = StrokeCap.Round))
    }

    // Three nested hexagons
    val outerPts = hexPoints(center, r * 0.84f, time * 0.35f)
    val midPts = hexPoints(center, r * 0.58f, -time * 0.55f + 0.52f)
    val innerPts = hexPoints(center, r * (0.34f + energy * 0.06f), time * 0.85f)

    drawPolygon(outerPts, crimson.copy(alpha = 0.72f), s * 1.8f)
    drawPolygon(midPts, amber.copy(alpha = 0.82f), s * 1.5f)
    drawPolygon(innerPts, Color(0xFFFCA5A5).copy(alpha = 0.92f), s * 1.9f)

    // Vertex nodes + tiny cross-spark stars on outer hex
    outerPts.forEachIndexed { idx, pt ->
        drawCircle(amber, (r * 0.036f).coerceAtLeast(2f), pt)
        drawCircle(crimson.copy(alpha = 0.40f), (r * 0.072f).coerceAtLeast(3.5f), pt)
        val starLen = r * (0.045f + 0.025f * ((sin(time * 5f + idx * 1.3f) + 1f) * 0.5f))
        drawLine(Color(0xFFFEF08A).copy(alpha = 0.82f), Offset(pt.x - starLen, pt.y), Offset(pt.x + starLen, pt.y), strokeWidth = s * 0.85f, cap = StrokeCap.Round)
        drawLine(Color(0xFFFEF08A).copy(alpha = 0.82f), Offset(pt.x, pt.y - starLen), Offset(pt.x, pt.y + starLen), strokeWidth = s * 0.85f, cap = StrokeCap.Round)
        if (idx % 2 == 0) {
            drawLine(amber.copy(alpha = 0.35f), pt, center, strokeWidth = s * 0.7f)
        }
    }

    // Central molten core
    drawCircle(
        brush = Brush.radialGradient(listOf(Color(0xFFFEF08A), amber, crimson, Color.Transparent), center, r * 0.30f),
        radius = r * 0.30f,
        center = center
    )
}

private fun hexPoints(center: Offset, radius: Float, angleRad: Float): List<Offset> =
    (0 until 6).map { i ->
        val a = angleRad + i * (PI / 3.0).toFloat()
        Offset(center.x + cos(a) * radius, center.y + sin(a) * radius)
    }

private fun DrawScope.drawPolygon(pts: List<Offset>, color: Color, strokeWidth: Float) {
    val path = Path().apply {
        moveTo(pts.first().x, pts.first().y)
        for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
        close()
    }
    drawPath(path, color = color, style = Stroke(strokeWidth))
}

/** 5. VENOM: Morphing dark obsidian fluid symbiote blob with electric violet edge glow, inner contour, tendrils & micro-spores. */
private fun DrawScope.drawVenomSymbioteCore(
    center: Offset,
    r: Float,
    time: Float,
    energy: Float,
    purple: Color,
    teal: Color
) {
    val s = (r * 0.020f).coerceAtLeast(1.2f)
    // Drifting outer tendrils
    for (i in 0 until 7) {
        val baseAng = i * (2f * PI.toFloat() / 7f) + time * 0.25f
        val start = Offset(center.x + cos(baseAng) * r * 0.64f, center.y + sin(baseAng) * r * 0.64f)
        val bend = sin(time * 2.4f + i * 1.3f) * r * 0.16f
        val ctrl = Offset(
            center.x + cos(baseAng + 0.18f) * r * 0.88f + bend,
            center.y + sin(baseAng + 0.18f) * r * 0.88f - bend
        )
        val end = Offset(
            center.x + cos(baseAng + sin(time + i) * 0.16f) * r * (1.04f + energy * 0.08f),
            center.y + sin(baseAng + sin(time + i) * 0.16f) * r * (1.04f + energy * 0.08f)
        )
        val path = Path().apply {
            moveTo(start.x, start.y)
            quadraticTo(ctrl.x, ctrl.y, end.x, end.y)
        }
        drawPath(path, color = (if (i % 2 == 0) purple else teal).copy(alpha = 0.62f), style = Stroke(s * 1.5f, cap = StrokeCap.Round))
    }

    // Morphing organic fluid blob
    val outerBlob = buildFluidBlob(center, r * (0.76f + energy * 0.05f), time, 1.0f)
    val innerBlob = buildFluidBlob(center, r * 0.50f, -time * 1.15f, 1.7f)

    drawPath(outerBlob, color = Color(0xFF0A0614).copy(alpha = 0.94f))
    drawPath(
        outerBlob,
        brush = Brush.sweepGradient(listOf(purple, teal, Color(0xFFC084FC), purple), center),
        style = Stroke(s * 2.4f)
    )
    drawPath(innerBlob, color = purple.copy(alpha = 0.48f), style = Stroke(s * 1.3f))
    drawCircle(
        brush = Brush.radialGradient(listOf(teal.copy(alpha = 0.45f), purple.copy(alpha = 0.25f), Color.Transparent), center, r * 0.42f),
        radius = r * 0.42f,
        center = center
    )

    // Drifting micro-spores orbiting the symbiote mass
    for (i in 0 until 14) {
        val ang = i * (2f * PI.toFloat() / 14f) - time * (0.28f + (i % 3) * 0.12f)
        val dist = r * (0.90f + 0.18f * sin(time * 1.6f + i * 1.1f))
        val sporePos = Offset(center.x + cos(ang) * dist, center.y + sin(ang) * dist)
        val sporeA = 0.35f + 0.55f * ((sin(time * 3.1f + i * 2.0f) + 1f) * 0.5f)
        drawCircle(
            color = (if (i % 3 == 0) teal else Color(0xFFC084FC)).copy(alpha = sporeA),
            radius = (r * (0.011f + (i % 3) * 0.005f)).coerceAtLeast(1.2f),
            center = sporePos
        )
    }
}

private fun buildFluidBlob(center: Offset, baseR: Float, time: Float, seed: Float): Path {
    val path = Path()
    val steps = 64
    for (i in 0..steps) {
        val ang = (i.toFloat() / steps) * (2f * PI.toFloat())
        val wobble = 1f +
            sin(ang * 3f + time * 1.9f + seed) * 0.09f +
            cos(ang * 5f - time * 1.4f + seed) * 0.06f
        val rad = baseR * wobble
        val x = center.x + cos(ang) * rad
        val y = center.y + sin(ang) * rad
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}
