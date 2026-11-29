package dev.cubentia.domain.recognition.continuous

import dev.cubentia.domain.recognition.Lab
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

class ContinuousColorModelTest {
    @Test
    fun `shading invariant Lab cancels scalar Lambertian shading`() {
        val bright = RgbColor(200.0, 80.0, 40.0)
        val shaded = RgbColor(100.0, 40.0, 20.0)
        val labBright = ContinuousColorModel.shadingInvariantLab(bright)
        val labShaded = ContinuousColorModel.shadingInvariantLab(shaded)
        assertTrue(ContinuousColorModel.labDistance(labBright, labShaded) < 1e-6)
    }

    @Test
    fun `white referenced hue distance separates real webcam Red and Orange under glare and shadow`() {
        val whiteLab = ContinuousColorModel.shadingInvariantLab(RgbColor(191.0, 145.0, 160.0))
        val orangeProto = ContinuousColorModel.shadingInvariantLab(RgbColor(213.0, 108.0, 74.0))
        val redProto = ContinuousColorModel.shadingInvariantLab(RgbColor(123.0, 27.0, 41.0))

        val orangeSamples =
            listOf(
                RgbColor(152.0, 54.0, 42.0),
                RgbColor(209.0, 100.0, 60.0),
                RgbColor(114.0, 42.0, 30.0),
                RgbColor(95.0, 24.0, 18.0),
            )
        val redSamples =
            listOf(
                RgbColor(123.0, 27.0, 41.0),
                RgbColor(157.0, 79.0, 89.0),
                RgbColor(157.0, 46.0, 60.0),
                RgbColor(84.0, 22.0, 28.0),
            )

        for (rgb in orangeSamples) {
            val lab = ContinuousColorModel.shadingInvariantLab(rgb)
            val dOrange = ContinuousColorModel.whiteReferencedHueDistance(lab, orangeProto, whiteLab.a, whiteLab.b, false)
            val dRed = ContinuousColorModel.whiteReferencedHueDistance(lab, redProto, whiteLab.a, whiteLab.b, false)
            assertTrue(dOrange < dRed, "Orange $rgb misclassified: dOrange=$dOrange, dRed=$dRed")
        }
        for (rgb in redSamples) {
            val lab = ContinuousColorModel.shadingInvariantLab(rgb)
            val dRed = ContinuousColorModel.whiteReferencedHueDistance(lab, redProto, whiteLab.a, whiteLab.b, false)
            val dOrange = ContinuousColorModel.whiteReferencedHueDistance(lab, orangeProto, whiteLab.a, whiteLab.b, false)
            assertTrue(dRed < dOrange, "Red $rgb misclassified: dRed=$dRed, dOrange=$dOrange")
        }

        // White prototype & low-chroma fallback
        val whiteDist = ContinuousColorModel.whiteReferencedHueDistance(whiteLab, whiteLab, whiteLab.a, whiteLab.b, true)
        assertEquals(0.0, whiteDist, 1e-9)
        val nearWhite = Lab(whiteLab.l - 5.0, whiteLab.a + 1.0, whiteLab.b + 1.0)
        val lowChromaDist = ContinuousColorModel.whiteReferencedHueDistance(nearWhite, orangeProto, whiteLab.a, whiteLab.b, false)
        assertTrue(lowChromaDist > 10.0)
    }

