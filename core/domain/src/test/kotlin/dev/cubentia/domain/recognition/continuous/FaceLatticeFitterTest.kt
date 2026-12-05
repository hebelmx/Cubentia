package dev.cubentia.domain.recognition.continuous

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot

class FaceLatticeFitterTest {
    @Serializable
    private data class CornerParityFixture(
        val schemaVersion: Int,
        val modelSha256: String,
        val threshold: Double,
        val maxPeaks: Int,
        val stills: List<CornerStill>,
    )

    @Serializable
    private data class CornerStill(
        val group: String,
        val still: String,
        val split: String,
        val width: Int,
        val height: Int,
        val peaks: List<List<Double>>,
        val expectedFaces: Int,
        val expectedSharedEdges: Int,
    )

    /** GH #497: decoder outputs sit on binary fractions; a coordinate round trip moves them by about 1e-13 px. */
    @Test
    fun `peaks that differ by rounding noise fit to the same faces in the same cell order`() {
        // Two real sets of one recorded frame each (model-input pixels), and a regular grid where every spacing ties.
        val sets =
            listOf(
                listOf(
                    Point2D(185.4419687986374, 58.0),
                    Point2D(177.95147554576397, 122.55803120136262),
                    Point2D(234.0970489084721, 134.09704890847206),
                    Point2D(173.80590218305588, 189.5632799267769),
                    Point2D(118.70360457897188, 121.5632799267769),
                    Point2D(245.61180436611178, 74.09704890847206),
                    Point2D(129.70885327458382, 174.70360457897186),
                    Point2D(115.26163578033447, 169.36918210983276),
                    Point2D(125.29639542102815, 73.5147554576397),
                    Point2D(222.24262227118015, 194.24262227118015),
                    Point2D(137.61180436611176, 114.72786682844162),
                ),
                listOf(
                    Point2D(53.51475545763969, 117.29639542102812),
                    Point2D(45.95147554576397, 173.19934648275375),
                    Point2D(97.44196879863738, 177.68459105491638),
                    Point2D(166.50950676202774, 130.04852445423603),
                    Point2D(170.80065351724625, 69.29639542102814),
                    Point2D(110.80065351724623, 65.95147554576397),
                    Point2D(58.145573362708085, 66.29114672541618),
                ),
                List(9) { Point2D(60.25 + (it % 3) * 40.0, 70.5 + (it / 3) * 40.0) },
            )
        val random = Random(497L)
        sets.forEach { points ->
            val expected = FaceLatticeFitter.fit(points)
            assertFalse(expected.isEmpty())
            repeat(200) {
                val noisy = points.map { Point2D(it.x + (random.nextDouble() - 0.5) * 2e-12, it.y + (random.nextDouble() - 0.5) * 2e-12) }
                assertEquals(expected, FaceLatticeFitter.fit(noisy))
            }
        }
    }

    @Test
    fun `lattice fitting prefers a foreshortened shared-edge face over a distant grid`() {
        fun centers(
            left: Double,
            top: Double,
            width: Double,
            jitter: Double = 0.0,
        ): List<Point2D> =
            List(9) { index ->
                val row = index / 3
                val column = index % 3
                val xOffset = if ((row + column) % 2 == 0) jitter else -jitter
                Point2D(left + (column + 0.5) * width / 3 + xOffset, top + (row + 0.5) * 40)
            }

        val front = centers(200.0, 200.0, 120.0)
        val side = centers(337.0, 200.0, 54.0).filterIndexed { index, _ -> index != 4 }
        val distractor = centers(600.0, 600.0, 120.0, jitter = 2.0)

        val fitted = FaceLatticeFitter.fit(front + side + distractor, maxFaces = 2, minInliers = 6)

        assertEquals(listOf((0..8).toList(), (9..16).toList()), fitted.map { it.inlierIndices.sorted() })
    }

