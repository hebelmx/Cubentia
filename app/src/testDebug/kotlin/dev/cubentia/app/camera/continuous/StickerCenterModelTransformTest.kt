package dev.cubentia.app.camera.continuous

import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.ViewfinderGrid
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.app.camera.YuvPlane
import dev.cubentia.domain.recognition.continuous.FittedFace
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.Quad2D
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import kotlin.math.abs

class StickerCenterModelTransformTest {
    @Test
    fun `letterbox computes zero-padded geometry for landscape, portrait, square, and degenerate sizes`() {
        val landscape = checkNotNull(StickerCenterModelTransform.letterbox(640, 480))
        assertEquals(256, landscape.resizedWidth)
        assertEquals(192, landscape.resizedHeight)
        assertEquals(0, landscape.padLeft)
        assertEquals(32, landscape.padTop)

        val portrait = checkNotNull(StickerCenterModelTransform.letterbox(480, 640))
        assertEquals(192, portrait.resizedWidth)
        assertEquals(256, portrait.resizedHeight)
        assertEquals(32, portrait.padLeft)
        assertEquals(0, portrait.padTop)

        val square = checkNotNull(StickerCenterModelTransform.letterbox(206, 206))
        assertEquals(256, square.resizedWidth)
        assertEquals(256, square.resizedHeight)
        assertEquals(0, square.padLeft)
        assertEquals(0, square.padTop)

        assertNull(StickerCenterModelTransform.letterbox(0, 480))
        assertNull(StickerCenterModelTransform.letterbox(640, -1))
    }

    @Test
    fun `fillYuvInput honors all four sensor rotations, non-zero cropRect, and zero-pads letterbox bars`() {
        // Raw sensor buffer 80x60 with active cropRect [8..72) x [6..54) -> crop 64x48.
        val rawW = 80
        val rawH = 60
        val cropL = 8
        val cropT = 6
        val cropR = 72
        val cropB = 54
        // Place a bright white block in the top-left of the raw crop, dark elsewhere.
        val yBytes = ByteArray(rawW * rawH) { 16 }
        val uBytes = ByteArray((rawW / 2) * (rawH / 2)) { 128.toByte() }
        val vBytes = ByteArray((rawW / 2) * (rawH / 2)) { 128.toByte() }
        for (y in cropT until cropT + 16) {
            for (x in cropL until cropL + 16) {
                yBytes[y * rawW + x] = 240.toByte()
            }
        }
        val frame =
            YuvFrame(
                y = YuvPlane(ByteBuffer.wrap(yBytes), rawW, 1),
                u = YuvPlane(ByteBuffer.wrap(uBytes), rawW / 2, 1),
                v = YuvPlane(ByteBuffer.wrap(vBytes), rawW / 2, 1),
                left = cropL,
                top = cropT,
                right = cropR,
                bottom = cropB,
            )

        // Where the raw crop's top-left corner moves in upright letterboxed space for each clockwise rotation:
        val expectedQuadrant =
            mapOf(
                0 to (0.12 to 0.15), // top-left
                90 to (0.85 to 0.12), // top-right
                180 to (0.88 to 0.85), // bottom-right
                270 to (0.15 to 0.88), // bottom-left
            )

        val out = ByteArray(StickerCenterModelContract.INPUT_BYTES) { 77 }
        for ((rot, frac) in expectedQuadrant) {
            val params = assertNotNullAndReturn(StickerCenterModelTransform.fillYuvInput(frame, rot, out))
            // Letterbox border must be strictly zero-filled.
            if (params.padTop > 0) {
                assertEquals(0, out[0].toInt() and 0xFF, "rot=$rot top border not zero")
            }
            if (params.padLeft > 0) {
                assertEquals(0, out[(128 * 256 + 0) * 3].toInt() and 0xFF, "rot=$rot left border not zero")
            }
            val sampleX = params.padLeft + (params.resizedWidth * frac.first).toInt()
            val sampleY = params.padTop + (params.resizedHeight * frac.second).toInt()
            val luma = out[(sampleY * 256 + sampleX) * 3].toInt() and 0xFF
            assertTrue(luma > 200, "rot=$rot expected bright marker at ($sampleX,$sampleY), got $luma")

            val oppX = params.padLeft + (params.resizedWidth * (1.0 - frac.first)).toInt()
            val oppY = params.padTop + (params.resizedHeight * (1.0 - frac.second)).toInt()
            val oppLuma = out[(oppY * 256 + oppX) * 3].toInt() and 0xFF
            assertTrue(oppLuma < 40, "rot=$rot expected dark opposite quadrant at ($oppX,$oppY), got $oppLuma")
        }
    }

    @Test
    fun `fillRgbArrayInput handles both upsampling and downsampling with zeroed borders`() {
        val out = ByteArray(StickerCenterModelContract.INPUT_BYTES) { 99 }
        val small = ByteArray(206 * 206 * 3) { 120 }
        val upParams = assertNotNullAndReturn(StickerCenterModelTransform.fillRgbArrayInput(small, 206, 206, out))
        assertEquals(256, upParams.resizedWidth)
        assertEquals(120, out[(128 * 256 + 128) * 3].toInt() and 0xFF)

        val rect = ByteArray(422 * 300 * 3) { 180.toByte() }
        val downParams = assertNotNullAndReturn(StickerCenterModelTransform.fillRgbArrayInput(rect, 422, 300, out))
        assertTrue(downParams.padTop > 0)
        assertEquals(0, out[0].toInt() and 0xFF)
        assertEquals(180, out[(128 * 256 + 128) * 3].toInt() and 0xFF)
    }

    @Test
    fun `decodePeaks applies 3x3 NMS, threshold, maxPeaks cap, non-finite guard, and ViewfinderGrid inverse`() {
        val params = checkNotNull(StickerCenterModelTransform.letterbox(480, 640))
        val output = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)

        // Plant a local max at (gx=32, gy=20) with score=0.92 and sub-cell offset (+0.25, -0.25),
        // plus a slightly weaker 8-neighbor that must be suppressed by 3x3 NMS.
        fun setCell(
            gx: Int,
            gy: Int,
            prob: Float,
            dx: Float,
            dy: Float,
        ) {
            val base = (gy * 64 + gx) * 3
            output[base] = prob
            output[base + 1] = dx
            output[base + 2] = dy
        }
        setCell(32, 20, 0.92f, 0.25f, -0.25f)
        setCell(33, 20, 0.80f, 0f, 0f) // suppressed neighbor
        setCell(10, 10, 0.44f, 0f, 0f) // below 0.45 threshold
        setCell(20, 20, Float.NaN, 0f, 0f) // non-finite prob ignored
        setCell(25, 25, 0.85f, Float.POSITIVE_INFINITY, 0f) // non-finite offset ignored