    @Test
    fun `white referenced hue distance keeps white prototype and sub-threshold chroma exact Euclidean`() {
        val whiteProto = Lab(90.0, 0.0, 0.0)
        val yellowProto = Lab(85.0, -5.0, 60.0)
        val saturatedLab = Lab(84.0, -4.0, 55.0)

        fun expectedEuclidean(
            lab: Lab,
            proto: Lab,
        ): Double {
            val dL = lab.l - proto.l
            val da = lab.a - proto.a
            val db = lab.b - proto.b
            return sqrt(0.35 * dL * dL + da * da + db * db)
        }

        // White prototype (isWhiteProto = true) always uses exact Euclidean formula
        val dWhite = ContinuousColorModel.whiteReferencedHueDistance(saturatedLab, whiteProto, whiteProto.a, whiteProto.b, true)
        assertEquals(expectedEuclidean(saturatedLab, whiteProto), dWhite, 1e-12)

        // Zero chroma (cx == 0.0) and sub-threshold chroma (cx == 6.0) use exact Euclidean without NaN
        val zeroChromaLab = Lab(88.0, 0.0, 0.0)
        val dZeroCx = ContinuousColorModel.whiteReferencedHueDistance(zeroChromaLab, yellowProto, whiteProto.a, whiteProto.b, false)
        assertFalse(dZeroCx.isNaN())
        assertEquals(expectedEuclidean(zeroChromaLab, yellowProto), dZeroCx, 1e-12)

        val boundaryCxLab = Lab(88.0, 0.0, 6.0)
        val dBoundaryCx = ContinuousColorModel.whiteReferencedHueDistance(boundaryCxLab, yellowProto, whiteProto.a, whiteProto.b, false)
        assertEquals(expectedEuclidean(boundaryCxLab, yellowProto), dBoundaryCx, 1e-12)

        // Zero prototype chroma (cp == 0.0) and sub-threshold prototype chroma (cp == 6.0)
        val zeroChromaProto = Lab(85.0, 0.0, 0.0)
        val dZeroCp = ContinuousColorModel.whiteReferencedHueDistance(saturatedLab, zeroChromaProto, whiteProto.a, whiteProto.b, false)
        assertFalse(dZeroCp.isNaN())
        assertEquals(expectedEuclidean(saturatedLab, zeroChromaProto), dZeroCp, 1e-12)

        val boundaryCpProto = Lab(85.0, 0.0, 6.0)
        val dBoundaryCp = ContinuousColorModel.whiteReferencedHueDistance(saturatedLab, boundaryCpProto, whiteProto.a, whiteProto.b, false)
        assertEquals(expectedEuclidean(saturatedLab, boundaryCpProto), dBoundaryCp, 1e-12)
    }

