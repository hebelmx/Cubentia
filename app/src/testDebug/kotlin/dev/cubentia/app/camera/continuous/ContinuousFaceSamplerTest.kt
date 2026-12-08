package dev.cubentia.app.camera.continuous

import dev.cubentia.app.camera.ContinuousFrameTap
import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.StickerCenterPeak
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.app.camera.YuvPlane
import dev.cubentia.app.camera.debugview.QuickScanDebugProbe
import dev.cubentia.domain.recognition.continuous.FittedFace
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.Quad2D
import dev.cubentia.domain.recognition.continuous.QuadObservation
import dev.cubentia.domain.recognition.continuous.RgbColor
import dev.cubentia.domain.recognition.continuous.session.SessionInputRegion
import dev.cubentia.domain.recognition.freeface.FreeFaceStep
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToInt

class ContinuousFaceSamplerTest {
    private val sampler = ContinuousFaceSampler()

    private fun renderGridRgb(
        width: Int,
        height: Int,
        left: Int,
        top: Int,
        size: Int,
        cellColors: List<Triple<Int, Int, Int>>,
        centerLogo: Boolean = false,
        glareOnCell: Int? = null,
        localizedGlare: Boolean = false,
        colorAt: (cellIndex: Int, xFromCenter: Int, yFromCenter: Int, color: Triple<Int, Int, Int>) -> Triple<Int, Int, Int> =
            { _, _, _, color -> color },
    ): ByteArray {
        val rgb = ByteArray(width * height * 3) { 20 }
        val cell = size / 3
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                val idx = r * 3 + c
                val x0 = left + c * cell + 2
                val y0 = top + r * cell + 2
                val x1 = left + (c + 1) * cell - 2
                val y1 = top + (r + 1) * cell - 2
                val centerX = (x0 + x1) / 2
                val centerY = (y0 + y1) / 2
                // On the logo-tolerant center, put the spot inside one corner without covering its median.
                val highlightX = centerX + if (idx == 4) cell / 4 - 1 else 0
                val highlightY = centerY + if (idx == 4) cell / 4 else 0
                val highlightHalfWidth = if (idx == 4) cell / 16 else cell / 12
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        var (pr, pg, pb) = colorAt(idx, x - centerX, y - centerY, cellColors[idx])
                        if (centerLogo && idx == 4) {
                            // The off-center logo covers one of the center sampler's corner patches.
                            val cx = centerX - cell / 6
                            val cy = centerY - cell / 6
                            if (abs(x - cx) < cell / 5 && abs(y - cy) < cell / 5) {
                                pr = 15
                                pg = 15
                                pb = 15
                            }
                        }
                        val inHighlight = abs(x - highlightX) < highlightHalfWidth && abs(y - highlightY) < cell / 12
                        if (glareOnCell == idx && (!localizedGlare || inHighlight)) {
                            pr = 254
                            pg = 254
                            pb = 254
                        }
                        val off = (y * width + x) * 3
                        rgb[off] = pr.toByte()
                        rgb[off + 1] = pg.toByte()
                        rgb[off + 2] = pb.toByte()
                    }
                }
            }
        }
        return rgb
    }

    private fun rgbToYuv(
        rgb: ByteArray,
        width: Int,
        height: Int,
    ): YuvFrame {
        val yBuf = ByteBuffer.allocate(width * height)
        val uBuf = ByteBuffer.allocate((width / 2) * (height / 2))
        val vBuf = ByteBuffer.allocate((width / 2) * (height / 2))
        for (y in 0 until height) {
            for (x in 0 until width) {
                val off = (y * width + x) * 3
                val r = rgb[off].toInt() and 0xFF
                val g = rgb[off + 1].toInt() and 0xFF
                val b = rgb[off + 2].toInt() and 0xFF
                yBuf.put(y * width + x, (0.299 * r + 0.587 * g + 0.114 * b).roundToInt().coerceIn(0, 255).toByte())
                if (y % 2 == 0 && x % 2 == 0) {
                    val uvIdx = (y / 2) * (width / 2) + (x / 2)
                    uBuf.put(uvIdx, (128 - 0.168736 * r - 0.331264 * g + 0.5 * b).roundToInt().coerceIn(0, 255).toByte())
                    vBuf.put(uvIdx, (128 + 0.5 * r - 0.418688 * g - 0.081312 * b).roundToInt().coerceIn(0, 255).toByte())
                }
            }
        }
        return YuvFrame(
            y = YuvPlane(yBuf, width, 1),
            u = YuvPlane(uBuf, width / 2, 1),
            v = YuvPlane(vBuf, width / 2, 1),
            left = 0,
            top = 0,
            right = width,
            bottom = height,
        )
    }

    private fun sampleRgbAndYuv(
        rgb: ByteArray,
        width: Int,
        height: Int,
        face: FittedFace,
    ): Map<String, QuadObservation> =
        mapOf(
            "RGB" to checkNotNull(sampler.sampleRgb(rgb, width, height, face)),
            "YUV" to checkNotNull(sampler.sample(rgbToYuv(rgb, width, height), rotationDegrees = 0, face = face)),
        )

    private fun assertColorNear(
        expected: Triple<Int, Int, Int>,
        actual: RgbColor,
        sample: String,
    ) {
        assertEquals(expected.first.toDouble(), actual.r, 5.0, "$sample red")
        assertEquals(expected.second.toDouble(), actual.g, 5.0, "$sample green")
        assertEquals(expected.third.toDouble(), actual.b, 5.0, "$sample blue")
    }

    private fun faceFor(
        left: Double,
        top: Double,
        size: Double,
    ): FittedFace {
        val quad =
            Quad2D(
                listOf(
                    Point2D(left, top),
                    Point2D(left + size, top),
                    Point2D(left + size, top + size),
                    Point2D(left, top + size),
                ),
            )
        val centers =
            List(9) { idx ->
                Point2D(left + (idx % 3 + 0.5) * size / 3.0, top + (idx / 3 + 0.5) * size / 3.0)
            }
        return FittedFace(quad = quad, score = 1.0, inlierIndices = (0..8).toList(), gridCenters = centers, meanError = 0.0)
    }

    @Test
    fun `tracking-only fits keep their geometry without collecting sticker colors`() {
        val face = faceFor(20.0, 20.0, 96.0).copy(trackingOnly = true)
        val rgb = ByteArray(140 * 140 * 3) { 0xff.toByte() }

        for (observation in sampleRgbAndYuv(rgb, 140, 140, face).values) {
            assertEquals(face.quad, observation.quad)
            assertTrue(observation.trackingOnly)
            assertTrue(observation.cellQualities.all { it == 0.0 })
            assertFalse(observation.hasGlare)
        }
    }

    @Test
    fun `samples 9 cell colors accurately and resists a dark center logo`() {
        val colors =
            listOf(
                Triple(210, 40, 42), // R
                Triple(40, 175, 75), // G
                Triple(30, 95, 210), // B
                Triple(230, 210, 35), // Y
                Triple(245, 245, 245), // Bright white center with a dark logo
                Triple(235, 120, 32), // O
                Triple(30, 95, 210), // B
                Triple(210, 40, 42), // R
                Triple(40, 175, 75), // G
            )
        val rgb = renderGridRgb(240, 240, left = 48, top = 48, size = 144, cellColors = colors, centerLogo = true)
        val face = faceFor(48.0, 48.0, 144.0)

        val rgbObs = checkNotNull(sampler.sampleRgb(rgb, 240, 240, face))
        assertFalse(rgbObs.hasGlare)
        assertTrue(rgbObs.sharpness in 0.2..1.0)
        assertTrue(rgbObs.cellQualities[4] >= 0.5)
        // All cells, including the center with a logo, match their painted RGBs.
        for (i in 0 until 9) {
            assertEquals(colors[i].first.toDouble(), rgbObs.cellRgbs[i].r, 8.0)
            assertEquals(colors[i].second.toDouble(), rgbObs.cellRgbs[i].g, 8.0)
            assertEquals(colors[i].third.toDouble(), rgbObs.cellRgbs[i].b, 8.0)
        }

        // YUV sampling matches RGB sampling closely.
        val yuv = rgbToYuv(rgb, 240, 240)
        val yuvObs = checkNotNull(sampler.sample(yuv, rotationDegrees = 0, face = face))
        assertFalse(yuvObs.hasGlare)
        assertTrue(yuvObs.cellQualities[4] >= 0.5)
        for (i in 0 until 9) {
            assertEquals(colors[i].first.toDouble(), yuvObs.cellRgbs[i].r, 12.0)
            assertEquals(colors[i].second.toDouble(), yuvObs.cellRgbs[i].g, 12.0)
            assertEquals(colors[i].third.toDouble(), yuvObs.cellRgbs[i].b, 12.0)
        }
    }

    @Test
    fun `clean bright stickers stay readable without triggering glare in RGB and YUV`() {
        val colors =
            listOf(
                Triple(245, 245, 245), // Neutral white
                Triple(254, 246, 229), // Warm white
                Triple(229, 246, 254), // Cool white
                Triple(255, 250, 185), // Pastel yellow
                Triple(248, 244, 242), // Bright white center
                Triple(252, 240, 30), // Neon yellow
                Triple(210, 40, 42),
                Triple(40, 175, 75),
                Triple(30, 95, 210),
            )
        val rgb =
            renderGridRgb(240, 240, left = 48, top = 48, size = 144, cellColors = colors) { cellIndex, x, _, color ->
                val offset = if (cellIndex == 1 || cellIndex == 2) x / 2 else 0
                val (r, g, b) = color
                Triple((r + offset).coerceAtMost(255), (g + offset).coerceAtMost(255), (b + offset).coerceAtMost(255))
            }
        val face = faceFor(48.0, 48.0, 144.0)
        for ((source, obs) in sampleRgbAndYuv(rgb, 240, 240, face)) {
            assertFalse(obs.hasGlare, source)
            for ((index, quality) in obs.cellQualities.withIndex()) {
                assertTrue(quality >= 0.5, "$source cell $index quality: $quality")
                assertColorNear(colors[index], obs.cellRgbs[index], "$source cell $index")
            }
        }
    }

    @Test
    fun `pastel lighting variations and sparse contamination of white do not trigger glare in RGB and YUV`() {
        val colors =
            listOf(
                Triple(255, 252, 215), // Median of the strong pastel-yellow ramp
                Triple(245, 245, 245), // White with a small saturated artifact
                Triple(255, 255, 220), // Pastel yellow with a faint clipped ramp
                Triple(230, 210, 35),
                Triple(255, 255, 220), // Pastel center with a bright band in its right corner patches
                Triple(255, 255, 220), // Pastel yellow with a compact, low-contrast bright area
                Triple(40, 175, 75),
                Triple(30, 95, 210),
                Triple(245, 245, 245),
            )
        // A 95-pixel quad maps directly to the sampler's 96 pixel centers, including both ends.
        val face = faceFor(48.0, 48.0, 95.0)
        val rgb =
            renderGridRgb(240, 240, left = 48, top = 48, size = 96, cellColors = colors) { cell, x, y, color ->
                when (cell) {
                    0 -> {
                        val b = (185 + 4 * (x + 8)).coerceIn(185, 245)
                        Triple((1.2 * b).roundToInt().coerceAtMost(255), (1.17 * b).roundToInt().coerceAtMost(255), b)
                    }

                    1 -> {
                        if (abs(x) < 2 && abs(y) < 2) Triple(190, 234, 70) else color
                    }

                    2 -> {
                        Triple(255, 255, (220 + 4 * (x - 2).coerceAtLeast(0)).coerceAtMost(241))
                    }

                    4 -> {
                        Triple(255, 255, (220 + 7 * (x - 6).coerceAtLeast(0)).coerceAtMost(241))
                    }

                    5 -> {
                        val distance = maxOf(abs(x), abs(y))
                        Triple(255, 255, (241 - 7 * (distance - 2).coerceAtLeast(0)).coerceAtLeast(220))
                    }

                    else -> {
                        color
                    }
                }
            }
        for ((source, obs) in sampleRgbAndYuv(rgb, 240, 240, face)) {
            assertFalse(obs.hasGlare, source)
            for (cell in listOf(0, 1, 2, 4, 5)) {
                assertTrue(obs.cellQualities[cell] >= 0.5, "$source cell $cell quality: ${obs.cellQualities[cell]}")
                assertColorNear(colors[cell], obs.cellRgbs[cell], "$source cell $cell")
            }
        }
    }

    @Test
    fun `localized highlights and washed-out samples lower only the affected cell quality in RGB and YUV`() {
        val colors = List(9) { Triple(252, 240, 30) }
        val face = faceFor(48.0, 48.0, 144.0)
        val cleanRgb = renderGridRgb(240, 240, left = 48, top = 48, size = 144, cellColors = colors)
        val cleanObs = checkNotNull(sampler.sampleRgb(cleanRgb, 240, 240, face))
        assertFalse(cleanObs.hasGlare)

        for (cell in listOf(2, 4)) {
            for (localized in listOf(true, false)) {
                val rgb =
                    renderGridRgb(
                        240,
                        240,
                        left = 48,
                        top = 48,
                        size = 144,
                        cellColors = colors,
                        glareOnCell = cell,
                        localizedGlare = localized,
                    )
                for ((source, obs) in sampleRgbAndYuv(rgb, 240, 240, face)) {
                    val evidence = "$source cell=$cell localized=$localized"
                    if (localized) {
                        assertTrue(obs.hasGlare, evidence)
                        assertTrue(obs.cellQualities[cell] < cleanObs.cellQualities[cell] * 0.5, evidence)
                    } else {
                        // A fully washed-out (uniform) cell is treated as a clean sticker, not glare.
                        assertFalse(obs.hasGlare, evidence)
                    }
                    for ((index, quality) in obs.cellQualities.withIndex()) {
                        if (index != cell) assertTrue(quality >= 0.5, "$evidence unaffected cell $index quality: $quality")
                    }
                }
            }
        }
    }

    @Test
    fun `compact near-neutral majority triggers glare even with low contrast in RGB and YUV`() {
        val colors = List(9) { Triple(255, 250, 210) }
        // Pixel centers for indices 48..143 sit at 48.5..143.5 in continuous edge-coordinates (GH #438).
        val face = faceFor(48.5, 48.5, 95.0)
        for (level in listOf(238, 239, 249, 250)) {
            val rgb =
                renderGridRgb(240, 240, left = 48, top = 48, size = 96, cellColors = colors) { cell, x, y, color ->
                    // The 12×12 patch covers a majority of the 16×16 sample and aligns with YUV chroma blocks.
                    if (cell == 0 && x in -6 until 6 && y in -6 until 6) Triple(level, level, level) else color
                }
            val isHighlight = level >= 239
            val expectedQuality = if (isHighlight) 0.0..0.12 else 0.5..1.0
            for ((source, obs) in sampleRgbAndYuv(rgb, 240, 240, face)) {
                val evidence = "$source RGB level $level"
                assertEquals(isHighlight, obs.hasGlare, evidence)
                assertTrue(obs.cellQualities[0] in expectedQuality, "$evidence cell quality: ${obs.cellQualities[0]}")
                assertTrue(obs.cellQualities.drop(1).all { it >= 0.5 }, evidence)
            }
        }
    }

    @Test
    fun `uniform neutral stickers do not trigger glare at the washout boundary in RGB and YUV`() {
        val face = faceFor(48.0, 48.0, 144.0)
        for (level in listOf(249, 250)) {
            val colors = List(9) { Triple(level, level, level) }
            val rgb = renderGridRgb(240, 240, left = 48, top = 48, size = 144, cellColors = colors)
            for ((source, obs) in sampleRgbAndYuv(rgb, 240, 240, face)) {
                assertFalse(obs.hasGlare, "$source RGB level $level")
                for ((index, quality) in obs.cellQualities.withIndex()) {
                    assertTrue(quality >= 0.5, "$source RGB level $level cell $index quality: $quality")
                }
            }
        }
    }

    @Test
    fun `mostly washed-out sticker still triggers glare with a few darker samples in RGB and YUV`() {
        val colors = List(9) { cell -> if (cell == 0) Triple(254, 254, 254) else Triple(252, 240, 30) }
        // Pixel centers for indices 48..143 sit at 48.5..143.5 in continuous edge-coordinates (GH #438).
        val face = faceFor(48.5, 48.5, 95.0)
        val rgb =
            renderGridRgb(240, 240, left = 48, top = 48, size = 96, cellColors = colors) { cell, x, _, color ->
                // One of the 16 retained columns is darker, leaving 93.75% near the ceiling.
                if (cell == 0 && x == 0) Triple(231, 231, 231) else color
            }
        for ((source, obs) in sampleRgbAndYuv(rgb, 240, 240, face)) {
            assertTrue(obs.hasGlare, source)
            assertTrue(obs.cellQualities[0] < 0.5, "$source washed-out cell quality: ${obs.cellQualities[0]}")
            assertTrue(obs.cellQualities.drop(1).all { it >= 0.5 }, source)
        }
    }

    @Test
    fun `degenerate inputs return null and pipeline maps tracked quads to view fractions`() {
        val emptyYuv =
            YuvFrame(
                YuvPlane(ByteBuffer.allocate(1), 1, 1),
                YuvPlane(ByteBuffer.allocate(1), 1, 1),
                YuvPlane(ByteBuffer.allocate(1), 1, 1),
                0,
                0,
                0,
                0,
            )
        assertNull(sampler.sample(emptyYuv, 0, faceFor(0.0, 0.0, 100.0)))
        assertNull(sampler.sampleRgb(ByteArray(0), 0, 0, faceFor(0.0, 0.0, 100.0)))

        val colors = List(9) { idx -> Triple(200 - idx * 12, 80 + idx * 12, 120) }
        val rgb = renderGridRgb(240, 240, left = 48, top = 48, size = 144, cellColors = colors)
        val yuv = rgbToYuv(rgb, 240, 240)
        val face = faceFor(48.0, 48.0, 144.0)
        val fakeDetector =
            object : StickerCenterDetector {
                override val unavailable = false

                override fun detect(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                ): StickerCenterDetection =
                    StickerCenterDetection(
                        peaks = face.gridCenters.map { p -> StickerCenterPeak(p.x, p.y, 0.95f, p.x / 240.0, p.y / 240.0) },
                        uprightWidth = 240,
                        uprightHeight = 240,
                    )
            }
        val pipeline = ContinuousScanPipeline(fakeDetector)
        // A frame of a single face is read as one face and outlined; once enough reads agree, the reader has seen a side.
        var index = 0

        fun next() =
            pipeline
                .processFrame(index, yuv, 0, viewWidth = 480, viewHeight = 480, sensorTimestampNs = (1_000L + index * 100L) * 1_000_000L)
                .also { index++ }
        var frame1 = next()
        var seen = frame1.free.progress.sides
        while (seen.isEmpty() && index < 100) {
            frame1 = next()
            seen = frame1.free.progress.sides
        }
        assertEquals(1, frame1.free.facesRead)
        assertEquals(1, seen.size)
        assertEquals(1, frame1.fittedFaces.size)
        assertEquals(1, frame1.viewOverlays.size)
        frame1.viewOverlays.single().viewCorners.forEach { corner ->
            assertTrue(corner.x in 0.0..1.0 && corner.y in 0.0..1.0, corner.toString())
        }

        // An invalid crop after a read frame keeps the accumulated scan state; after reset() it starts over.
        val stale = pipeline.processFrame(index, emptyYuv, rotationDegrees = 0, viewWidth = 480, viewHeight = 480)
        assertTrue(stale.skipped)
        assertSame(frame1.free.progress, stale.free.progress)
        assertEquals(0, stale.free.facesRead)
        assertTrue(stale.fittedFaces.isEmpty())
        assertTrue(stale.viewOverlays.isEmpty())
        pipeline.reset()
        val fresh = pipeline.processFrame(0, emptyYuv, rotationDegrees = 0, viewWidth = 480, viewHeight = 480)
        val freshProgress = fresh.free.progress
        assertTrue(freshProgress.sides.isEmpty())
        assertNull(fresh.free.accepted)
    }

    @Test
    fun `rotated YUV frames read the same pixels as the upright image on both axes`() {
        // A 3-levels-per-pixel ramp: reading one pixel off shifts every cell by 3, far above the 1.5 tolerance.
        val uprightW = 84
        val uprightH = 80
        val face = faceFor(12.0, 10.0, 60.0)
        for (alongX in listOf(true, false)) {
            val uprightRgb = ByteArray(uprightW * uprightH * 3)
            for (uy in 0 until uprightH) {
                for (ux in 0 until uprightW) {
                    val level = (3 * (if (alongX) ux else uy)).toByte()
                    val off = (uy * uprightW + ux) * 3
                    uprightRgb[off] = level
                    uprightRgb[off + 1] = level
                    uprightRgb[off + 2] = level
                }
            }
            val expected = checkNotNull(sampler.sampleRgb(uprightRgb, uprightW, uprightH, face)).cellRgbs.map { it.g }
            for (rot in listOf(0, 90, 180, 270)) {
                val rawW = if (rot % 180 == 90) uprightH else uprightW
                val rawH = if (rot % 180 == 90) uprightW else uprightH
                val yArr = ByteArray(rawW * rawH)
                for (ry in 0 until rawH) {
                    for (rx in 0 until rawW) {
                        val (ux, uy) =
                            when (rot) {
                                0 -> rx to ry
                                90 -> (rawH - 1 - ry) to rx
                                180 -> (rawW - 1 - rx) to (rawH - 1 - ry)
                                else -> ry to (rawW - 1 - rx)
                            }
                        yArr[ry * rawW + rx] = uprightRgb[(uy * uprightW + ux) * 3]
                    }
                }
                val chroma = ByteArray((rawW / 2) * (rawH / 2)) { 128.toByte() }
                val frame =
                    YuvFrame(
                        y = YuvPlane(ByteBuffer.wrap(yArr), rawW, 1),
                        u = YuvPlane(ByteBuffer.wrap(chroma), rawW / 2, 1),
                        v = YuvPlane(ByteBuffer.wrap(chroma), rawW / 2, 1),
                        left = 0,
                        top = 0,
                        right = rawW,
                        bottom = rawH,
                    )
                val obs = checkNotNull(sampler.sample(frame, rotationDegrees = rot, face = face))
                for (i in 0 until 9) {
                    assertEquals(expected[i], obs.cellRgbs[i].g, 1.5, "alongX=$alongX rot=$rot cell=$i")
                }
            }
        }
    }

    @Test
    fun `continuous edge-coordinate quad aligns to exact geometric pixel center with zero half-pixel drift across all rotations`() {
        // GH #438: 4 levels/px ramp makes a 0.5 px shift produce a 2.0-level error, far above the 0.5 tolerance.
        val uprightW = 64
        val uprightH = 60
        val left = 10.0
        val top = 8.0
        val size = 36.0
        val face = faceFor(left, top, size)
        // Pixels spanned by [left, left + size) are indices left..(left + size - 1); geometric midpoint is left + (size - 1) / 2.
        val expectedMidX = 4.0 * (left + (size - 1.0) / 2.0)
        val expectedMidY = 4.0 * (top + (size - 1.0) / 2.0)

        for (alongX in listOf(true, false)) {
            val uprightRgb = ByteArray(uprightW * uprightH * 3)
            for (uy in 0 until uprightH) {
                for (ux in 0 until uprightW) {
                    val level = (4 * (if (alongX) ux else uy)).toByte()
                    val off = (uy * uprightW + ux) * 3
                    uprightRgb[off] = level
                    uprightRgb[off + 1] = level
                    uprightRgb[off + 2] = level
                }
            }
            val rgbObs = checkNotNull(sampler.sampleRgb(uprightRgb, uprightW, uprightH, face))
            val expectedMid = if (alongX) expectedMidX else expectedMidY
            // Use symmetric middle-column (1, 7) or middle-row (3, 5) cells; cell 4 drops 1 of 4 corners by design.
            val midCells = if (alongX) listOf(1, 7) else listOf(3, 5)
            for (cell in midCells) {
                assertEquals(expectedMid, rgbObs.cellRgbs[cell].g, 0.5, "sampleRgb cell=$cell alongX=$alongX")
            }

            for (rot in listOf(0, 90, 180, 270)) {
                val rawW = if (rot % 180 == 90) uprightH else uprightW
                val rawH = if (rot % 180 == 90) uprightW else uprightH
                val yArr = ByteArray(rawW * rawH)
                for (ry in 0 until rawH) {
                    for (rx in 0 until rawW) {
                        val (ux, uy) =
                            when (rot) {
                                0 -> rx to ry
                                90 -> (rawH - 1 - ry) to rx
                                180 -> (rawW - 1 - rx) to (rawH - 1 - ry)
                                else -> ry to (rawW - 1 - rx)
                            }
                        yArr[ry * rawW + rx] = uprightRgb[(uy * uprightW + ux) * 3]
                    }
                }
                val chroma = ByteArray((rawW / 2) * (rawH / 2)) { 128.toByte() }
                val frame =
                    YuvFrame(
                        y = YuvPlane(ByteBuffer.wrap(yArr), rawW, 1),
                        u = YuvPlane(ByteBuffer.wrap(chroma), rawW / 2, 1),
                        v = YuvPlane(ByteBuffer.wrap(chroma), rawW / 2, 1),
                        left = 0,
                        top = 0,
                        right = rawW,
                        bottom = rawH,
                    )
                val yuvObs = checkNotNull(sampler.sample(frame, rotationDegrees = rot, face = face))
                for (cell in midCells) {
                    assertEquals(expectedMid, yuvObs.cellRgbs[cell].g, 0.5, "sample cell=$cell alongX=$alongX rot=$rot")
                }
                for (i in 0 until 9) {
                    assertEquals(rgbObs.cellRgbs[i].g, yuvObs.cellRgbs[i].g, 0.5, "alongX=$alongX rot=$rot cell=$i")
                }
            }
        }
    }

    @Test
    fun `stickered black-body center cell tolerates 2-3 px homography offset without border clipping and still rejects centered logos`() {
        // GH #438: 96x96 face (32 px/cell) with 3 px black plastic borders around each sticker (1 warp px == 1 image px).
        val width = 160
        val height = 160
        val left = 32
        val top = 32
        val size = 96
        val cell = size / 3
        val border = 3
        val colors =
            listOf(
                Triple(210, 40, 42),
                Triple(40, 175, 75),
                Triple(30, 95, 210),
                Triple(230, 210, 35),
                Triple(230, 230, 230), // W center
                Triple(235, 120, 32),
                Triple(30, 95, 210),
                Triple(210, 40, 42),
                Triple(40, 175, 75),
            )

        fun renderStickered(withLogo: Boolean): ByteArray {
            val rgb = ByteArray(width * height * 3) { 18 }
            for (r in 0 until 3) {
                for (c in 0 until 3) {
                    val idx = r * 3 + c
                    val (cr, cg, cb) = colors[idx]
                    val x0 = left + c * cell + border
                    val y0 = top + r * cell + border
                    val x1 = left + (c + 1) * cell - border
                    val y1 = top + (r + 1) * cell - border
                    val cornerPatchX0 = left + c * cell + 6
                    val cornerPatchY0 = top + r * cell + 6
                    for (y in y0 until y1) {
                        for (x in x0 until x1) {
                            var pr = cr
                            var pg = cg
                            var pb = cb
                            // Overlaps the top-left 6x6 corner patch ([38..44) in warp coords) to exercise 3-of-4 rejection.
                            if (withLogo && idx == 4 && x in cornerPatchX0 until cornerPatchX0 + 8 &&
                                y in cornerPatchY0 until cornerPatchY0 + 8
                            ) {
                                pr = 15
                                pg = 15
                                pb = 15
                            }
                            val off = (y * width + x) * 3
                            rgb[off] = pr.toByte()
                            rgb[off + 1] = pg.toByte()
                            rgb[off + 2] = pb.toByte()
                        }
                    }
                }
            }
            return rgb
        }

        val cleanRgb = renderStickered(withLogo = false)
        val cleanYuv = rgbToYuv(cleanRgb, width, height)
        val baselineRgb =
            checkNotNull(sampler.sampleRgb(cleanRgb, width, height, faceFor(left.toDouble(), top.toDouble(), size.toDouble())))
        val baselineYuv = checkNotNull(sampler.sample(cleanYuv, 0, faceFor(left.toDouble(), top.toDouble(), size.toDouble())))

        for ((dx, dy) in listOf(-3.0 to -3.0, -2.5 to -2.5, 2.5 to 2.5, 3.0 to 3.0, 3.0 to -2.5)) {
            val shiftedFace = faceFor(left + dx, top + dy, size.toDouble())
            val obsRgb = checkNotNull(sampler.sampleRgb(cleanRgb, width, height, shiftedFace))
            assertTrue(
                obsRgb.cellRgbs[4].r > 220 && obsRgb.cellRgbs[4].g > 220 && obsRgb.cellRgbs[4].b > 220,
                "offset=($dx,$dy) rgb=${obsRgb.cellRgbs[4]}",
            )
            assertTrue(
                obsRgb.cellQualities[4] >= baselineRgb.cellQualities[4] * 0.90,
                "offset=($dx,$dy) q=${obsRgb.cellQualities[4]} baseline=${baselineRgb.cellQualities[4]}",
            )

            val obsYuv = checkNotNull(sampler.sample(cleanYuv, 0, shiftedFace))
            assertTrue(
                obsYuv.cellRgbs[4].r > 220 && obsYuv.cellRgbs[4].g > 220 && obsYuv.cellRgbs[4].b > 220,
                "offset=($dx,$dy) yuv=${obsYuv.cellRgbs[4]}",
            )
            assertTrue(
                obsYuv.cellQualities[4] >= baselineYuv.cellQualities[4] * 0.90,
                "offset=($dx,$dy) q=${obsYuv.cellQualities[4]} baseline=${baselineYuv.cellQualities[4]}",
            )
        }

        // Logo overlapping one of the four [0.20..0.80] corner patches is rejected by 3-of-4 corner consistency.
        val logoRgb = renderStickered(withLogo = true)
        val logoObs = checkNotNull(sampler.sampleRgb(logoRgb, width, height, faceFor(left.toDouble(), top.toDouble(), size.toDouble())))
        assertFalse(logoObs.hasGlare)
        assertTrue(
            logoObs.cellRgbs[4].r > 220 && logoObs.cellRgbs[4].g > 220 && logoObs.cellRgbs[4].b > 220,
            "logo center=${logoObs.cellRgbs[4]}",
        )
        assertTrue(
            logoObs.cellQualities[4] >= baselineRgb.cellQualities[4] * 0.90,
            "logo q=${logoObs.cellQualities[4]} baseline=${baselineRgb.cellQualities[4]}",
        )
    }

    @Test
    fun `retains RGB faces with six to nine valid sample regions`() {
        val rgb = ByteArray(240 * 240 * 3) { 96 }
        // The quad's outer margin can leave the image without any sticker sampling region leaving it.
        val marginOut = faceFor(-5.0, 48.0, 144.0)

        fun slantedFace(top: Double): FittedFace =
            marginOut.copy(
                quad =
                    Quad2D(
                        listOf(
                            Point2D(48.0, top),
                            Point2D(192.0, top + 60.0),
                            Point2D(192.0, top + 204.0),
                            Point2D(48.0, top + 144.0),
                        ),
                    ),
            )

        for ((face, masked) in listOf(
            marginOut to emptySet(),
            slantedFace(-30.0) to setOf(0),
            slantedFace(-45.0) to setOf(0, 1),
            faceFor(-48.0, 48.0, 144.0) to setOf(0, 3, 6),
            faceFor(48.0, -48.0, 144.0) to setOf(0, 1, 2),
            faceFor(144.0, 48.0, 144.0) to setOf(2, 5, 8),
            faceFor(48.0, 144.0, 144.0) to setOf(6, 7, 8),
        )) {
            val obs = checkNotNull(sampler.sampleRgb(rgb, 240, 240, face))
            assertEquals(face.quad, obs.quad)
            assertEquals(
                masked,
                obs.cellQualities.indices
                    .filter { obs.cellQualities[it] == 0.0 }
                    .toSet(),
            )
            for (i in obs.cellRgbs.indices) {
                val expected = if (i in masked) RgbColor(0.0, 0.0, 0.0) else RgbColor(96.0, 96.0, 96.0)
                assertEquals(expected, obs.cellRgbs[i], "cell=$i")
            }
        }
        assertNull(sampler.sampleRgb(rgb, 240, 240, faceFor(-48.0, -48.0, 144.0)))
        assertNull(sampler.sampleRgb(rgb, 240, 240, faceFor(48.0, 48.0, 0.0)))
        val (tl, tr, br, bl) = marginOut.quad.corners
        val crossed = marginOut.copy(quad = Quad2D(listOf(tl, br, tr, bl)))
        assertNull(sampler.sampleRgb(rgb, 240, 240, crossed))
    }

    @Test
    fun `perspective projection masks only the clipped region and rejects five usable cells before reading planes`() {
        val rgb = ByteArray(240 * 240 * 3) { 96 }
        val base = faceFor(48.0, 48.0, 144.0)
        val perspective =
            base.copy(
                quad = Quad2D(listOf(Point2D(48.0, -42.0), Point2D(192.0, 18.0), Point2D(170.0, 158.0), Point2D(62.0, 119.0))),
            )
        val obs = checkNotNull(sampler.sampleRgb(rgb, 240, 240, perspective))
        assertEquals(listOf(0), obs.cellQualities.indices.filter { obs.cellQualities[it] == 0.0 })

        // The left column and the first two cells of the top row overlap at cell 0, leaving five usable cells.
        val fiveUsable =
            base.copy(
                quad = Quad2D(listOf(Point2D(-48.0, -45.0), Point2D(96.0, 15.0), Point2D(96.0, 159.0), Point2D(-48.0, 99.0))),
            )
        assertNull(sampler.sampleRgb(rgb, 240, 240, fiveUsable))
        val shortPlane = YuvPlane(ByteBuffer.allocate(1), 240, 1)
        val unreadable = YuvFrame(shortPlane, shortPlane, shortPlane, 0, 0, 240, 240)
        assertNull(sampler.sample(unreadable, 0, fiveUsable))
    }

    @Test
    fun `pipeline tracks a face while the crop edge clips stickers and samples them again when restored`() {
        val colors = List(9) { idx -> Triple(200 - idx * 12, 80 + idx * 12, 120) }
        val yuv = rgbToYuv(renderGridRgb(240, 240, 48, 48, 144, colors), 240, 240)
        val face = faceFor(48.0, 48.0, 144.0)
        val detector =
            object : StickerCenterDetector {
                override val unavailable = false

                override fun detect(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                ): StickerCenterDetection =
                    StickerCenterDetection(
                        peaks =
                            face.gridCenters.map { p ->
                                // Relative to the frame handed over, which is the tracked region of the crop on some frames.
                                val x = p.x - frame.left
                                val y = p.y - frame.top
                                StickerCenterPeak(x, y, 0.95f, x / frame.width, y / frame.height)
                            },
                        uprightWidth = frame.width,
                        uprightHeight = frame.height,
                    )
            }
        val qualities = mutableListOf<List<Double>>()
        val pipeline = ContinuousScanPipeline(detector, timings = null, probe = QuickScanDebugProbe(debugView = { false }))
        pipeline.tap =
            object : ContinuousFrameTap {
                override fun modelInputBuffer(frameIndex: Int): ByteArray? = null

                override fun onFrame(
                    frameIndex: Int,
                    observations: List<QuadObservation>,
                    detection: StickerCenterDetection,
                    modelInputFilled: Boolean,
                    preview: SessionInputRegion?,
                    step: FreeFaceStep?,
                    sidesSeen: Int,
                ) {
                    qualities.add(observations.single().cellQualities)
                }

                override fun onSkippedFrame(frameIndex: Int) = error("Frame $frameIndex was skipped")

                override fun frameDone(
                    sensorTimestampNs: Long,
                    analyzerNs: Long,
                    rotation: Int,
                    imageWidth: Int,
                    imageHeight: Int,
                    cropLeft: Int,
                    cropTop: Int,
                    cropRight: Int,
                    cropBottom: Int,
                ) = Unit
            }

        val crops = listOf(44, 44, 66, 44)
        val frames =
            crops.mapIndexed { index, cropLeft ->
                val crop = YuvFrame(yuv.y, yuv.u, yuv.v, cropLeft, 0, 240, 240)
                pipeline.processFrame(index, crop, rotationDegrees = 0)
            }
        // The face is fitted where it is and read on every frame, also on the one whose crop clips a column of stickers.
        for ((frame, cropLeft) in frames.zip(crops)) {
            assertEquals(1, frame.free.facesRead)
            val corners = frame.fittedFaces.single().let { it.quad.corners }
            assertEquals(48.0 - cropLeft, corners.minOf { it.x }, 1e-6)
            assertEquals(48.0, corners.minOf { it.y }, 1e-6)
            assertEquals(192.0 - cropLeft, corners.maxOf { it.x }, 1e-6)
            assertEquals(192.0, corners.maxOf { it.y }, 1e-6)
        }
        assertTrue(qualities[1].all { it > 0.0 })
        assertEquals(listOf(0, 3, 6), qualities[2].indices.filter { qualities[2][it] == 0.0 })
        assertTrue(qualities[3].all { it > 0.0 })
        assertEquals(qualities[1], qualities[3])
    }

    @Test
    fun `sharpness excludes any Laplacian stencil touching the clipped part of the warp`() {
        val rgb = ByteArray(240 * 240 * 3) { if ((it / 3) % 240 == 0) 0 else 90 }
        // A 1:1 warp reads source pixel centers x = -32..63 (continuous edge-coordinates -31.5..63.5, GH #438).
        // A complete stencil can be placed at x = 1..63, and the only nonzero Laplacian is -90 at x = 1 on each row.
        val face = faceFor(-31.5, 64.5, 95.0)
        val mean = -90.0 / 63.0
        val variance = 90.0 * 90.0 / 63.0 - mean * mean
        val expected = (variance - 25.0) / 140.0
        val rgbObs = checkNotNull(sampler.sampleRgb(rgb, 240, 240, face))
        val yuvObs = checkNotNull(sampler.sample(rgbToYuv(rgb, 240, 240), 0, face))
        assertEquals(expected, rgbObs.sharpness, 1e-6)
        assertEquals(expected, yuvObs.sharpness, 1e-6)
    }

    @Test
    fun `samples rotated and cropped semi-planar YUV_420_888 frames accurately across all 4 rotations`() {
        val colors =
            listOf(
                Triple(210, 40, 42), // R
                Triple(40, 175, 75), // G
                Triple(30, 95, 210), // B
                Triple(230, 210, 35), // Y
                Triple(230, 230, 230), // W center
                Triple(235, 120, 32), // O
                Triple(30, 95, 210), // B
                Triple(210, 40, 42), // R
                Triple(40, 175, 75), // G
            )
        val uprightW = 240
        val uprightH = 200
        val uprightRgb = renderGridRgb(uprightW, uprightH, left = 48, top = 28, size = 144, cellColors = colors, centerLogo = true)
        val face = faceFor(48.0, 28.0, 144.0)

        val cropL = 16
        val cropT = 12
        for (rot in listOf(0, 90, 180, 270)) {
            val cropW = if (rot % 180 == 90) uprightH else uprightW
            val cropH = if (rot % 180 == 90) uprightW else uprightH
            val rawW = cropL + cropW + 16
            val rawH = cropT + cropH + 12
            val yRowStride = rawW + 24
            val uvRowStride = rawW + 28
            val yArr = ByteArray(yRowStride * rawH)
            val uvInterleaved = ByteArray(uvRowStride * ((rawH + 1) / 2)) { 0x44 }

            for (ry in cropT until cropT + cropH) {
                for (rx in cropL until cropL + cropW) {
                    val (ux, uy) =
                        when (rot) {
                            0 -> (rx - cropL) to (ry - cropT)
                            90 -> (cropT + cropH - 1 - ry) to (rx - cropL)
                            180 -> (cropL + cropW - 1 - rx) to (cropT + cropH - 1 - ry)
                            270 -> (ry - cropT) to (cropL + cropW - 1 - rx)
                            else -> error("unreachable")
                        }
                    val off = (uy * uprightW + ux) * 3
                    val r = uprightRgb[off].toInt() and 0xFF
                    val g = uprightRgb[off + 1].toInt() and 0xFF
                    val b = uprightRgb[off + 2].toInt() and 0xFF
                    yArr[ry * yRowStride + rx] = (0.299 * r + 0.587 * g + 0.114 * b).roundToInt().coerceIn(0, 255).toByte()
                    if (ry % 2 == 0 && rx % 2 == 0) {
                        val uvOff = (ry / 2) * uvRowStride + (rx / 2) * 2
                        uvInterleaved[uvOff] = (128 - 0.168736 * r - 0.331264 * g + 0.5 * b).roundToInt().coerceIn(0, 255).toByte()
                        uvInterleaved[uvOff + 1] = (128 + 0.5 * r - 0.418688 * g - 0.081312 * b).roundToInt().coerceIn(0, 255).toByte()
                    }
                }
            }
            val frame =
                YuvFrame(
                    y = YuvPlane(ByteBuffer.wrap(yArr), yRowStride, 1),
                    u = YuvPlane(ByteBuffer.wrap(uvInterleaved), uvRowStride, 2),
                    v = YuvPlane(ByteBuffer.wrap(uvInterleaved, 1, uvInterleaved.size - 1).slice(), uvRowStride, 2),
                    left = cropL,
                    top = cropT,
                    right = cropL + cropW,
                    bottom = cropT + cropH,
                )
            val obs = checkNotNull(sampler.sample(frame, rotationDegrees = rot, face = face))
            assertFalse(obs.hasGlare, "rot=$rot unexpected glare")
            for (i in 0 until 9) {
                assertEquals(colors[i].first.toDouble(), obs.cellRgbs[i].r, 14.0, "rot=$rot cell=$i R")
                assertEquals(colors[i].second.toDouble(), obs.cellRgbs[i].g, 14.0, "rot=$rot cell=$i G")
                assertEquals(colors[i].third.toDouble(), obs.cellRgbs[i].b, 14.0, "rot=$rot cell=$i B")
            }
            val clippedFace = faceFor(-48.0, 28.0, 144.0)
            val clippedRgb = checkNotNull(sampler.sampleRgb(uprightRgb, uprightW, uprightH, clippedFace))
            val clippedYuv = checkNotNull(sampler.sample(frame, rotationDegrees = rot, face = clippedFace))
            assertEquals(
                setOf(0, 3, 6),
                clippedYuv.cellQualities.indices
                    .filter { clippedYuv.cellQualities[it] == 0.0 }
                    .toSet(),
                "rot=$rot",
            )
            for (i in clippedRgb.cellRgbs.indices) {
                assertEquals(clippedRgb.cellRgbs[i].r, clippedYuv.cellRgbs[i].r, 14.0, "rot=$rot cell=$i R")
                assertEquals(clippedRgb.cellRgbs[i].g, clippedYuv.cellRgbs[i].g, 14.0, "rot=$rot cell=$i G")
                assertEquals(clippedRgb.cellRgbs[i].b, clippedYuv.cellRgbs[i].b, 14.0, "rot=$rot cell=$i B")
            }
            assertNull(sampler.sample(frame, rotationDegrees = rot, face = faceFor(-48.0, -48.0, 144.0)), "rot=$rot")
        }
    }

    @Test
    fun `negative crop bounds, Int overflow, and degenerate pipeline frames are guarded without advancing state`() {
        val face = faceFor(10.0, 10.0, 80.0)
        val negLeft =
            YuvFrame(
                YuvPlane(ByteBuffer.allocate(64 * 64), 64, 1),
                YuvPlane(ByteBuffer.allocate(32 * 32), 32, 1),
                YuvPlane(ByteBuffer.allocate(32 * 32), 32, 1),
                left = -2,
                top = 0,
                right = 62,
                bottom = 64,
            )
        val negTop =
            YuvFrame(
                negLeft.y,
                negLeft.u,
                negLeft.v,
                left = 0,
                top = -2,
                right = 64,
                bottom = 62,
            )
        assertNull(sampler.sample(negLeft, 0, face))
        assertNull(sampler.sample(negTop, 0, face))
        assertNull(sampler.sampleRgb(ByteArray(16), 50_000, 50_000, face))
        assertNull(sampler.sampleRgb(ByteArray(16), Int.MAX_VALUE, Int.MAX_VALUE, face))

        var detectCalls = 0
        val countingDetector =
            object : StickerCenterDetector {
                override val unavailable = false

                override fun detect(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                ): StickerCenterDetection {
                    detectCalls++
                    return StickerCenterDetection.EMPTY
                }
            }
        val pipeline = ContinuousScanPipeline(countingDetector)
        val out = pipeline.processFrame(frameIndex = 5, frame = negLeft, rotationDegrees = 0, viewWidth = 480, viewHeight = 480)
        assertEquals(0, detectCalls)
        assertTrue(out.fittedFaces.isEmpty())
        assertTrue(out.viewOverlays.isEmpty())
        assertTrue(out.skipped)
        val progress = out.free.progress
        assertTrue(progress.sides.isEmpty())
    }
}