    @Test
    fun `corner peaks parity fixture recovers 90 of 90 faces and 90 of 90 shared edges`() {
        val raw =
            requireNotNull(javaClass.classLoader.getResource("fixtures/continuous/corner-peaks-parity.json")) {
                "Missing corner-peaks-parity.json test resource"
            }.readText()
        val fixture = Json.decodeFromString<CornerParityFixture>(raw)

        assertEquals("d18fb2c2fe2bb975cf646877f811718c16775ce6bcde907f12547d143174be7c", fixture.modelSha256)
        assertEquals(0.45, fixture.threshold, 1e-9)
        assertEquals(30, fixture.stills.size)
        assertEquals(14, fixture.stills.count { it.split == "tuning" })
        assertEquals(16, fixture.stills.count { it.split == "heldout" })

        var totalFaces = 0
        var totalSharedEdges = 0

        for (still in fixture.stills) {
            val centers = still.peaks.map { Point2D(it[0], it[1]) }
            val nn1 =
                DoubleArray(centers.size) { i ->
                    var best = Double.POSITIVE_INFINITY
                    for (j in centers.indices) {
                        if (i == j) continue
                        val d = ProjectiveGeometry.distance(centers[i], centers[j])
                        if (d < best) best = d
                    }
                    best
                }.sortedArray()
            val maxScale = maxOf(FaceLatticeFitter.percentile(nn1, 50.0), FaceLatticeFitter.percentile(nn1, 75.0))
            val fitted = FaceLatticeFitter.fit(centers, maxFaces = 3, minInliers = 6)
            assertEquals(
                still.expectedFaces,
                fitted.size,
                "Expected ${still.expectedFaces} faces on ${still.group}/${still.still}, got ${fitted.size}",
            )
            totalFaces += fitted.size

            // Verify every fitted quad is CW, convex, with opposite-edge ratio <= 1.55 and mean_err <= 0.12 * d
            for (face in fitted) {
                assertTrue(ProjectiveGeometry.signedArea2(face.quad.corners) > 0.0, "Quad must be clockwise")
                assertTrue(ProjectiveGeometry.isConvexQuad(face.quad), "Quad must be convex")
                val c = face.quad.corners
                val lens = DoubleArray(4) { k -> ProjectiveGeometry.distance(c[k], c[(k + 1) % 4]) }
                assertTrue(maxOf(lens[0], lens[2]) / minOf(lens[0], lens[2]) <= 1.55)
                assertTrue(maxOf(lens[1], lens[3]) / minOf(lens[1], lens[3]) <= 1.55)
                assertEquals(9, face.gridCenters.size)
                assertTrue(face.inlierIndices.size >= 6)
                assertMatchedCells(face, centers)
                assertTrue(
                    face.meanError.isFinite() && face.meanError >= 0.0 && face.meanError <= 0.12 * maxScale + 1e-6,
                    "meanError=${face.meanError} exceeded 0.12 * $maxScale on ${still.group}/${still.still}",
                )
            }

            var shared = 0
            for (i in fitted.indices) {
                for (j in i + 1 until fitted.size) {
                    if (ProjectiveGeometry.sharedEdge(fitted[i].quad, fitted[j].quad) != null) {
                        shared++
                    }
                }
            }
            assertEquals(
                still.expectedSharedEdges,
                shared,
                "Expected ${still.expectedSharedEdges} shared edges on ${still.group}/${still.still}, got $shared",
            )
            totalSharedEdges += shared
        }

        assertEquals(90, totalFaces)
        assertEquals(90, totalSharedEdges)
    }