    @Test
    fun `white referenced hue distance transitions continuously across cx and cp boundaries at 6 and 20`() {
        val whiteProto = Lab(90.0, 0.0, 0.0)
        val yellowProto = Lab(85.0, -5.0, 60.0)
        val dirLen = hypot(yellowProto.a, yellowProto.b)
        val ux = yellowProto.a / dirLen
        val uy = yellowProto.b / dirLen

        // Continuity across cx = 6.0
        val dCx599 = ContinuousColorModel.whiteReferencedHueDistance(Lab(89.0, 5.99 * ux, 5.99 * uy), yellowProto, 0.0, 0.0, false)
        val dCx600 = ContinuousColorModel.whiteReferencedHueDistance(Lab(89.0, 6.00 * ux, 6.00 * uy), yellowProto, 0.0, 0.0, false)
        val dCx601 = ContinuousColorModel.whiteReferencedHueDistance(Lab(89.0, 6.01 * ux, 6.01 * uy), yellowProto, 0.0, 0.0, false)
        assertTrue(abs(dCx600 - dCx599) < 0.5, "Jump at cx 5.99->6.00: $dCx599 -> $dCx600")
        assertTrue(abs(dCx601 - dCx600) < 0.5, "Jump at cx 6.00->6.01: $dCx600 -> $dCx601")
        assertTrue(abs(dCx601 - dCx599) < 0.5, "Jump across cx 5.99->6.01: $dCx599 -> $dCx601")

        // Continuity across cp = 6.0
        val saturatedLab = Lab(85.0, -5.0, 60.0)
        val dCp599 = ContinuousColorModel.whiteReferencedHueDistance(saturatedLab, Lab(89.0, 5.99 * ux, 5.99 * uy), 0.0, 0.0, false)
        val dCp600 = ContinuousColorModel.whiteReferencedHueDistance(saturatedLab, Lab(89.0, 6.00 * ux, 6.00 * uy), 0.0, 0.0, false)
        val dCp601 = ContinuousColorModel.whiteReferencedHueDistance(saturatedLab, Lab(89.0, 6.01 * ux, 6.01 * uy), 0.0, 0.0, false)
        assertTrue(abs(dCp600 - dCp599) < 0.5, "Jump at cp 5.99->6.00: $dCp599 -> $dCp600")
        assertTrue(abs(dCp601 - dCp600) < 0.5, "Jump at cp 6.00->6.01: $dCp600 -> $dCp601")
        assertTrue(abs(dCp601 - dCp599) < 0.5, "Jump across cp 5.99->6.01: $dCp599 -> $dCp601")

        // Continuity across cx = 20.0
        val dCx1999 = ContinuousColorModel.whiteReferencedHueDistance(Lab(89.0, 19.99 * ux, 19.99 * uy), yellowProto, 0.0, 0.0, false)
        val dCx2000 = ContinuousColorModel.whiteReferencedHueDistance(Lab(89.0, 20.00 * ux, 20.00 * uy), yellowProto, 0.0, 0.0, false)
        val dCx2001 = ContinuousColorModel.whiteReferencedHueDistance(Lab(89.0, 20.01 * ux, 20.01 * uy), yellowProto, 0.0, 0.0, false)
        assertTrue(abs(dCx2000 - dCx1999) < 0.5, "Jump at cx 19.99->20.00: $dCx1999 -> $dCx2000")
        assertTrue(abs(dCx2001 - dCx2000) < 0.5, "Jump at cx 20.00->20.01: $dCx2000 -> $dCx2001")
        assertTrue(abs(dCx2001 - dCx1999) < 0.5, "Jump across cx 19.99->20.01: $dCx1999 -> $dCx2001")

        // Continuity across cp = 20.0
        val dCp1999 = ContinuousColorModel.whiteReferencedHueDistance(saturatedLab, Lab(89.0, 19.99 * ux, 19.99 * uy), 0.0, 0.0, false)
        val dCp2000 = ContinuousColorModel.whiteReferencedHueDistance(saturatedLab, Lab(89.0, 20.00 * ux, 20.00 * uy), 0.0, 0.0, false)
        val dCp2001 = ContinuousColorModel.whiteReferencedHueDistance(saturatedLab, Lab(89.0, 20.01 * ux, 20.01 * uy), 0.0, 0.0, false)
        assertTrue(abs(dCp2000 - dCp1999) < 0.5, "Jump at cp 19.99->20.00: $dCp1999 -> $dCp2000")
        assertTrue(abs(dCp2001 - dCp2000) < 0.5, "Jump at cp 20.00->20.01: $dCp2000 -> $dCp2001")
        assertTrue(abs(dCp2001 - dCp1999) < 0.5, "Jump across cp 19.99->20.01: $dCp1999 -> $dCp2001")

        fun expectedHueWeighted(
            lab: Lab,
            proto: Lab,
            whiteA: Double,
            whiteB: Double,
        ): Double {
            val dL = lab.l - proto.l
            val uxx = lab.a - whiteA
            val uxy = lab.b - whiteB
            val upx = proto.a - whiteA
            val upy = proto.b - whiteB
            val cx = hypot(uxx, uxy)
            val cp = hypot(upx, upy)
            val cosT = ((uxx * upx + uxy * upy) / (cx * cp)).coerceIn(-1.0, 1.0)
            val sinHalf = sqrt(max(0.0, 0.5 * (1.0 - cosT)))
            val dHue = 2.0 * sqrt(cx * cp) * sinHalf
            val dRad = abs(cx - cp)
            return sqrt(0.25 * dL * dL + (1.80 * dHue) * (1.80 * dHue) + (0.22 * dRad) * (0.22 * dRad))
        }

        // Exact match with hue-weighted formula at cMin == 20.0 and above
        assertEquals(expectedHueWeighted(Lab(89.0, 20.00 * ux, 20.00 * uy), yellowProto, 0.0, 0.0), dCx2000, 1e-12)
        assertEquals(expectedHueWeighted(saturatedLab, Lab(89.0, 20.00 * ux, 20.00 * uy), 0.0, 0.0), dCp2000, 1e-12)
        val satLab = Lab(82.0, -3.0, 25.0)
        val actualSat = ContinuousColorModel.whiteReferencedHueDistance(satLab, yellowProto, whiteProto.a, whiteProto.b, false)
        assertEquals(expectedHueWeighted(satLab, yellowProto, whiteProto.a, whiteProto.b), actualSat, 1e-12)

        // Exact midpoint linear blend at cMin = 13.0 (w = (13.0 - 6.0) / 14.0 = 0.5)
        val midLab = Lab(87.0, 13.0 * ux, 13.0 * uy)
        val midActual = ContinuousColorModel.whiteReferencedHueDistance(midLab, yellowProto, 0.0, 0.0, false)
        val midDl = midLab.l - yellowProto.l
        val midDa = midLab.a - yellowProto.a
        val midDb = midLab.b - yellowProto.b
        val midEuc = sqrt(0.35 * midDl * midDl + midDa * midDa + midDb * midDb)
        val midHue = expectedHueWeighted(midLab, yellowProto, 0.0, 0.0)
        assertEquals(0.5 * midEuc + 0.5 * midHue, midActual, 1e-12)

        // Cast-shifted non-zero (whiteA, whiteB): blend keys on white-referenced chroma and keeps margin healthy
        val castWhite = Lab(88.0, 8.0, -12.0)
        val castYellow = Lab(84.0, castWhite.a - 5.0, castWhite.b + 60.0)
        val castWarmWhite = Lab(87.0, castWhite.a - 0.6, castWhite.b + 7.0)
        val castMidLab = Lab(86.0, castWhite.a + 13.0 * ux, castWhite.b + 13.0 * uy)
        val castMidActual = ContinuousColorModel.whiteReferencedHueDistance(castMidLab, castYellow, castWhite.a, castWhite.b, false)
        val castMidDl = castMidLab.l - castYellow.l
        val castMidDa = castMidLab.a - castYellow.a
        val castMidDb = castMidLab.b - castYellow.b
        val castMidEuc = sqrt(0.35 * castMidDl * castMidDl + castMidDa * castMidDa + castMidDb * castMidDb)
        val castMidHue = expectedHueWeighted(castMidLab, castYellow, castWhite.a, castWhite.b)
        assertEquals(0.5 * castMidEuc + 0.5 * castMidHue, castMidActual, 1e-12)
        val castToWhite = ContinuousColorModel.whiteReferencedHueDistance(castWarmWhite, castWhite, castWhite.a, castWhite.b, true)
        val castToYellow = ContinuousColorModel.whiteReferencedHueDistance(castWarmWhite, castYellow, castWhite.a, castWhite.b, false)
        assertTrue(
            castToYellow - castToWhite >= UnreadSlot.MIN_PER_CELL_MARGIN,
            "Cast-shifted warm white margin was ${castToYellow - castToWhite} (< ${UnreadSlot.MIN_PER_CELL_MARGIN})",
        )
    }

