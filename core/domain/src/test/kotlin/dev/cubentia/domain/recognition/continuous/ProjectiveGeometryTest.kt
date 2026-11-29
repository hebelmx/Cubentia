package dev.cubentia.domain.recognition.continuous

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProjectiveGeometryTest {
    @Test
    fun `long shared edge is matched even when adjacent sides are short`() {
        val front = rectangle(0.0, 0.0, 100.0, 100.0)
        val side = rectangle(112.0, 0.0, 132.0, 100.0)

        assertEquals(ProjectiveGeometry.SharedEdgeMatch(1, 3, 12.0), ProjectiveGeometry.sharedEdgeMatch(front, side))
        assertTrue(ProjectiveGeometry.sharesEdgeWithAny(side, listOf(front)))
    }

    @Test
    fun `mapper and lattice use their distinct tolerance ratios`() {
        val front = rectangle(0.0, 0.0, 100.0, 100.0)
        val side = rectangle(115.0, 0.0, 135.0, 100.0)

        assertNull(ProjectiveGeometry.sharedEdgeMatch(front, side))
        assertTrue(ProjectiveGeometry.sharesEdgeWithAny(side, listOf(front)))
    }

    @Test
    fun `both comparisons reject an error beyond the shorter matched edge tolerance`() {
        val front = rectangle(0.0, 0.0, 100.0, 100.0)
        val side = rectangle(109.0, 10.0, 129.0, 90.0)

        assertNull(ProjectiveGeometry.sharedEdgeMatch(front, side))
        assertFalse(ProjectiveGeometry.sharesEdgeWithAny(side, listOf(front)))
    }

    @Test
    fun `mapper chooses the lowest error among accepted edge pairs`() {
        val first = rectangle(0.0, 0.0, 100.0, 8.0)
        val second = rectangle(0.0, 3.0, 100.0, 11.0)

        assertEquals(ProjectiveGeometry.SharedEdgeMatch(2, 0, 5.0), ProjectiveGeometry.sharedEdgeMatch(first, second))
    }

    @Test
    fun `a non-finite corner invalidates an otherwise matching quad`() {
        val front = rectangle(0.0, 0.0, 100.0, 100.0)
        val side = rectangle(100.0, 0.0, 120.0, 100.0)
        val invalid = Quad2D(side.corners.mapIndexed { i, point -> if (i == 1) Point2D(Double.NaN, point.y) else point })

        assertNull(ProjectiveGeometry.sharedEdgeMatch(front, invalid))
        assertFalse(ProjectiveGeometry.sharesEdgeWithAny(front, listOf(invalid)))
    }

    private fun rectangle(
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
    ): Quad2D = Quad2D(listOf(Point2D(left, top), Point2D(right, top), Point2D(right, bottom), Point2D(left, bottom)))
}