    @Test
    fun `unordered centers with bimodal clutter and 2 dropped stickers recover 3 non-overlapping shared-edge quads`() {
        val cfg = SyntheticCubeStream.buildScenarios()[0]
        val frames = SyntheticCubeStream.generateSequence(cfg)
        val fr = frames[25]
        assertEquals(3, fr.visibleFaces.size)

        val rng = Random(42L)
        val unit = listOf(Point2D(0.0, 0.0), Point2D(1.0, 0.0), Point2D(1.0, 1.0), Point2D(0.0, 1.0))
        val gridUv = List(9) { idx -> Point2D((idx % 3) / 3.0 + 1.0 / 6.0, (idx / 3) / 3.0 + 1.0 / 6.0) }
        val centers = mutableListOf<Point2D>()
        for (q in fr.visibleFaces.values) {
            val h = requireNotNull(ProjectiveGeometry.findHomography(unit, q.corners))
            for (uv in gridUv) {
                val p = requireNotNull(ProjectiveGeometry.perspectiveTransform(h, uv))
                centers.add(Point2D(p.x + rng.nextGaussian() * 1.0, p.y + rng.nextGaussian() * 1.0))
            }
        }
        // Drop 2 stickers and add distant tightly-spaced bimodal clutter points
        centers.shuffle(rng)
        val kept = centers.dropLast(2).toMutableList()
        for (k in 0 until 12) {
            kept.add(Point2D(20.0 + (k % 4) * 9.0, 20.0 + (k / 4) * 9.0))
        }

        val fitted = FaceLatticeFitter.fit(kept, maxFaces = 3, minInliers = 6)
        assertEquals(3, fitted.size)
        for (i in fitted.indices) {
            for (j in i + 1 until fitted.size) {
                val inter = ProjectiveGeometry.convexIntersectionArea(fitted[i].quad, fitted[j].quad)
                val minArea = minOf(ProjectiveGeometry.quadArea(fitted[i].quad), ProjectiveGeometry.quadArea(fitted[j].quad))
                assertTrue(inter <= 0.08 * minArea)
            }
        }
        val shared =
            (0 until 3).sumOf { i ->
                (i + 1 until 3).count { j -> ProjectiveGeometry.sharedEdge(fitted[i].quad, fitted[j].quad) != null }
            }
        assertTrue(shared >= 2, "Expected >=2 shared edges among 3 faces, got $shared")
    }

    @Test
    fun `rejects partial 2-row 6-inlier grids and degenerate inputs`() {
        // 2 rows x 3 cols = 6 points: must be rejected because rowsMask != 7
        val twoRows =
            (0 until 2).flatMap { r -> (0 until 3).map { c -> Point2D(100.0 + c * 40.0, 100.0 + r * 40.0) } }
        assertTrue(FaceLatticeFitter.fit(twoRows, maxFaces = 3, minInliers = 6).isEmpty())

        // 3 rows x 2 cols = 6 points: must be rejected because colsMask != 7
        val twoCols =
            (0 until 3).flatMap { r -> (0 until 2).map { c -> Point2D(100.0 + c * 40.0, 100.0 + r * 40.0) } }
        assertTrue(FaceLatticeFitter.fit(twoCols, maxFaces = 3, minInliers = 6).isEmpty())

        // Too few points
        assertTrue(FaceLatticeFitter.fit(twoRows.take(5)).isEmpty())

        // Non-finite points
        val withNan = twoRows + Point2D(Double.NaN, 120.0)
        assertTrue(FaceLatticeFitter.fit(withNan).isEmpty())

        // Scale d_med < 6.0
        val tiny = (0 until 3).flatMap { r -> (0 until 3).map { c -> Point2D(10.0 + c * 3.0, 10.0 + r * 3.0) } }
        assertTrue(FaceLatticeFitter.fit(tiny).isEmpty())
    }

