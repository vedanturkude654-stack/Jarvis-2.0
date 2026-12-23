package com.jarvis.assistant.ui.orb

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Immutable 3D point on the unit sphere or procedural persona shape. */
data class Vec3(val x: Float, val y: Float, val z: Float)

/** Projected 2D dot ready for Canvas drawing. */
data class ProjectedPoint(
    val x: Float,
    val y: Float,
    val depth: Float,
    val scale: Float
)

/** Generates 700 evenly distributed unit-sphere points via the golden angle. */
object FibonacciSphere {
    const val POINT_COUNT = 700
    private val GOLDEN_ANGLE = PI * (3.0 - sqrt(5.0))

    val points: List<Vec3> = List(POINT_COUNT) { i ->
        val y = 1.0 - (i.toDouble() / (POINT_COUNT - 1).toDouble()) * 2.0
        val radiusAtY = sqrt((1.0 - y * y).coerceAtLeast(0.0))
        val theta = GOLDEN_ANGLE * i
        val x = cos(theta) * radiusAtY
        val z = sin(theta) * radiusAtY
        Vec3(x.toFloat(), y.toFloat(), z.toFloat())
    }

    /** Rotates a point around Y then X and applies perspective projection. */
    fun project(
        point: Vec3,
        rotY: Float,
        rotX: Float,
        centerX: Float,
        centerY: Float,
        radius: Float
    ): ProjectedPoint {
        val cosY = cos(rotY)
        val sinY = sin(rotY)
        val x1 = point.x * cosY + point.z * sinY
        val z1 = -point.x * sinY + point.z * cosY

        val cosX = cos(rotX)
        val sinX = sin(rotX)
        val y2 = point.y * cosX - z1 * sinX
        val z2 = point.y * sinX + z1 * cosX

        val persp = 2.8f / (2.8f - z2 * 0.6f)
        val px = centerX + x1 * radius * persp
        val py = centerY + y2 * radius * persp
        val depth = ((z2 + 1f) * 0.5f).coerceIn(0f, 1f)
        return ProjectedPoint(px, py, depth, persp)
    }
}