        val peaks =
            StickerCenterModelTransform.decodePeaks(
                output = output,
                params = params,
                cropLeft = 0,
                cropTop = 0,
                cropRight = 640,
                cropBottom = 480,
                rotationDegrees = 90,
                viewWidth = 1080,
                viewHeight = 1920,
            )
        assertEquals(1, peaks.size)
        val peak = peaks.single()
        val expectedPxIn = (32 + 0.5 + 0.25) * 4.0
        val expectedPyIn = (20 + 0.5 - 0.25) * 4.0
        val expectedUx = (expectedPxIn - params.padLeft) / params.scale
        val expectedUy = (expectedPyIn - params.padTop) / params.scale
        assertEquals(expectedUx, peak.x, 1e-4)
        assertEquals(expectedUy, peak.y, 1e-4)
        assertEquals(0.92f, peak.score, 1e-6f)

        // Round-trip check against ViewfinderGrid.frameToViewFraction directly.
        val (fx, fy) = StickerCenterModelTransform.uprightToFrame(peak.x, peak.y, 0, 0, 640, 480, 90)
        val (vx, vy) = ViewfinderGrid.frameToViewFraction(fx, fy, 1080.0, 1920.0, 0, 0, 640, 480, 90)
        assertEquals(vx, peak.viewX, 1e-9)
        assertEquals(vy, peak.viewY, 1e-9)
        assertTrue(peak.viewX in 0.0..1.0 && peak.viewY in 0.0..1.0)