    @Test
    fun `projective DLT homography matches ground-truth perspective transform to sub-micropixel accuracy`() {
        val trueH =
            doubleArrayOf(
                42.0,
                -4.5,
                180.0,
                3.2,
                39.0,
                120.0,
                0.0018,
                -0.0012,
                1.0,
            )
        val src = List(9) { i -> Point2D((i % 3).toDouble(), (i / 3).toDouble()) }
        val dst = src.map { p -> requireNotNull(ProjectiveGeometry.perspectiveTransform(trueH, p)) }

        val est4 =
            requireNotNull(
                ProjectiveGeometry.findHomography(
                    listOf(src[0], src[2], src[8], src[6]),
                    listOf(dst[0], dst[2], dst[8], dst[6]),
                ),
            )
        val est9 = requireNotNull(ProjectiveGeometry.findHomography(src, dst))

        for (i in src.indices) {
            val p4 = requireNotNull(ProjectiveGeometry.perspectiveTransform(est4, src[i]))
            val p9 = requireNotNull(ProjectiveGeometry.perspectiveTransform(est9, src[i]))
            assertTrue(hypot(p4.x - dst[i].x, p4.y - dst[i].y) < 1e-6)
            assertTrue(hypot(p9.x - dst[i].x, p9.y - dst[i].y) < 1e-6)
        }

        // Convex intersection area tests
        val sq1 = Quad2D(listOf(Point2D(0.0, 0.0), Point2D(10.0, 0.0), Point2D(10.0, 10.0), Point2D(0.0, 10.0)))
        val sq2 = Quad2D(listOf(Point2D(5.0, 0.0), Point2D(15.0, 0.0), Point2D(15.0, 10.0), Point2D(5.0, 10.0)))
        val sq3 = Quad2D(listOf(Point2D(20.0, 0.0), Point2D(30.0, 0.0), Point2D(30.0, 10.0), Point2D(20.0, 10.0)))
        assertEquals(50.0, ProjectiveGeometry.convexIntersectionArea(sq1, sq2), 1e-6)
        assertEquals(0.0, ProjectiveGeometry.convexIntersectionArea(sq1, sq3), 1e-6)
        assertEquals(100.0, ProjectiveGeometry.convexIntersectionArea(sq1, sq1), 1e-6)
        assertTrue(abs(ProjectiveGeometry.quadArea(sq1) - 100.0) < 1e-6)
        assertFalse(ProjectiveGeometry.isValidFaceQuad(sq1, dMed = 40.0))

        // Degenerate zero-area point quad must have 0.0 intersection area
        val ptQuad = Quad2D(List(4) { Point2D(5.0, 5.0) })
        assertEquals(0.0, ProjectiveGeometry.convexIntersectionArea(sq1, ptQuad), 1e-9)
        assertEquals(0.0, ProjectiveGeometry.convexIntersectionArea(ptQuad, sq1), 1e-9)

        // Collinear / rank-deficient correspondences must return null homography
        val collinear4 = listOf(Point2D(0.0, 0.0), Point2D(1.0, 0.0), Point2D(2.0, 0.0), Point2D(3.0, 0.0))
        val target4 = listOf(Point2D(0.0, 0.0), Point2D(10.0, 0.0), Point2D(10.0, 10.0), Point2D(0.0, 10.0))
        assertTrue(ProjectiveGeometry.findHomography(collinear4, target4) == null)
        val threeCollinear = listOf(Point2D(0.0, 0.0), Point2D(1.0, 0.0), Point2D(2.0, 0.0), Point2D(1.0, 1.0))
        assertTrue(ProjectiveGeometry.findHomography(threeCollinear, target4) == null)
    }