    @Test
    fun `slightly warm or cool white stickers keep healthy margin above MIN_PER_CELL_MARGIN`() {
        val whiteProto = Lab(90.0, 0.0, 0.0)
        val yellowProto = Lab(85.0, -5.0, 60.0)
        val blueProto = Lab(45.0, 10.0, -55.0)

        val warmWhite = Lab(89.0, -0.6, 7.0)
        val warmToWhite = ContinuousColorModel.whiteReferencedHueDistance(warmWhite, whiteProto, whiteProto.a, whiteProto.b, true)
        val warmToYellow = ContinuousColorModel.whiteReferencedHueDistance(warmWhite, yellowProto, whiteProto.a, whiteProto.b, false)
        val warmMargin = warmToYellow - warmToWhite
        assertTrue(
            warmMargin >= UnreadSlot.MIN_PER_CELL_MARGIN,
            "Warm white margin vs yellow was $warmMargin (< ${UnreadSlot.MIN_PER_CELL_MARGIN})",
        )

        val coolWhite = Lab(88.0, 1.2, -7.0)
        val coolToWhite = ContinuousColorModel.whiteReferencedHueDistance(coolWhite, whiteProto, whiteProto.a, whiteProto.b, true)
        val coolToBlue = ContinuousColorModel.whiteReferencedHueDistance(coolWhite, blueProto, whiteProto.a, whiteProto.b, false)
        val coolMargin = coolToBlue - coolToWhite
        assertTrue(
            coolMargin >= UnreadSlot.MIN_PER_CELL_MARGIN,
            "Cool white margin vs blue was $coolMargin (< ${UnreadSlot.MIN_PER_CELL_MARGIN})",
        )
    }