        // Verify maxPeaks cap when > 36 isolated peaks exist.
        output.fill(0f)
        var count = 0
        for (gy in 2 until 62 step 3) {
            for (gx in 10 until 54 step 3) {
                setCell(gx, gy, 0.50f + (count % 40) * 0.01f, 0f, 0f)
                count++
            }
        }
        assertTrue(count > 50)
        val capped =
            StickerCenterModelTransform.decodePeaks(
                output = output,
                params = params,
                cropLeft = 0,
                cropTop = 0,
                cropRight = 640,
                cropBottom = 480,
                rotationDegrees = 90,
            )
        assertEquals(StickerCenterModelContract.MAX_PEAKS, capped.size)
        // Sorted descending by score.
        for (i in 1 until capped.size) {
            assertTrue(capped[i - 1].score >= capped[i].score)
        }
    }

    @Test
    fun `uprightToViewFraction maps upright center to 0_5 0_5 across all rotations and aspect ratios`() {
        for (rot in listOf(0, 90, 180, 270)) {
            val (uw, uh) = StickerCenterModelTransform.uprightDimensions(640, 480, rot)
            val (vx, vy) =
                StickerCenterModelTransform.uprightToViewFraction(
                    ux = uw / 2.0,
                    uy = uh / 2.0,
                    viewWidth = 1080,
                    viewHeight = 1920,
                    cropLeft = 20,
                    cropTop = 10,
                    cropRight = 660,
                    cropBottom = 490,
                    rotationDegrees = rot,
                )
            assertTrue(abs(vx - 0.5) < 1e-9, "rot=$rot vx=$vx")
            assertTrue(abs(vy - 0.5) < 1e-9, "rot=$rot vy=$vy")
        }
    }

    @Test
    fun `uprightToFrame and uprightToViewFraction map off-center quadrants accurately across all rotations with non-zero cropRect`() {
        val cropL = 20
        val cropT = 10
        val cropR = 660 // cropW = 640
        val cropB = 490 // cropH = 480
        val viewW = 1080
        val viewH = 1920
        val testPoints =
            listOf(
                0.15 to 0.25, // top-left quadrant
                0.80 to 0.20, // top-right quadrant
                0.75 to 0.85, // bottom-right quadrant
                0.10 to 0.90, // bottom-left quadrant
                0.0 to 0.0, // exact top-left corner
                1.0 to 1.0, // exact bottom-right corner
            )

        for (rot in listOf(0, 90, 180, 270)) {
            val (uw, uh) = StickerCenterModelTransform.uprightDimensions(cropR - cropL, cropB - cropT, rot)
            val scale = maxOf(viewW.toDouble() / uw, viewH.toDouble() / uh)
            for ((fxFrac, fyFrac) in testPoints) {
                val ux = fxFrac * uw
                val uy = fyFrac * uh

                // Compute raw sensor-frame coordinates directly without calling uprightToFrame.
                val expectedFrame =
                    when (rot) {
                        0 -> (cropL + ux) to (cropT + uy)
                        90 -> (cropL + uy) to (cropB - ux)
                        180 -> (cropR - ux) to (cropB - uy)
                        270 -> (cropR - uy) to (cropT + ux)
                        else -> error("unreachable")
                    }
                val (actualFx, actualFy) =
                    StickerCenterModelTransform.uprightToFrame(ux, uy, cropL, cropT, cropR, cropB, rot)
                assertEquals(expectedFrame.first, actualFx, 1e-9, "rot=$rot ux=$ux uy=$uy fx")
                assertEquals(expectedFrame.second, actualFy, 1e-9, "rot=$rot ux=$ux uy=$uy fy")

                // Independent FILL_CENTER view-fraction derivation directly from upright coordinates.
                val expectedVx = (viewW / 2.0 + (ux - uw / 2.0) * scale) / viewW
                val expectedVy = (viewH / 2.0 + (uy - uh / 2.0) * scale) / viewH
                val (actualVx, actualVy) =
                    StickerCenterModelTransform.uprightToViewFraction(
                        ux = ux,
                        uy = uy,
                        viewWidth = viewW,
                        viewHeight = viewH,
                        cropLeft = cropL,
                        cropTop = cropT,
                        cropRight = cropR,
                        cropBottom = cropB,
                        rotationDegrees = rot,
                    )
                assertEquals(expectedVx, actualVx, 1e-9, "rot=$rot ux=$ux uy=$uy vx")
                assertEquals(expectedVy, actualVy, 1e-9, "rot=$rot ux=$ux uy=$uy vy")

                // Must also match ViewfinderGrid.frameToViewFraction given the independent frame coordinates.
                val (gridVx, gridVy) =
                    ViewfinderGrid.frameToViewFraction(
                        expectedFrame.first,
                        expectedFrame.second,
                        viewW.toDouble(),
                        viewH.toDouble(),
                        cropL,
                        cropT,
                        cropR,
                        cropB,
                        rot,
                    )
                assertEquals(gridVx, actualVx, 1e-9, "rot=$rot gridVx")
                assertEquals(gridVy, actualVy, 1e-9, "rot=$rot gridVy")
            }
        }
    }

    @Test
    fun `fillYuvInput handles semi-planar YUV_420_888 with padded rowStride and chromatic RGB across all rotations`() {
        val rawW = 80
        val rawH = 60
        val cropL = 8
        val cropT = 6
        val cropR = 72 // 64
        val cropB = 54 // 48
        val yRowStride = rawW + 16
        val uvRowStride = rawW + 20 // pixelStride=2 interleaved UV + padding

        // Distinct chromatic colors in the 4 quadrants of the raw crop:
        // TL=Red, TR=Green, BL=Blue, BR=Yellow
        val red = Triple(220, 30, 30)
        val green = Triple(30, 200, 40)
        val blue = Triple(30, 60, 225)
        val yellow = Triple(230, 215, 30)

        val yArr = ByteArray(yRowStride * rawH)
        val uvInterleaved = ByteArray(uvRowStride * (rawH / 2)) { 0x55 }
        val midX = (cropL + cropR) / 2
        val midY = (cropT + cropB) / 2
        for (ry in 0 until rawH) {
            for (rx in 0 until rawW) {
                val (r, g, b) =
                    when {
                        rx < midX && ry < midY -> red
                        rx >= midX && ry < midY -> green
                        rx < midX && ry >= midY -> blue
                        else -> yellow
                    }
                val yVal = (0.299 * r + 0.587 * g + 0.114 * b).toInt().coerceIn(0, 255)
                yArr[ry * yRowStride + rx] = yVal.toByte()
                if (ry % 2 == 0 && rx % 2 == 0) {
                    val uVal = (128 - 0.168736 * r - 0.331264 * g + 0.5 * b).toInt().coerceIn(0, 255)
                    val vVal = (128 + 0.5 * r - 0.418688 * g - 0.081312 * b).toInt().coerceIn(0, 255)
                    val uvOff = (ry / 2) * uvRowStride + (rx / 2) * 2
                    uvInterleaved[uvOff] = uVal.toByte()
                    uvInterleaved[uvOff + 1] = vVal.toByte()
                }
            }
        }
        val uBuf = ByteBuffer.wrap(uvInterleaved)
        val vBuf = ByteBuffer.wrap(uvInterleaved, 1, uvInterleaved.size - 1).slice()
        val frame =
            YuvFrame(
                y = YuvPlane(ByteBuffer.wrap(yArr), yRowStride, 1),
                u = YuvPlane(uBuf, uvRowStride, 2),
                v = YuvPlane(vBuf, uvRowStride, 2),
                left = cropL,
                top = cropT,
                right = cropR,
                bottom = cropB,
            )

        // Expected quadrant colors (TL, TR, BL, BR) in upright view for each clockwise rotation:
        val expectedByRot =
            mapOf(
                0 to listOf(red, green, blue, yellow),
                90 to listOf(blue, red, yellow, green),
                180 to listOf(yellow, blue, green, red),
                270 to listOf(green, yellow, red, blue),
            )
        val quadFracs = listOf(0.25 to 0.25, 0.75 to 0.25, 0.25 to 0.75, 0.75 to 0.75)
        val out = ByteArray(StickerCenterModelContract.INPUT_BYTES)
        val scratch = StickerCenterModelTransform.YuvInputScratch()

        for ((rot, expectedColors) in expectedByRot) {
            val params = assertNotNullAndReturn(StickerCenterModelTransform.fillYuvInput(frame, rot, out, scratch))
            for (q in 0 until 4) {
                val (fx, fy) = quadFracs[q]
                val sx = params.padLeft + (params.resizedWidth * fx).toInt()
                val sy = params.padTop + (params.resizedHeight * fy).toInt()
                val off = (sy * StickerCenterModelContract.INPUT_SIZE + sx) * 3
                val actualR = out[off].toInt() and 0xFF
                val actualG = out[off + 1].toInt() and 0xFF
                val actualB = out[off + 2].toInt() and 0xFF
                val (er, eg, eb) = expectedColors[q]
                assertEquals(er.toDouble(), actualR.toDouble(), 14.0, "rot=$rot q=$q R")
                assertEquals(eg.toDouble(), actualG.toDouble(), 14.0, "rot=$rot q=$q G")
                assertEquals(eb.toDouble(), actualB.toDouble(), 14.0, "rot=$rot q=$q B")
            }
        }
    }

    @Test
    fun `decodePeaks filters padding peaks before maxPeaks cap and guards NaN threshold, bad scale, negative crop, and Int overflow`() {
        // Landscape 640x480 -> padTop=32 (rows 0..7 in 64x64 output grid are padding; rows 56..63 are padding).
        val params = checkNotNull(StickerCenterModelTransform.letterbox(640, 480))
        val output = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)

        fun setCell(
            gx: Int,
            gy: Int,
            prob: Float,
        ) {
            output[(gy * 64 + gx) * 3] = prob
        }

        // Plant > 36 ultra-high-scoring peaks inside the letterbox padding bars (gy = 2, 5, 58, 61).
        var padPeaks = 0
        for (gy in listOf(2, 5, 58, 61)) {
            for (gx in 2 until 62 step 4) {
                setCell(gx, gy, 0.99f)
                padPeaks++
            }
        }
        assertTrue(padPeaks >= 40)

        // Plant exactly 36 lower-scoring valid peaks inside the active image region (gy = 14..50).
        var validPeaks = 0
        for (gy in listOf(14, 26, 38, 50)) {
            for (gx in 6 until 60 step 6) {
                setCell(gx, gy, 0.60f + validPeaks * 0.005f)
                validPeaks++
            }
        }
        assertEquals(StickerCenterModelContract.MAX_PEAKS, validPeaks)

        val decoded =
            StickerCenterModelTransform.decodePeaks(
                output = output,
                params = params,
                cropLeft = 0,
                cropTop = 0,
                cropRight = 640,
                cropBottom = 480,
                rotationDegrees = 0,
            )
        assertEquals(StickerCenterModelContract.MAX_PEAKS, decoded.size)
        assertTrue(decoded.all { it.x in 0.0..640.0 && it.y in 0.0..480.0 })

        // NaN threshold and non-finite / non-positive scale must return empty cleanly.
        assertTrue(
            StickerCenterModelTransform
                .decodePeaks(output, params, 0, 0, 640, 480, 0, threshold = Float.NaN)
                .isEmpty(),
        )
        assertTrue(
            StickerCenterModelTransform
                .decodePeaks(output, params.copy(scale = Double.NaN), 0, 0, 640, 480, 0)
                .isEmpty(),
        )
        assertTrue(
            StickerCenterModelTransform
                .decodePeaks(output, params.copy(scale = 0.0), 0, 0, 640, 480, 0)
                .isEmpty(),
        )

        // Zero / inverted crop bounds in uprightToViewFraction return (0.0, 0.0) without NaN/Infinity.
        assertEquals(
            0.0 to 0.0,
            StickerCenterModelTransform.uprightToViewFraction(10.0, 10.0, 1080, 1920, 100, 100, 100, 200, 0),
        )
        assertEquals(
            0.0 to 0.0,
            StickerCenterModelTransform.uprightToViewFraction(10.0, 10.0, 1080, 1920, 100, 200, 200, 100, 90),
        )

        // Negative frame.left / frame.top rejected cleanly by fillYuvInput.
        val negLeft =
            YuvFrame(
                y = YuvPlane(ByteBuffer.allocate(64 * 48), 64, 1),
                u = YuvPlane(ByteBuffer.allocate(32 * 24), 32, 1),
                v = YuvPlane(ByteBuffer.allocate(32 * 24), 32, 1),
                left = -4,
                top = 0,
                right = 60,
                bottom = 48,
            )
        val negTop =
            YuvFrame(
                y = negLeft.y,
                u = negLeft.u,
                v = negLeft.v,
                left = 0,
                top = -4,
                right = 64,
                bottom = 44,
            )
        val out = ByteArray(StickerCenterModelContract.INPUT_BYTES)
        assertNull(StickerCenterModelTransform.fillYuvInput(negLeft, 0, out))
        assertNull(StickerCenterModelTransform.fillYuvInput(negTop, 0, out))

        // 32-bit Int overflow guard (50_000 * 50_000 * 3 overflows signed Int to negative).
        assertNull(StickerCenterModelTransform.fillRgbArrayInput(ByteArray(16), 50_000, 50_000, out))
        // Int.MAX_VALUE squared times 3 overflows even a signed Long.
        assertNull(StickerCenterModelTransform.fillRgbArrayInput(ByteArray(16), Int.MAX_VALUE, Int.MAX_VALUE, out))
    }

    @Test
    fun `fillYuvInput blends the four neighbouring luminances and decodePeaks accepts an unbounded peak limit`() {
        // 512x512 -> 256x256: every output pixel centre falls exactly between four source pixels.
        val side = 512
        val tile = intArrayOf(40, 80, 120, 200)
        val yBytes = ByteArray(side * side) { i -> tile[(i / side % 2) * 2 + i % side % 2].toByte() }
        val chroma = ByteArray((side / 2) * (side / 2)) { 128.toByte() }
        val frame =
            YuvFrame(
                y = YuvPlane(ByteBuffer.wrap(yBytes), side, 1),
                u = YuvPlane(ByteBuffer.wrap(chroma), side / 2, 1),
                v = YuvPlane(ByteBuffer.wrap(chroma), side / 2, 1),
                left = 0,
                top = 0,
                right = side,
                bottom = side,
            )
        val out = ByteArray(StickerCenterModelContract.INPUT_BYTES)
        for (rot in listOf(0, 90, 180, 270)) {
            assertNotNullAndReturn(StickerCenterModelTransform.fillYuvInput(frame, rot, out))
            for (pixel in listOf(0, 255, 128 * 256 + 77, 255 * 256 + 255)) {
                for (channel in 0 until 3) {
                    assertEquals(110, out[pixel * 3 + channel].toInt() and 0xFF, "rot=$rot pixel=$pixel channel=$channel")
                }
            }
        }

        val params = checkNotNull(StickerCenterModelTransform.letterbox(640, 480))
        val heatmap = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)
        heatmap[(32 * 64 + 32) * 3] = 0.9f
        val peaks = StickerCenterModelTransform.decodePeaks(heatmap, params, 0, 0, 640, 480, 0, maxPeaks = Int.MAX_VALUE)
        assertEquals(1, peaks.size)
    }

    /**
     * GH #415: a full-frame read maps upright → raw through the read bounds and raw → view through the view region (the
     * viewport crop): at every rotation the crop's raw corners land on the view's corners, a raw point outside the crop
     * lands outside `[0, 1]`, and with the view region left out the mapping is today's (view region = read bounds).
     */
    @Test
    fun `a full-frame read maps points to the visible crop at all four rotations`() {
        val w = 640
        val h = 480
        val crop = intArrayOf(100, 60, 500, 420)

        // The inverse of uprightToFrame over the full frame (0, 0, w, h).
        fun upright(
            x: Double,
            y: Double,
            rot: Int,
        ): Pair<Double, Double> =
            when (rot) {
                90 -> (h - y) to x
                180 -> (w - x) to (h - y)
                270 -> y to (w - x)
                else -> x to y
            }
        for (rot in listOf(0, 90, 180, 270)) {
            fun view(
                x: Double,
                y: Double,
                viewW: Int = 0,
                viewH: Int = 0,
            ): Pair<Double, Double> {
                val (ux, uy) = upright(x, y, rot)
                val raw = StickerCenterModelTransform.uprightToFrame(ux, uy, 0, 0, w, h, rot)
                assertEquals(x, raw.first, 1e-9, "rot=$rot raw x")
                assertEquals(y, raw.second, 1e-9, "rot=$rot raw y")
                val mapped =
                    StickerCenterModelTransform.uprightToViewFraction(
                        ux,
                        uy,
                        viewW,
                        viewH,
                        0,
                        0,
                        w,
                        h,
                        rot,
                        viewLeft = crop[0],
                        viewTop = crop[1],
                        viewRight = crop[2],
                        viewBottom = crop[3],
                    )
                // The golden composition of the spec's design notes.
                val golden =
                    ViewfinderGrid.frameToViewFraction(x, y, viewW.toDouble(), viewH.toDouble(), crop[0], crop[1], crop[2], crop[3], rot)
                assertEquals(golden.first, mapped.first, 1e-12, "rot=$rot golden x")
                assertEquals(golden.second, mapped.second, 1e-12, "rot=$rot golden y")
                return mapped
            }
            val corners =
                listOf(crop[0] to crop[1], crop[2] to crop[1], crop[2] to crop[3], crop[0] to crop[3]).map { (x, y) ->
                    view(x.toDouble(), y.toDouble()).let { (vx, vy) -> Math.round(vx * 1e9) / 1e9 to Math.round(vy * 1e9) / 1e9 }
                }
            assertEquals(setOf(0.0 to 0.0, 1.0 to 0.0, 0.0 to 1.0, 1.0 to 1.0), corners.toSet(), "rot=$rot corners")
            val (cx, cy) = view(300.0, 240.0)
            assertEquals(0.5, cx, 1e-9, "rot=$rot centre x")
            assertEquals(0.5, cy, 1e-9, "rot=$rot centre y")
            // Raw points left of and below the crop: outside the visible preview.
            val (lx, ly) = view(20.0, 240.0)
            assertTrue(lx !in 0.0..1.0 || ly !in 0.0..1.0, "rot=$rot left of crop: $lx, $ly")
            val (bx, by) = view(300.0, 470.0, viewW = 300, viewH = 500)
            assertTrue(bx !in 0.0..1.0 || by !in 0.0..1.0, "rot=$rot below crop: $bx, $by")
            // Without a view region the read bounds are the view region: today's mapping.
            val (ux, uy) = upright(150.0, 90.0, rot)
            assertEquals(
                ViewfinderGrid.frameToViewFraction(150.0, 90.0, 0.0, 0.0, 0, 0, w, h, rot),
                StickerCenterModelTransform.uprightToViewFraction(ux, uy, 0, 0, 0, 0, w, h, rot),
            )
        }
    }

    @Test
    fun `decodePeaks maps a full-frame peak through the view region`() {
        val params = checkNotNull(StickerCenterModelTransform.letterbox(640, 480))
        val heatmap = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)
        heatmap[(32 * 64 + 32) * 3] = 0.9f
        // Read the whole 640x480 frame; the preview shows only its left 320 columns.
        val peak =
            StickerCenterModelTransform
                .decodePeaks(heatmap, params, 0, 0, 640, 480, 0, viewLeft = 0, viewTop = 0, viewRight = 320, viewBottom = 480)
                .single()
        assertEquals(325.0, peak.x, 1e-9)
        assertEquals(245.0, peak.y, 1e-9)
        assertEquals(325.0 / 320.0, peak.viewX, 1e-9)
        assertEquals(245.0 / 480.0, peak.viewY, 1e-9)
        // Left out, the view region is the region read.
        val today = StickerCenterModelTransform.decodePeaks(heatmap, params, 0, 0, 640, 480, 0).single()
        assertEquals(325.0 / 640.0, today.viewX, 1e-9)
    }

    @Test
    fun `decodePeaks collapses equal-score 8-connected plateaus to a single earliest row-major peak`() {
        val params = checkNotNull(StickerCenterModelTransform.letterbox(640, 480))

        val plateauCases =
            listOf(
                "1x2 horizontal" to (listOf(20 to 25, 21 to 25) to (20 to 25)),
                "2x1 vertical" to (listOf(20 to 25, 20 to 26) to (20 to 25)),
                "2x2 square" to (listOf(20 to 25, 21 to 25, 20 to 26, 21 to 26) to (20 to 25)),
                "diagonal" to (listOf(20 to 25, 21 to 26) to (20 to 25)),
                "anti-diagonal" to (listOf(21 to 25, 20 to 26) to (21 to 25)),
                "L-shape TL" to (listOf(20 to 25, 21 to 25, 20 to 26) to (20 to 25)),
                "L-shape TR" to (listOf(20 to 25, 21 to 25, 21 to 26) to (20 to 25)),
                "L-shape BL" to (listOf(20 to 25, 20 to 26, 21 to 26) to (20 to 25)),
                "L-shape BR" to (listOf(21 to 25, 20 to 26, 21 to 26) to (21 to 25)),
            )

        for ((label, spec) in plateauCases) {
            val (cells, winner) = spec
            val heatmap = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)
            for ((gx, gy) in cells) {
                heatmap[(gy * StickerCenterModelContract.HEATMAP_SIZE + gx) * 3] = 0.88f
            }
            val peaks = StickerCenterModelTransform.decodePeaks(heatmap, params, 0, 0, 640, 480, 0)
            assertEquals(1, peaks.size, "$label should emit exactly 1 peak")
            val (expX, expY) = expectedCell(params, winner.first, winner.second)
            assertEquals(expX, peaks.single().x, 1e-9, "$label winner x")
            assertEquals(expY, peaks.single().y, 1e-9, "$label winner y")
        }

        // Heatmap-border plateaus (gx = 0, gy = 0 and gx = 63, gy = 63) with padLeft = 0, padTop = 0.
        val squareParams = checkNotNull(StickerCenterModelTransform.letterbox(256, 256))
        val hmSize = StickerCenterModelContract.HEATMAP_SIZE
        val borderHeatmap = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)
        for ((gx, gy) in listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1, hmSize - 1 to hmSize - 2, hmSize - 1 to hmSize - 1)) {
            borderHeatmap[(gy * hmSize + gx) * 3] = 0.90f
        }
        val borderPeaks = StickerCenterModelTransform.decodePeaks(borderHeatmap, squareParams, 0, 0, 256, 256, 0)
        assertEquals(2, borderPeaks.size, "border plateaus should emit 1 peak each")
        assertEquals(
            setOf(expectedCell(squareParams, 0, 0), expectedCell(squareParams, hmSize - 1, hmSize - 2)),
            borderPeaks.map { it.x to it.y }.toSet(),
        )
    }

    @Test
    fun `decodePeaks handles within-eps plateaus, slopes, threshold boundary, distant equal peaks, and non-finite neighbors`() {
        val params = checkNotNull(StickerCenterModelTransform.letterbox(640, 480))
        val hmSize = StickerCenterModelContract.HEATMAP_SIZE

        // Within-PEAK_EPS (< 1e-6f): earlier cell wins in both horizontal and vertical directions.
        for ((label, first, second) in listOf(
            Triple("horizontal", 20 to 25, 21 to 25),
            Triple("vertical", 20 to 25, 20 to 26),
        )) {
            for ((dir, delta) in listOf("earlier higher" to -5e-7f, "later higher" to 5e-7f)) {
                val hm = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)
                hm[(first.second * hmSize + first.first) * 3] = 0.85f
                hm[(second.second * hmSize + second.first) * 3] = 0.85f + delta
                val peaks = StickerCenterModelTransform.decodePeaks(hm, params, 0, 0, 640, 480, 0)
                assertEquals(1, peaks.size, "within-PEAK_EPS $label $dir")
                val (expX, expY) = expectedCell(params, first.first, first.second)
                assertEquals(expX, peaks.single().x, 1e-9, "within-PEAK_EPS $label $dir x")
                assertEquals(expY, peaks.single().y, 1e-9, "within-PEAK_EPS $label $dir y")
            }

            // Above-PEAK_EPS (> 1e-6f): strictly higher-scoring cell wins in both directions.
            for ((dir, scores, winner) in listOf(
                Triple("earlier higher", (0.85f + 1e-5f) to 0.85f, first),
                Triple("later higher", 0.85f to (0.85f + 1e-5f), second),
            )) {
                val hm = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)
                hm[(first.second * hmSize + first.first) * 3] = scores.first
                hm[(second.second * hmSize + second.first) * 3] = scores.second
                val peaks = StickerCenterModelTransform.decodePeaks(hm, params, 0, 0, 640, 480, 0)
                assertEquals(1, peaks.size, "above-PEAK_EPS $label $dir")
                val (expX, expY) = expectedCell(params, winner.first, winner.second)
                assertEquals(expX, peaks.single().x, 1e-9, "above-PEAK_EPS $label $dir x")
                assertEquals(expY, peaks.single().y, 1e-9, "above-PEAK_EPS $label $dir y")
            }
        }

        // Threshold boundary: sub-threshold earlier neighbor within PEAK_EPS must not suppress valid peak at threshold.
        run {
            val threshold = StickerCenterModelContract.DEFAULT_THRESHOLD
            val hm = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)
            hm[(25 * hmSize + 19) * 3] = threshold - 5e-7f
            hm[(24 * hmSize + 20) * 3] = threshold - 5e-7f
            hm[(25 * hmSize + 20) * 3] = threshold
            val peaks = StickerCenterModelTransform.decodePeaks(hm, params, 0, 0, 640, 480, 0, threshold = threshold)
            assertEquals(1, peaks.size, "sub-threshold earlier neighbor must not suppress peak at threshold")
            val (expX, expY) = expectedCell(params, 20, 25)
            assertEquals(expX, peaks.single().x, 1e-9)
            assertEquals(expY, peaks.single().y, 1e-9)
        }

        // Non-adjacent equal peaks (Chebyshev distance >= 2): both preserved.
        run {
            val hm = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)
            hm[(20 * hmSize + 10) * 3] = 0.88f
            hm[(20 * hmSize + 12) * 3] = 0.88f
            val peaks = StickerCenterModelTransform.decodePeaks(hm, params, 0, 0, 640, 480, 0)
            assertEquals(2, peaks.size, "non-adjacent equal peaks")
            val coords = peaks.map { it.x to it.y }.toSet()
            assertEquals(setOf(expectedCell(params, 10, 20), expectedCell(params, 12, 20)), coords)
        }

        // Valid peak adjacent to NaN / ±Infinity neighbors (including visitedBefore positions): valid peak still emitted.
        run {
            val hm = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)
            hm[(25 * hmSize + 20) * 3] = 0.90f
            hm[(25 * hmSize + 19) * 3] = Float.NaN
            hm[(24 * hmSize + 20) * 3] = Float.POSITIVE_INFINITY
            hm[(25 * hmSize + 21) * 3] = Float.NEGATIVE_INFINITY
            val peaks = StickerCenterModelTransform.decodePeaks(hm, params, 0, 0, 640, 480, 0)
            assertEquals(1, peaks.size, "valid peak adjacent to non-finite neighbors")
            val (expX, expY) = expectedCell(params, 20, 25)
            assertEquals(expX, peaks.single().x, 1e-9)
            assertEquals(expY, peaks.single().y, 1e-9)
        }
    }

    @Test
    fun `ROI crop round-trip maps peaks within 0_5 px and exact view fractions across all 4 rotations with non-zero cropRect`() {
        val rawW = 700
        val rawH = 520
        // Odd crop origin to catch chroma/luma alignment off-by-one bugs.
        val cropL = 21
        val cropT = 15
        val cropR = 661 // 640
        val cropB = 495 // 480
        // Narrower visible preview crop inside the full read crop.
        val viewL = 100
        val viewT = 60
        val viewR = 540
        val viewB = 450
        val viewW = 1080
        val viewH = 1920
        val out = ByteArray(StickerCenterModelContract.INPUT_BYTES)

        for (rot in listOf(0, 90, 180, 270)) {
            val (fullW, fullH) = StickerCenterModelTransform.uprightDimensions(cropR - cropL, cropB - cropT, rot)
            val quad =
                Quad2D(
                    listOf(
                        Point2D(fullW * 0.35, fullH * 0.30),
                        Point2D(fullW * 0.65, fullH * 0.30),
                        Point2D(fullW * 0.65, fullH * 0.60),
                        Point2D(fullW * 0.35, fullH * 0.60),
                    ),
                )
            val roi = assertNotNullAndReturn(StickerCenterModelTransform.computeRoi(listOf(quad), fullW, fullH))
            assertEquals(roi.width, roi.height, "rot=$rot ROI must be square")
            assertTrue(roi.left >= 0 && roi.top >= 0 && roi.right <= fullW && roi.bottom <= fullH, "rot=$rot ROI clamped")

            // Target upright point inside the ROI; plant a bright symmetric disk centered on its raw pixel center.
            val rawCenterX =
                StickerCenterModelTransform
                    .uprightToFrame(roi.left + roi.width * 0.37, roi.top + roi.height * 0.63, cropL, cropT, cropR, cropB, rot)
                    .first
                    .toInt()
            val rawCenterY =
                StickerCenterModelTransform
                    .uprightToFrame(roi.left + roi.width * 0.37, roi.top + roi.height * 0.63, cropL, cropT, cropR, cropB, rot)
                    .second
                    .toInt()
            // Exact full-frame upright center of the planted pixel (rawCenterX + 0.5, rawCenterY + 0.5).
            val targetUx =
                when (rot) {
                    90 -> cropB - (rawCenterY + 0.5)
                    180 -> cropR - (rawCenterX + 0.5)
                    270 -> (rawCenterY + 0.5) - cropT
                    else -> (rawCenterX + 0.5) - cropL
                }
            val targetUy =
                when (rot) {
                    90 -> (rawCenterX + 0.5) - cropL
                    180 -> cropB - (rawCenterY + 0.5)
                    270 -> cropR - (rawCenterX + 0.5)
                    else -> (rawCenterY + 0.5) - cropT
                }
            val yBytes = ByteArray(rawW * rawH) { 16 }
            val chroma = ByteArray((rawW / 2) * (rawH / 2)) { 128.toByte() }
            for (dy in -3..3) {
                for (dx in -3..3) {
                    val px = (rawCenterX + dx).coerceIn(0, rawW - 1)
                    val py = (rawCenterY + dy).coerceIn(0, rawH - 1)
                    yBytes[py * rawW + px] = 240.toByte()
                }
            }
            val fullFrame =
                YuvFrame(
                    y = YuvPlane(ByteBuffer.wrap(yBytes), rawW, 1),
                    u = YuvPlane(ByteBuffer.wrap(chroma), rawW / 2, 1),
                    v = YuvPlane(ByteBuffer.wrap(chroma), rawW / 2, 1),
                    left = cropL,
                    top = cropT,
                    right = cropR,
                    bottom = cropB,
                    viewLeft = viewL,
                    viewTop = viewT,
                    viewRight = viewR,
                    viewBottom = viewB,
                )

            val subFrame = assertNotNullAndReturn(StickerCenterModelTransform.roiSubFrame(fullFrame, rot, roi))
            val params = assertNotNullAndReturn(StickerCenterModelTransform.fillYuvInput(subFrame, rot, out))
            assertEquals(roi.width, params.uprightWidth, "rot=$rot roi uprightW")
            assertEquals(roi.height, params.uprightHeight, "rot=$rot roi uprightH")
            assertEquals(0, params.padLeft, "rot=$rot square ROI has no horizontal pad")
            assertEquals(0, params.padTop, "rot=$rot square ROI has no vertical pad")

            // Measure the actual bright-pixel centroid in fillYuvInput's 256x256 output.
            var sumX = 0.0
            var sumY = 0.0
            var sumW = 0.0
            for (py in 0 until StickerCenterModelContract.INPUT_SIZE) {
                for (px in 0 until StickerCenterModelContract.INPUT_SIZE) {
                    val luma = out[(py * StickerCenterModelContract.INPUT_SIZE + px) * 3].toInt() and 0xFF
                    if (luma > 100) {
                        val w = (luma - 100).toDouble()
                        sumX += (px + 0.5) * w
                        sumY += (py + 0.5) * w
                        sumW += w
                    }
                }
            }
            assertTrue(sumW > 0.0, "rot=$rot expected bright pixels in fillYuvInput output")
            val centroidInX = sumX / sumW
            val centroidInY = sumY / sumW
            val centroidFullUx = roi.left + (centroidInX - params.padLeft) / params.scale
            val centroidFullUy = roi.top + (centroidInY - params.padTop) / params.scale
            assertEquals(targetUx, centroidFullUx, 0.5, "rot=$rot fillYuvInput centroid ux")
            assertEquals(targetUy, centroidFullUy, 0.5, "rot=$rot fillYuvInput centroid uy")

            // Plant a heatmap peak at the measured centroid and decode through the ROI sub-frame.
            val gx = (centroidInX / StickerCenterModelContract.HEATMAP_STRIDE).toInt().coerceIn(0, 63)
            val gy = (centroidInY / StickerCenterModelContract.HEATMAP_STRIDE).toInt().coerceIn(0, 63)
            val dx = (centroidInX / StickerCenterModelContract.HEATMAP_STRIDE - gx - 0.5).toFloat()
            val dy = (centroidInY / StickerCenterModelContract.HEATMAP_STRIDE - gy - 0.5).toFloat()
            val heatmap = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)
            val base = (gy * StickerCenterModelContract.HEATMAP_SIZE + gx) * 3
            heatmap[base] = 0.95f
            heatmap[base + 1] = dx
            heatmap[base + 2] = dy

            val subPeaks =
                StickerCenterModelTransform.decodePeaks(
                    output = heatmap,
                    params = params,
                    cropLeft = subFrame.left,
                    cropTop = subFrame.top,
                    cropRight = subFrame.right,
                    cropBottom = subFrame.bottom,
                    rotationDegrees = rot,
                    viewWidth = viewW,
                    viewHeight = viewH,
                    viewLeft = subFrame.viewLeft,
                    viewTop = subFrame.viewTop,
                    viewRight = subFrame.viewRight,
                    viewBottom = subFrame.viewBottom,
                )
            val mapped =
                StickerCenterModelTransform.mapRoiDetection(
                    StickerCenterDetection(
                        peaks = subPeaks,
                        uprightWidth = params.uprightWidth,
                        uprightHeight = params.uprightHeight,
                        inputScale = params.scale,
                        inputPadLeft = params.padLeft,
                        inputPadTop = params.padTop,
                    ),
                    roi,
                )
            assertEquals(roi.left, mapped.inputOriginX)
            assertEquals(roi.top, mapped.inputOriginY)
            val peak = mapped.peaks.single()
            assertEquals(targetUx, peak.x, 0.5, "rot=$rot full-frame ux")
            assertEquals(targetUy, peak.y, 0.5, "rot=$rot full-frame uy")

            val (expectedVx, expectedVy) =
                StickerCenterModelTransform.uprightToViewFraction(
                    ux = peak.x,
                    uy = peak.y,
                    viewWidth = viewW,
                    viewHeight = viewH,
                    cropLeft = cropL,
                    cropTop = cropT,
                    cropRight = cropR,
                    cropBottom = cropB,
                    rotationDegrees = rot,
                    viewLeft = viewL,
                    viewTop = viewT,
                    viewRight = viewR,
                    viewBottom = viewB,
                )
            assertEquals(expectedVx, peak.viewX, 1e-9, "rot=$rot viewX parity")
            assertEquals(expectedVy, peak.viewY, 1e-9, "rot=$rot viewY parity")
        }
    }

    @Test
    fun `computeRoi clamps to frame bounds and rejects invalid inputs`() {
        assertEquals(0.35, StickerCenterModelTransform.ROI_MARGIN_FRACTION, 0.0)
        assertNull(StickerCenterModelTransform.computeRoi(emptyList(), 640, 480))
        assertNull(
            StickerCenterModelTransform.computeRoi(
                listOf(Quad2D(List(4) { Point2D(100.0, 100.0) })),
                640,
                480,
            ),
        )
        // Near bottom-right corner: shifted cleanly inside [0, 640] x [0, 480] while staying square.
        val cornerQuad = Quad2D(listOf(Point2D(560.0, 400.0), Point2D(630.0, 400.0), Point2D(630.0, 470.0), Point2D(560.0, 470.0)))
        val cornerRoi = assertNotNullAndReturn(StickerCenterModelTransform.computeRoi(listOf(cornerQuad), 640, 480))
        assertEquals(cornerRoi.width, cornerRoi.height)
        assertEquals(640, cornerRoi.right)
        assertEquals(480, cornerRoi.bottom)
        assertTrue(cornerRoi.left >= 0 && cornerRoi.top >= 0)

        // Box larger than short side (590 > 480): returns null so pipeline reads the full frame without clipping faces.
        val hugeQuad = Quad2D(listOf(Point2D(10.0, 10.0), Point2D(600.0, 10.0), Point2D(600.0, 470.0), Point2D(10.0, 470.0)))
        assertNull(StickerCenterModelTransform.computeRoi(listOf(hugeQuad), 640, 480))

        // Box <= minSide (420 <= 480) whose 35%-expanded side exceeds 480: clamps to 480x480 without clipping the quad.
        val largeQuad = Quad2D(listOf(Point2D(110.0, 30.0), Point2D(530.0, 30.0), Point2D(530.0, 450.0), Point2D(110.0, 450.0)))
        val clampedRoi = assertNotNullAndReturn(StickerCenterModelTransform.computeRoi(listOf(largeQuad), 640, 480))
        assertEquals(480, clampedRoi.width)
        assertEquals(480, clampedRoi.height)
        assertTrue(clampedRoi.left <= 110 && clampedRoi.right >= 530 && clampedRoi.top <= 30 && clampedRoi.bottom >= 450)

        // Invalid/empty ROI in roiSubFrame returns null.
        val dummy =
            YuvFrame(
                y = YuvPlane(ByteBuffer.allocate(64 * 48), 64, 1),
                u = YuvPlane(ByteBuffer.allocate(32 * 24), 32, 1),
                v = YuvPlane(ByteBuffer.allocate(32 * 24), 32, 1),
                left = 0,
                top = 0,
                right = 64,
                bottom = 48,
            )
        assertNull(StickerCenterModelTransform.roiSubFrame(dummy, 0, StickerCenterModelTransform.UprightRoi(0, 0, 0, 20)))
        assertNull(StickerCenterModelTransform.roiSubFrame(dummy, 0, StickerCenterModelTransform.UprightRoi(50, 0, 20, 20)))
    }

    @Test
    fun `maxFaceMedianSpacingPx takes largest per-face median scaled to 256 px and ignores non-finite points`() {
        fun gridFace(
            pitchX: Double,
            pitchY: Double = pitchX,
            corruptIndex: Int? = null,
        ): FittedFace {
            val centers =
                List(9) { idx ->
                    if (idx == corruptIndex) {
                        Point2D(Double.NaN, 0.0)
                    } else {
                        Point2D(100.0 + (idx % 3) * pitchX, 100.0 + (idx / 3) * pitchY)
                    }
                }
            val quad = Quad2D(listOf(Point2D(0.0, 0.0), Point2D(1.0, 0.0), Point2D(1.0, 1.0), Point2D(0.0, 1.0)))
            return FittedFace(quad, 1.0, (0..8).toList(), centers, 0.0)
        }

        // On 640x480 (long side 640): pitch 20 px -> 20 * 256 / 640 = 8.0 px; pitch 40 px -> 16.0 px.
        val foreshortened = gridFace(pitchX = 20.0, pitchY = 20.0)
        val front = gridFace(pitchX = 40.0, pitchY = 40.0)
        val spacing = assertNotNullAndReturn(StickerCenterModelTransform.maxFaceMedianSpacingPx(listOf(foreshortened, front), 640, 480))
        assertEquals(16.0, spacing, 1e-9)

        // Resolution independence: doubling both pitch and frame dimensions gives the exact same scaled spacing.
        val scaledUp =
            assertNotNullAndReturn(StickerCenterModelTransform.maxFaceMedianSpacingPx(listOf(gridFace(pitchX = 80.0)), 1280, 960))
        assertEquals(16.0, scaledUp, 1e-9)

        // Non-finite point ignored cleanly.
        val withNan =
            assertNotNullAndReturn(
                StickerCenterModelTransform.maxFaceMedianSpacingPx(listOf(gridFace(pitchX = 40.0, corruptIndex = 0)), 640, 480),
            )
        assertEquals(16.0, withNan, 1e-9)

        // Degenerate zero-distance centers, empty faces, or invalid dimensions return null.
        assertNull(StickerCenterModelTransform.maxFaceMedianSpacingPx(listOf(gridFace(pitchX = 0.0)), 640, 480))
        assertNull(StickerCenterModelTransform.maxFaceMedianSpacingPx(emptyList(), 640, 480))
        assertNull(StickerCenterModelTransform.maxFaceMedianSpacingPx(listOf(front), 0, 480))
    }

    private fun expectedCell(
        params: StickerCenterModelTransform.LetterboxParams,
        gx: Int,
        gy: Int,
    ): Pair<Double, Double> {
        val ox = ((gx + 0.5) * StickerCenterModelContract.HEATMAP_STRIDE - params.padLeft) / params.scale
        val oy = ((gy + 0.5) * StickerCenterModelContract.HEATMAP_STRIDE - params.padTop) / params.scale
        return ox to oy
    }

    private fun <T> assertNotNullAndReturn(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
