package dev.cubentia.app.camera

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/*
 * Synthetic three-face cube geometry for the sticker detector's on-device benchmark frames. It came from the retired
 * two-corner capture (GH #559); only this test renders with it.
 */

internal data class CornerPoint(
    val x: Double,
    val y: Double,
) {
    operator fun plus(other: CornerPoint) = CornerPoint(x + other.x, y + other.y)

    operator fun minus(other: CornerPoint) = CornerPoint(x - other.x, y - other.y)

    operator fun times(scale: Double) = CornerPoint(x * scale, y * scale)
}

internal class CornerGuide(
    square: GridSquare,
    val rotationDegrees: Int = 0,
) {
    private val center = CornerPoint(square.left + square.side / 2, square.top + square.side / 2)
    val radius = square.side / 2

    fun vertices(
        scale: Double = 1.0,
        roll: Double = 0.0,
    ): List<CornerPoint> =
        List(6) { index ->
            val angle = (-90 - index * 60 - rotationDegrees + roll) * PI / 180
            center + CornerPoint(cos(angle), sin(angle)) * (radius * scale)
        } + center

    fun quads(points: List<CornerPoint>): List<List<CornerPoint>> {
        val (t, ul, ll, b, lr) = points
        val ur = points[5]
        val c = points[6]
        return listOf(listOf(t, ur, c, ul), listOf(ul, c, b, ll), listOf(c, ur, lr, b))
    }
}

/** Maps the unit square to a quadrilateral in TL, TR, BR, BL order. */
internal class Homography private constructor(
    private val origin: CornerPoint,
    private val horizontal: CornerPoint,
    private val vertical: CornerPoint,
    private val g: Double,
    private val h: Double,
) {
    fun apply(
        x: Double,
        y: Double,
    ): CornerPoint = (origin + horizontal * x + vertical * y) * (1 / (1 + g * x + h * y))

    companion object {
        fun from(quad: List<CornerPoint>): Homography? {
            val (a, b, c, d) = quad
            val u = b - c
            val v = d - c
            val w = a - b + c - d
            val determinant = u.x * v.y - u.y * v.x
            if (abs(determinant) < 1e-6) return null
            val g = (w.x * v.y - w.y * v.x) / determinant
            val h = (u.x * w.y - u.y * w.x) / determinant
            if (minOf(1 + g, 1 + h, 1 + g + h) <= 0) return null
            return Homography(a, b * (1 + g) - a, d * (1 + h) - a, g, h)
        }
    }
}

internal object CubeProjection {
    /**
     * Projects the 7 visible corners `[T, UL, LL, B, LR, UR, C]` of a unit cube `[-1, 1]^3` through a pinhole
     * perspective camera (with [persp] = `0.0` matching orthographic) rotated into frame pixels by [frameRotation].
     */
    internal fun projectCube(
        center: CornerPoint,
        radius: Double,
        frameRotation: Int,
        pitchDeg: Double,
        yawDeg: Double,
        rollDeg: Double,
        persp: Double,
    ): List<CornerPoint> {
        val yaw = (45.0 + yawDeg) * PI / 180.0
        val pitch = pitchDeg * PI / 180.0
        val roll = (-rollDeg - frameRotation) * PI / 180.0
        val cosY = cos(yaw)
        val sinY = sin(yaw)
        val cosP = cos(pitch)
        val sinP = sin(pitch)
        val cosR = cos(roll)
        val sinR = sin(roll)
        // Scale so that at orthographic pitch=35.26°, yaw=0, the outer hexagon circumradius equals `radius` (sqrt(8/3)).
        val unitScale = radius / 1.632993161855452
        val corners3D =
            listOf(
                Triple(-1.0, 1.0, -1.0), // T
                Triple(-1.0, 1.0, 1.0), // UL
                Triple(-1.0, -1.0, 1.0), // LL
                Triple(1.0, -1.0, 1.0), // B
                Triple(1.0, -1.0, -1.0), // LR
                Triple(1.0, 1.0, -1.0), // UR
                Triple(1.0, 1.0, 1.0), // C (nearest corner)
            )
        return corners3D.map { (cx, cy, cz) ->
            // Yaw around Y
            val x1 = cx * cosY - cz * sinY
            val z1 = cx * sinY + cz * cosY
            // Pitch around X (tilts top face toward viewer)
            val y2 = cy * cosP - z1 * sinP
            val z2 = cy * sinP + z1 * cosP
            // Perspective foreshortening: z2 > 0 is closer to camera
            val depth = (1.0 - z2 * persp / 1.732).coerceAtLeast(0.35)
            val px = x1 / depth
            val py = -y2 / depth
            // Roll in image plane (down is +y)
            val rx = px * cosR - py * sinR
            val ry = px * sinR + py * cosR
            center + CornerPoint(rx * unitScale, ry * unitScale)
        }
    }
}