    @Test
    fun `balanced 8 per color solver produces exact counts of 8 and optimal pairwise swaps`() {
        val rng = Random(123L)
        repeat(10) {
            val cost =
                Array(48) {
                    DoubleArray(6) {
                        val v = 1.0 + rng.nextDouble() * 49.0
                        v * v
                    }
                }
            val assign = ContinuousColorModel.solveBalanced8PerColor(cost, cap = 8)
            val counts = IntArray(6)
            for (c in assign) counts[c]++
            for (c in 0 until 6) {
                assertEquals(8, counts[c], "Color $c count was ${counts[c]}")
            }
            // Verify optimality against any pairwise swap
            for (i in 0 until 48) {
                for (j in i + 1 until 48) {
                    val ci = assign[i]
                    val cj = assign[j]
                    if (ci == cj) continue
                    val before = cost[i][ci] + cost[j][cj]
                    val after = cost[i][cj] + cost[j][ci]
                    assertTrue(before <= after + 1e-7, "Found improving swap ($i, $j): $before > $after")
                }
            }
        }
    }

    @Test
    fun `grid and quad rotations are consistent and keep center invariant`() {
        val cells = (0 until 9).toList()
        val ccw1 = ContinuousColorModel.rotateGridCcw(cells, 1)
        assertEquals(listOf(2, 5, 8, 1, 4, 7, 0, 3, 6), ccw1)
        assertEquals(4, ccw1[4])
        assertEquals(cells, ContinuousColorModel.rotateGridCw(ccw1, 1))
        assertEquals(cells, ContinuousColorModel.rotateGridCcw(cells, 4))
        assertEquals(cells, ContinuousColorModel.rotateGridCw(cells, 4))

        val q = Quad2D(listOf(Point2D(0.0, 0.0), Point2D(10.0, 0.0), Point2D(10.0, 10.0), Point2D(0.0, 10.0)))
        val rolled = ContinuousColorModel.rollQuad(q, 1)
        assertEquals(q.corners[1], rolled.corners[0])
        assertEquals(q, ContinuousColorModel.rollQuad(rolled, 3))

        // Degenerate balanced solver inputs
        assertEquals(0, ContinuousColorModel.solveBalanced8PerColor(emptyArray()).size)
        assertEquals(0, ContinuousColorModel.solveBalanced8PerColor(arrayOf(doubleArrayOf())).size)
        assertThrows(IllegalArgumentException::class.java) {
            ContinuousColorModel.solveBalanced8PerColor(arrayOf(doubleArrayOf(1.0, 2.0), doubleArrayOf(3.0)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ContinuousColorModel.solveBalanced8PerColor(arrayOf(doubleArrayOf(1.0, 2.0)), cap = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ContinuousColorModel.solveBalanced8PerColor(arrayOf(doubleArrayOf(1.0, 2.0)), cap = -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ContinuousColorModel.solveBalanced8PerColor(
                Array(5) { doubleArrayOf(1.0, 2.0) },
                cap = 2,
            )
        }
    }
}