    @Test
    fun `bimodal multi-scale fallback recovers cube faces when tightly-spaced clutter outnumbers cube centers`() {
        // 18 cube points (2 adjacent 3x3 faces at 40 px spacing) + 24 clutter points at 9 px spacing
        // -> dMed lands on 9 px clutter spacing, while p75 holds the 40 px cube spacing!
        val centers = mutableListOf<Point2D>()
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                centers.add(Point2D(300.0 + c * 40.0, 200.0 + r * 40.0))
                centers.add(Point2D(420.0 + c * 40.0, 200.0 + r * 40.0))
            }
        }
        // Add 24 tightly-spaced clutter points scattered in small pairs/clusters (not a 3x3 face)
        for (k in 0 until 12) {
            val bx = 20.0 + (k % 4) * 55.0
            val by = 20.0 + (k / 4) * 55.0
            centers.add(Point2D(bx, by))
            centers.add(Point2D(bx + 9.0, by + 1.0))
        }
        val fitted = FaceLatticeFitter.fit(centers, maxFaces = 2, minInliers = 6)
        assertEquals(2, fitted.size, "Multi-scale p75 fallback must recover both 40 px cube faces")
        assertTrue(fitted.all { ProjectiveGeometry.quadArea(it.quad) > 8000.0 })
    }

    @Test
    fun `front face plus foreshortened side face both fit and share an edge`() {
        // GH #434 (B4): front face d = 40 px + adjacent foreshortened side face d_short = 16 px, d_long = 40 px (aspect 2.5).
        val centers = mutableListOf<Point2D>()
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                centers.add(Point2D(100.0 + c * 40.0, 100.0 + r * 40.0))
                centers.add(Point2D(208.0 + c * 16.0, 100.0 + r * 40.0))
            }
        }
        val fitted = FaceLatticeFitter.fit(centers, maxFaces = 3, minInliers = 6)
        assertEquals(2, fitted.size, "Both front and foreshortened side face must fit")
        val areas = fitted.map { ProjectiveGeometry.quadArea(it.quad) }.sorted()
        assertEquals(5760.0, areas[0], 50.0)
        assertEquals(14400.0, areas[1], 50.0)
        assertTrue(
            ProjectiveGeometry.sharedEdge(fitted[0].quad, fitted[1].quad) != null,
            "Front and foreshortened side face must share a 2D edge",
        )
    }

    @Test
    fun `three faces with dMed equal to front scale still recover foreshortened third face`() {
        // GH #434 (B4): two frontal faces (d = 40 px, 18 pts) + one foreshortened side face (d_short = 16 px, d_long = 40 px, 9 pts)
        // pins dMed = 40.0 px, where the old 0.48 * dMed = 19.2 px lower bound and 2.3 aspect gate both rejected Face 3.
        val centers = mutableListOf<Point2D>()
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                centers.add(Point2D(100.0 + c * 40.0, 220.0 + r * 40.0)) // Front (outer [80..200] x [200..320])
                centers.add(Point2D(100.0 + c * 40.0, 100.0 + r * 40.0)) // Top (outer [80..200] x [80..200])
                centers.add(Point2D(208.0 + c * 16.0, 220.0 + r * 40.0)) // Foreshortened right (outer [200..248] x [200..320])
            }
        }
        val fitted = FaceLatticeFitter.fit(centers, maxFaces = 3, minInliers = 6)
        assertEquals(3, fitted.size, "All 3 faces must fit when dMed = 40 px")
        val areas = fitted.map { ProjectiveGeometry.quadArea(it.quad) }.sorted()
        assertEquals(5760.0, areas[0], 50.0)
        assertEquals(14400.0, areas[1], 50.0)
        assertEquals(14400.0, areas[2], 50.0)
        val shared =
            (0 until 3).sumOf { i ->
                (i + 1 until 3).count { j -> ProjectiveGeometry.sharedEdge(fitted[i].quad, fitted[j].quad) != null }
            }
        assertTrue(shared >= 2, "Expected >= 2 shared edges among 3 fitted faces, got $shared")
    }

    @Test
    fun `skewed foreshortened side face fits even when 2-step and cross-edge neighbors outrank long axis past cap 5`() {
        // GH #434 (B4): shear dy = -10 px per short step puts 1-step (18.9 px), cross-edge (28.5 px), diagonal (34.0 px),
        // 2-step short (37.7 px), and 2-step diagonal (37.7 px) all strictly closer than the 40 px long-axis neighbors,
        // pushing both long-axis basis vectors past the old 5-neighbor cap.
        val centers = mutableListOf<Point2D>()
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                centers.add(Point2D(100.0 + c * 40.0, 140.0 + r * 40.0))
                centers.add(Point2D(208.0 + c * 16.0, 135.0 + r * 40.0 - c * 10.0))
            }
        }
        val fitted = FaceLatticeFitter.fit(centers, maxFaces = 3, minInliers = 6)
        assertEquals(2, fitted.size, "Skewed foreshortened side face must fit with neighbor cap 8")
        val areas = fitted.map { ProjectiveGeometry.quadArea(it.quad) }.sorted()
        assertEquals(5760.0, areas[0], 80.0)
        assertEquals(14400.0, areas[1], 80.0)
    }

    @Test
    fun `foreshortened grid exceeding aspect 3_0 is rejected while front face still fits`() {
        // GH #434 (B4): d_short = 12 px, d_long = 40 px gives aspect 3.33 > 3.0 (and minLen = 36 < 1.15 * 40).
        // Use minInliers = 8 so a 7-point 45°-rotated rhombus (aspect 1.0, sinTh = 0.384) cannot fit the grid;
        // the true 9-point aspect-3.33 lattice is rejected by the 3.0 basis-aspect and 3.2 quad-aspect gates.
        val centers12 = mutableListOf<Point2D>()
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                centers12.add(Point2D(100.0 + c * 40.0, 100.0 + r * 40.0))
                centers12.add(Point2D(206.0 + c * 12.0, 100.0 + r * 40.0))
            }
        }
        val fitted12 = FaceLatticeFitter.fit(centers12, maxFaces = 3, minInliers = 8)
        assertEquals(1, fitted12.size, "Degenerate aspect 3.33 grid must be rejected")
        assertEquals(14400.0, ProjectiveGeometry.quadArea(fitted12[0].quad), 50.0)

        // At d_short = 9 px, d_long = 40 px (aspect 4.44), even default minInliers = 6 rejects the grid completely.
        val centers9 = mutableListOf<Point2D>()
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                centers9.add(Point2D(100.0 + c * 40.0, 100.0 + r * 40.0))
                centers9.add(Point2D(205.0 + c * 9.0, 100.0 + r * 40.0))
            }
        }
        val fitted9 = FaceLatticeFitter.fit(centers9, maxFaces = 3, minInliers = 6)
        assertEquals(1, fitted9.size, "Degenerate aspect 4.44 grid must be rejected at default minInliers = 6")
        assertEquals(14400.0, ProjectiveGeometry.quadArea(fitted9[0].quad), 50.0)
    }

    @Test
    fun `E4 score-aware fitting recovers foreshortened side face with 4 seed and 3 support peaks and ignores cube-free negative clutter`() {
        // Front face: 9 high-confidence seed peaks
        val peaks = mutableListOf<ScoredPeak>()
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                peaks.add(ScoredPeak(Point2D(100.0 + c * 40.0, 220.0 + r * 40.0), score = 0.9))
            }
        }
        // Foreshortened side face: 4 seeds (score 0.9) + 3 support peaks (score 0.3) = 7 total inliers >= 6
        // Seeds: (0,0), (0,1), (1,0), (2,0)
        peaks.add(ScoredPeak(Point2D(208.0 + 0 * 16.0, 220.0 + 0 * 40.0), score = 0.9))
        peaks.add(ScoredPeak(Point2D(208.0 + 1 * 16.0, 220.0 + 0 * 40.0), score = 0.9))
        peaks.add(ScoredPeak(Point2D(208.0 + 0 * 16.0, 220.0 + 1 * 40.0), score = 0.9))
        peaks.add(ScoredPeak(Point2D(208.0 + 0 * 16.0, 220.0 + 2 * 40.0), score = 0.9))
        // Support peaks: (1,1), (2,1), (2,2)
        peaks.add(ScoredPeak(Point2D(208.0 + 1 * 16.0, 220.0 + 1 * 40.0), score = 0.3))
        peaks.add(ScoredPeak(Point2D(208.0 + 1 * 16.0, 220.0 + 2 * 40.0), score = 0.3))
        peaks.add(ScoredPeak(Point2D(208.0 + 2 * 16.0, 220.0 + 2 * 40.0), score = 0.3))

        val fitted = FaceLatticeFitter.fitScored(peaks, maxFaces = 2, minInliers = 6)
        assertEquals(2, fitted.size, "Foreshortened face with 4 seeds + 3 support peaks must fit")
        assertFalse(fitted[0].trackingOnly)
        assertFalse(fitted[1].trackingOnly)

        // Cube-free negative frame with 15 support peaks (score = 0.3) must emit 0 faces
        val negativePeaks =
            List(15) { i ->
                ScoredPeak(Point2D(50.0 + (i % 4) * 40.0, 50.0 + (i / 4) * 40.0), score = 0.3)
            }
        val negativeFitted = FaceLatticeFitter.fitScored(negativePeaks, maxFaces = 2, minInliers = 6)
        assertTrue(negativeFitted.isEmpty(), "Cube-free negative frame with no seed peaks must emit 0 faces")
    }

    @Test
    fun `E5 shared-edge guided hypothesis fits adjacent side face`() {
        val peaks = mutableListOf<ScoredPeak>()
        // Front face: 9 seed peaks (centers at x = 100, 140, 180; y = 140, 180, 220; outer right edge at x = 200)
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                peaks.add(ScoredPeak(Point2D(100.0 + c * 40.0, 140.0 + r * 40.0), score = 0.95))
            }
        }
        // Adjacent side face sharing right edge: 9 peaks with steep foreshortening (16 px) and shear (-10 px)
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                peaks.add(ScoredPeak(Point2D(208.0 + c * 16.0, 135.0 + r * 40.0 - c * 10.0), score = 0.85))
            }
        }
        val fitted = FaceLatticeFitter.fitScored(peaks, maxFaces = 2, minInliers = 6)
        assertEquals(2, fitted.size, "Adjacent face sharing right edge must fit")
        val edge = ProjectiveGeometry.sharedEdge(fitted[0].quad, fitted[1].quad)
        assertTrue(edge != null, "Faces must share an edge")
    }

    @Test
    fun `temporal fit with only support peaks remains tracking only`() {
        val prior = Quad2D(listOf(Point2D(0.0, 0.0), Point2D(120.0, 0.0), Point2D(120.0, 120.0), Point2D(0.0, 120.0)))
        val support = List(9) { i -> ScoredPeak(Point2D(20.0 + i % 3 * 40.0, 20.0 + i / 3 * 40.0), 0.3) }

        val fit = FaceLatticeFitter.fitScored(support, priorQuads = listOf(prior)).single()

        assertEquals(9, fit.inlierIndices.size)
        assertEquals((0..8).toList(), fit.inlierCells)
        assertTrue(fit.trackingOnly)
    }

    @Test
    fun `E6 temporal prior preserves tracking as trackingOnly on motion blur with 4-5 peaks`() {
        // Prior quad for a face
        val priorQuad =
            Quad2D(
                listOf(
                    Point2D(80.0, 200.0),
                    Point2D(200.0, 200.0),
                    Point2D(200.0, 320.0),
                    Point2D(80.0, 320.0),
                ),
            )
        // Frame with only 5 peaks surviving motion blur (spanning all 3 rows and columns)
        val blurredPeaks =
            listOf(
                ScoredPeak(Point2D(100.0, 220.0), 0.7), // row 0, col 0
                ScoredPeak(Point2D(180.0, 220.0), 0.7), // row 0, col 2
                ScoredPeak(Point2D(140.0, 260.0), 0.7), // row 1, col 1
                ScoredPeak(Point2D(100.0, 300.0), 0.7), // row 2, col 0
                ScoredPeak(Point2D(180.0, 300.0), 0.7), // row 2, col 2
            )
        val fitted = FaceLatticeFitter.fitScored(blurredPeaks, maxFaces = 1, minInliers = 6, priorQuads = listOf(priorQuad))
        assertEquals(1, fitted.size, "Temporal prior should recover face with 5 inliers")
        assertTrue(fitted[0].trackingOnly, "Refined prior with 5 inliers must have trackingOnly = true")
        assertMatchedCells(fitted[0], blurredPeaks.map { it.point })
        assertEquals(listOf(0, 2, 4, 6, 8), fitted[0].inlierCells.sorted())

        // Subgrid shifted peaks failing displacement bound or span check should be rejected
        val shiftedPeaks =
            listOf(
                ScoredPeak(Point2D(160.0, 220.0), 0.7),
                ScoredPeak(Point2D(200.0, 220.0), 0.7),
                ScoredPeak(Point2D(160.0, 260.0), 0.7),
                ScoredPeak(Point2D(200.0, 260.0), 0.7),
            ) // only 2 cols, fails FULL_SPAN_MASK = 7
        val shiftedFitted = FaceLatticeFitter.fitScored(shiftedPeaks, maxFaces = 1, minInliers = 6, priorQuads = listOf(priorQuad))
        assertTrue(shiftedFitted.isEmpty(), "Subgrid with incomplete row/col span must not fit")
    }

    /** GH #498: each inlier peak took one grid cell of its own, and [FittedFace.inlierCells] names those cells. */
    private fun assertMatchedCells(
        face: FittedFace,
        peaks: List<Point2D>,
    ) {
        assertEquals(face.inlierIndices.size, face.inlierCells.size)
        assertEquals(face.inlierCells.distinct().sorted(), face.inlierCells)
        val grid = face.gridCenters
        val reach = 0.5 * ProjectiveGeometry.distance(grid[0], grid[2]) / 2.0
        face.inlierCells.forEach { cell ->
            assertTrue(face.inlierIndices.any { ProjectiveGeometry.distance(peaks[it], grid[cell]) <= reach }, "cell $cell has no peak")
        }
    }

    @Test
    fun `the one grid cell with no peak is the one cell that is not an inlier`() {
        val points = List(9) { Point2D(60.0 + (it % 3) * 40.0, 70.0 + (it / 3) * 40.0) }
        val face = FaceLatticeFitter.fit(points.take(8)).single()
        assertMatchedCells(face, points)
        val missing = (0..8).single { it !in face.inlierCells }
        assertEquals(points[8].x, face.gridCenters[missing].x, 1e-3)
        assertEquals(points[8].y, face.gridCenters[missing].y, 1e-3)
    }
}
