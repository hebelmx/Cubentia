package dev.cubentia.app.camera.continuous

import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.domain.recognition.continuous.FittedFace
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.ProjectiveGeometry
import dev.cubentia.domain.recognition.continuous.Quad2D
import dev.cubentia.domain.recognition.continuous.QuadObservation
import dev.cubentia.domain.recognition.continuous.RgbColor
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure JVM-testable allocation-light `96×96` bilinear projective quad sampler matching
 * `pc_spike/mapper.py` L174–281 (Story 10.31).
 *
 * Intended for single-threaded use on `analyzerExecutor`: reuses warp and per-cell scratch buffers
 * across frames and steps the projective homography incrementally along each scanline.
 * Open only so tests can substitute [sample] (GH #496).
 */
internal open class ContinuousFaceSampler {
    private val warpRgb = ByteArray(SIDE * SIDE * 3)
    private val warpGray = FloatArray(SIDE * SIDE)
    private val warpInside = BooleanArray(SIDE * SIDE)
    private val cellInside = BooleanArray(CELL_REGIONS.size)
    private var warpClipped = false

    // Max cell pixel count: center cell uses 3 of 4 corners of 6x6 = 108 px; non-center uses ~16x16 = 256 px.
    private val rScratch = DoubleArray(MAX_CELL_PIXELS)
    private val gScratch = DoubleArray(MAX_CELL_PIXELS)
    private val bScratch = DoubleArray(MAX_CELL_PIXELS)
    private val lumaScratch = DoubleArray(MAX_CELL_PIXELS)
    private val cornerMeds = Array(4) { DoubleArray(3) }
    private val cornerY0 = IntArray(4)
    private val cornerX0 = IntArray(4)
    private val cornerR = DoubleArray(MAX_CORNER_PIXELS)
    private val cornerG = DoubleArray(MAX_CORNER_PIXELS)
    private val cornerB = DoubleArray(MAX_CORNER_PIXELS)

    /**
     * Sample [face] (whose quad is in upright crop pixels) directly from [frame] (at sensor [rotationDegrees])
     * into a neutral [QuadObservation] ready for the Quick Scan reader (`FreeFaceScan.onFrame`).
     */
    open fun sample(
        frame: YuvFrame,
        rotationDegrees: Int,
        face: FittedFace,
    ): QuadObservation? {
        if (frame.left < 0 || frame.top < 0 || frame.width <= 0 || frame.height <= 0 ||
            !ProjectiveGeometry.isConvexQuad(face.quad)
        ) {
            return null
        }
        val lastX = (frame.right - 1).toDouble()
        val lastY = (frame.bottom - 1).toDouble()
        // GH #438: face.quad is in continuous upright edge-coordinates (pixel (ix, iy) has center (ix + 0.5, iy + 0.5));
        // convert via uprightToFrame and subtract 0.5 to match warpFromYuv's 0-based pixel-index convention.
        val rawCorners =
            face.quad.corners.map { c ->
                val (fx, fy) =
                    StickerCenterModelTransform.uprightToFrame(
                        ux = c.x,
                        uy = c.y,
                        cropLeft = frame.left,
                        cropTop = frame.top,
                        cropRight = frame.right,
                        cropBottom = frame.bottom,
                        rotationDegrees = rotationDegrees,
                    )
                Point2D(fx - 0.5, fy - 0.5)
            }
        val hRaw = ProjectiveGeometry.findHomography(DST_CORNERS, rawCorners) ?: return null
        if (!validProjection(hRaw) || !findUsableCells(hRaw, frame.left.toDouble(), frame.top.toDouble(), lastX, lastY)) return null
        if (face.trackingOnly) return geometryObservation(face)
        warpFromYuv(frame, hRaw)
        return summarizeWarp(face.quad, face.score)
    }

    /**
     * Sample [face] from an upright packed `RGB24` byte buffer (`width * height * 3` bytes).
     * Used by JVM unit tests and RGB-still parity verification.
     */
    fun sampleRgb(
        rgb: ByteArray,
        width: Int,
        height: Int,
        face: FittedFace,
    ): QuadObservation? {
        if (width <= 0 || height <= 0 || rgb.size / 3 / width < height || !ProjectiveGeometry.isConvexQuad(face.quad)) return null
        // GH #438: face.quad is in continuous edge-coordinates (pixel (ix, iy) has center (ix + 0.5, iy + 0.5));
        // warpFromRgb indexes 0-based pixel centers, so shift by -0.5 to align with sample().
        val srcCorners = face.quad.corners.map { c -> Point2D(c.x - 0.5, c.y - 0.5) }
        val h = ProjectiveGeometry.findHomography(DST_CORNERS, srcCorners) ?: return null
        if (!validProjection(h) || !findUsableCells(h, 0.0, 0.0, (width - 1).toDouble(), (height - 1).toDouble())) return null
        if (face.trackingOnly) return geometryObservation(face)
        warpFromRgb(rgb, width, height, h)
        return summarizeWarp(face.quad, face.score)
    }

    private fun geometryObservation(face: FittedFace) =
        QuadObservation(
            quad = face.quad,
            cellRgbs = NO_CELL_COLORS,
            cellQualities = NO_CELL_QUALITIES,
            sharpness = 0.0,
            hasGlare = false,
            score = face.score,
            trackingOnly = true,
        )

    // A homography's denominator is linear, so checking the corner signs rules out a pole anywhere in the warp.
    private fun validProjection(h: DoubleArray): Boolean =
        DST_CORNERS.all { (x, y) ->
            val den = h[6] * x + h[7] * y + h[8]
            den.isFinite() && abs(den) > 1e-9 && den * h[8] > 0.0 &&
                ((h[0] * x + h[1] * y + h[2]) / den).isFinite() &&
                ((h[3] * x + h[4] * y + h[5]) / den).isFinite()
        }

    private fun findUsableCells(
        h: DoubleArray,
        minX: Double,
        minY: Double,
        maxX: Double,
        maxY: Double,
    ): Boolean {
        fun inside(
            x: Int,
            y: Int,
        ): Boolean {
            val invW = 1.0 / (h[6] * x + h[7] * y + h[8])
            val px = (h[0] * x + h[1] * y + h[2]) * invW
            val py = (h[3] * x + h[4] * y + h[5]) * invW
            return px >= minX - EDGE_EPS && px <= maxX + EDGE_EPS && py >= minY - EDGE_EPS && py <= maxY + EDGE_EPS
        }

        var usable = 0
        for ((idx, region) in CELL_REGIONS.withIndex()) {
            val (x0, x1, y0, y1) = region
            // A projective rectangle with no pole is bounded by its mapped corners. For the logo-tolerant
            // center, the four corner patches collectively read these same extreme pixels.
            val fits = inside(x0, y0) && inside(x1 - 1, y0) && inside(x0, y1 - 1) && inside(x1 - 1, y1 - 1)
            cellInside[idx] = fits
            if (fits) usable++
        }
        return usable >= MIN_AVAILABLE_CELLS
    }

    private fun warpFromYuv(
        frame: YuvFrame,
        h: DoubleArray,
    ) {
        val cropLeft = frame.left
        val cropTop = frame.top
        val maxRawX = (frame.right - 1).coerceAtLeast(cropLeft)
        val maxRawY = (frame.bottom - 1).coerceAtLeast(cropTop)
        val cropLeftD = cropLeft.toDouble()
        val cropTopD = cropTop.toDouble()
        val maxRawXD = maxRawX.toDouble()
        val maxRawYD = maxRawY.toDouble()
        val yBuf = frame.y.buffer
        val yRowStride = frame.y.rowStride
        val yPixStride = frame.y.pixelStride
        val uBuf = frame.u.buffer
        val uRowStride = frame.u.rowStride
        val uPixStride = frame.u.pixelStride
        val vBuf = frame.v.buffer
        val vRowStride = frame.v.rowStride
        val vPixStride = frame.v.pixelStride

        val h00 = h[0]
        val h01 = h[1]
        val h02 = h[2]
        val h10 = h[3]
        val h11 = h[4]
        val h12 = h[5]
        val h20 = h[6]
        val h21 = h[7]
        val h22 = h[8]

        warpClipped = false
        for (y in 0 until SIDE) {
            val row = y * SIDE
            var xNum = h01 * y + h02
            var yNum = h11 * y + h12
            var wDen = h21 * y + h22
            for (x in 0 until SIDE) {
                val invW = 1.0 / wDen
                val rawX = xNum * invW
                val rawY = yNum * invW
                xNum += h00
                yNum += h10
                wDen += h20
                val grayIdx = row + x
                val inside =
                    rawX >= cropLeftD - EDGE_EPS && rawX <= maxRawXD + EDGE_EPS &&
                        rawY >= cropTopD - EDGE_EPS && rawY <= maxRawYD + EDGE_EPS
                warpInside[grayIdx] = inside
                if (!inside) {
                    warpClipped = true
                    continue
                }
                val sx = rawX.coerceIn(cropLeftD, maxRawXD)
                val sy = rawY.coerceIn(cropTopD, maxRawYD)
                val x0 = sx.toInt()
                val y0 = sy.toInt()
                val x1 = if (x0 < maxRawX) x0 + 1 else maxRawX
                val y1 = if (y0 < maxRawY) y0 + 1 else maxRawY
                val wx1 = ((sx - x0) * 256.0 + 0.5).toInt()
                val wy1 = ((sy - y0) * 256.0 + 0.5).toInt()
                val wx0 = 256 - wx1
                val wy0 = 256 - wy1

                val row0 = y0 * yRowStride
                val row1 = y1 * yRowStride
                val col0 = x0 * yPixStride
                val col1 = x1 * yPixStride
                val y00 = yBuf.get(row0 + col0).toInt() and 0xFF
                val y01 = yBuf.get(row0 + col1).toInt() and 0xFF
                val y10 = yBuf.get(row1 + col0).toInt() and 0xFF
                val y11 = yBuf.get(row1 + col1).toInt() and 0xFF
                val yv = ((y00 * wx0 + y01 * wx1) * wy0 + (y10 * wx0 + y11 * wx1) * wy1 + 32768) shr 16

                var rpx = (sx + 0.5).toInt()
                var rpy = (sy + 0.5).toInt()
                if (rpx > maxRawX) rpx = maxRawX
                if (rpy > maxRawY) rpy = maxRawY
                val cx = rpx shr 1
                val cy = rpy shr 1
                val uv = (uBuf.get(cy * uRowStride + cx * uPixStride).toInt() and 0xFF) - 128
                val vv = (vBuf.get(cy * vRowStride + cx * vPixStride).toInt() and 0xFF) - 128

                var r = yv + ((359 * vv) shr 8)
                var g = yv - ((88 * uv + 183 * vv) shr 8)
                var b = yv + ((454 * uv) shr 8)
                if (r < 0) {
                    r = 0
                } else if (r > 255) {
                    r = 255
                }
                if (g < 0) {
                    g = 0
                } else if (g > 255) {
                    g = 255
                }
                if (b < 0) {
                    b = 0
                } else if (b > 255) {
                    b = 255
                }

                val rgbIdx = grayIdx * 3
                warpRgb[rgbIdx] = r.toByte()
                warpRgb[rgbIdx + 1] = g.toByte()
                warpRgb[rgbIdx + 2] = b.toByte()
                warpGray[grayIdx] = yv.toFloat()
            }
        }
    }

    private fun warpFromRgb(
        rgb: ByteArray,
        width: Int,
        height: Int,
        h: DoubleArray,
    ) {
        val maxX = (width - 1).toDouble()
        val maxY = (height - 1).toDouble()
        val h00 = h[0]
        val h01 = h[1]
        val h02 = h[2]
        val h10 = h[3]
        val h11 = h[4]
        val h12 = h[5]
        val h20 = h[6]
        val h21 = h[7]
        val h22 = h[8]

        warpClipped = false
        for (y in 0 until SIDE) {
            val row = y * SIDE
            var xNum = h01 * y + h02
            var yNum = h11 * y + h12
            var wDen = h21 * y + h22
            for (x in 0 until SIDE) {
                val invW = 1.0 / wDen
                val rawX = xNum * invW
                val rawY = yNum * invW
                xNum += h00
                yNum += h10
                wDen += h20
                val grayIdx = row + x
                val inside = rawX >= -EDGE_EPS && rawX <= maxX + EDGE_EPS && rawY >= -EDGE_EPS && rawY <= maxY + EDGE_EPS
                warpInside[grayIdx] = inside
                if (!inside) {
                    warpClipped = true
                    continue
                }
                val sx = rawX.coerceIn(0.0, maxX)
                val sy = rawY.coerceIn(0.0, maxY)
                val x0 = floor(sx).toInt().coerceIn(0, width - 1)
                val y0 = floor(sy).toInt().coerceIn(0, height - 1)
                val x1 = min(x0 + 1, width - 1)
                val y1 = min(y0 + 1, height - 1)
                val fx = (sx - x0).toFloat()
                val fy = (sy - y0).toFloat()
                val w00 = (1f - fx) * (1f - fy)
                val w10 = fx * (1f - fy)
                val w01 = (1f - fx) * fy
                val w11 = fx * fy

                val i00 = (y0 * width + x0) * 3
                val i10 = (y0 * width + x1) * 3
                val i01 = (y1 * width + x0) * 3
                val i11 = (y1 * width + x1) * 3

                val r =
                    (
                        w00 * (rgb[i00].toInt() and 0xFF) +
                            w10 * (rgb[i10].toInt() and 0xFF) +
                            w01 * (rgb[i01].toInt() and 0xFF) +
                            w11 * (rgb[i11].toInt() and 0xFF) + 0.5f
                    ).toInt().coerceIn(0, 255)
                val g =
                    (
                        w00 * (rgb[i00 + 1].toInt() and 0xFF) +
                            w10 * (rgb[i10 + 1].toInt() and 0xFF) +
                            w01 * (rgb[i01 + 1].toInt() and 0xFF) +
                            w11 * (rgb[i11 + 1].toInt() and 0xFF) + 0.5f
                    ).toInt().coerceIn(0, 255)
                val b =
                    (
                        w00 * (rgb[i00 + 2].toInt() and 0xFF) +
                            w10 * (rgb[i10 + 2].toInt() and 0xFF) +
                            w01 * (rgb[i01 + 2].toInt() and 0xFF) +
                            w11 * (rgb[i11 + 2].toInt() and 0xFF) + 0.5f
                    ).toInt().coerceIn(0, 255)

                val rgbIdx = grayIdx * 3
                warpRgb[rgbIdx] = r.toByte()
                warpRgb[rgbIdx + 1] = g.toByte()
                warpRgb[rgbIdx + 2] = b.toByte()
                warpGray[grayIdx] = 0.299f * r + 0.587f * g + 0.114f * b
            }
        }
    }

    private fun summarizeWarp(
        quad: Quad2D,
        score: Double,
    ): QuadObservation? {
        // The incremental warp can differ from the direct corner projection by roundoff at the frame edge.
        // Confirm the preflight mask against the pixels this warp actually wrote before reading its scratch buffers.
        if (warpClipped) {
            var usable = 0
            for ((idx, region) in CELL_REGIONS.withIndex()) {
                if (!cellInside[idx]) continue
                cellInside[idx] = isRegionWritten(region)
                if (cellInside[idx]) usable++
            }
            if (usable < MIN_AVAILABLE_CELLS) return null
        }
        val lapVar = laplacianVariance(warpGray, warpInside)
        val qSharp = ((lapVar - 25.0) / 140.0).coerceIn(0.20, 1.0)
        val qAngle = ProjectiveGeometry.quadQuality(quad).first

        val cellRgbs = ArrayList<RgbColor>(9)
        val cellQuals = ArrayList<Double>(9)
        var anyGlare = false

        for ((idx, region) in CELL_REGIONS.withIndex()) {
            if (!cellInside[idx]) {
                cellRgbs.add(UNAVAILABLE_RGB)
                cellQuals.add(0.0)
                continue
            }
            val (x0, x1, y0, y1) = region
            val isCenter = idx == 4
            val patchHeight = if (isCenter) max(3, (y1 - y0) / 3) else y1 - y0
            val patchWidth = if (isCenter) max(3, (x1 - x0) / 3) else x1 - x0
            val count =
                if (isCenter) {
                    gatherLogoTolerantCenter(y0, y1, x0, x1, patchHeight, patchWidth)
                } else {
                    gatherRect(y0, y1, x0, x1)
                }

            var highlightCount = 0
            var saturatedCount = 0
            var washedOutCount = 0
            var sumR = 0.0
            var sumG = 0.0
            var sumB = 0.0
            for (i in 0 until count) {
                val rv = rScratch[i]
                val gv = gScratch[i]
                val bv = bScratch[i]
                sumR += rv
                sumG += gv
                sumB += bv
                val minChannel = min(rv, min(gv, bv))
                val maxChannel = max(rv, max(gv, bv))
                if (minChannel >= HIGHLIGHT_MIN_CHANNEL) highlightCount++
                if (maxChannel - minChannel >= SATURATED_CHANNEL_SPREAD) saturatedCount++
                if (minChannel >= WASHOUT_MIN_CHANNEL) washedOutCount++
                lumaScratch[i] = (rv + gv + bv) / 3.0
            }
            val meanR = sumR / count
            val meanG = sumG / count
            val meanB = sumB / count
            var varR = 0.0
            var varG = 0.0
            var varB = 0.0
            for (i in 0 until count) {
                val dr = rScratch[i] - meanR
                val dg = gScratch[i] - meanG
                val db = bScratch[i] - meanB
                varR += dr * dr
                varG += dg * dg
                varB += db * db
            }
            val stdRgb = (sqrt(varR / count) + sqrt(varG / count) + sqrt(varB / count)) / 3.0

            // A specular spot has bright, near-neutral pixels inside a saturated sticker.
            // Check their positions before the median sorts reorder the samples.
            val highlightShare = highlightCount.toDouble() / count
            val hasHighlightCandidate =
                highlightShare >= MIN_HIGHLIGHT_SHARE &&
                    saturatedCount > 0 &&
                    saturatedCount >= MIN_SATURATED_SURROUND_SHARE * (count - highlightCount) &&
                    highlightFitsInPatches(count, patchWidth, patchHeight)
            val isWashedOut = washedOutCount >= MIN_WASHOUT_SHARE * count

            var glarePen = 0.0
            if (isWashedOut || hasHighlightCandidate) {
                lumaScratch.sort(0, count)
                val lumaSpread = sortedPercentile(lumaScratch, count, 95.0) - sortedPercentile(lumaScratch, count, 25.0)
                // A compact highlight can also hide the sticker color when it controls the median.
                val highlightCoversMedian = highlightCount > count / 2
                // A uniformly bright, low-spread cell is a clean white sticker, not specular glare
                // (Guided Scan fix 2026-11-16): only treat washed-out cells as glare when the bright
                // pixels form a non-uniform spot (high spread / std) rather than a flat white sticker.
                val washedOutIsSpecular =
                    isWashedOut && (lumaSpread > 20.0 || stdRgb > 12.0 || (highlightCoversMedian && highlightShare < 0.95))
                if (washedOutIsSpecular || (hasHighlightCandidate && (highlightCoversMedian || lumaSpread > 20.0 || stdRgb > 12.0))) {
                    glarePen = min(0.95, 0.60 + highlightShare * 1.2 + max(0.0, lumaSpread - 18.0) / 80.0)
                    anyGlare = true
                }
            }

            val occPen = ((stdRgb - 12.0) / 28.0).coerceIn(0.0, 0.85)
            val q = max(0.01, qAngle * qSharp * (1.0 - glarePen) * (1.0 - occPen))
            cellRgbs.add(
                RgbColor(medianInPlace(rScratch, count), medianInPlace(gScratch, count), medianInPlace(bScratch, count)),
            )
            cellQuals.add(q)
        }

        return QuadObservation(
            quad = quad,
            cellRgbs = cellRgbs,
            cellQualities = cellQuals,
            sharpness = qSharp,
            hasGlare = anyGlare,
            score = score,
        )
    }

    private fun isRegionWritten(region: CellRegion): Boolean {
        for (y in region.y0 until region.y1) {
            val row = y * SIDE
            for (x in region.x0 until region.x1) {
                if (!warpInside[row + x]) return false
            }
        }
        return true
    }

    /**
     * A bright band spanning a patch can be a lighting ramp or the edge of a white sticker.
     * The center's three retained corners are separate patches, each stored in row-major order.
     */
    private fun highlightFitsInPatches(
        count: Int,
        width: Int,
        height: Int,
    ): Boolean {
        val patchSize = width * height
        for (start in 0 until count step patchSize) {
            var minX = width
            var maxX = -1
            var minY = height
            var maxY = -1
            for (offset in 0 until patchSize) {
                val i = start + offset
                if (min(rScratch[i], min(gScratch[i], bScratch[i])) < HIGHLIGHT_MIN_CHANNEL) continue
                val x = offset % width
                val y = offset / width
                minX = min(minX, x)
                maxX = max(maxX, x)
                minY = min(minY, y)
                maxY = max(maxY, y)
            }
            if (maxX - minX == width - 1 || maxY - minY == height - 1) return false
        }
        return true
    }

    private fun gatherRect(
        y0: Int,
        y1: Int,
        x0: Int,
        x1: Int,
    ): Int {
        var n = 0
        for (y in y0 until y1) {
            val rowOff = y * SIDE * 3
            for (x in x0 until x1) {
                val idx = rowOff + x * 3
                rScratch[n] = (warpRgb[idx].toInt() and 0xFF).toDouble()
                gScratch[n] = (warpRgb[idx + 1].toInt() and 0xFF).toDouble()
                bScratch[n] = (warpRgb[idx + 2].toInt() and 0xFF).toDouble()
                n++
            }
        }
        return n
    }

    private fun gatherLogoTolerantCenter(
        y0: Int,
        y1: Int,
        x0: Int,
        x1: Int,
        patchHeight: Int,
        patchWidth: Int,
    ): Int {
        cornerY0[0] = y0
        cornerY0[1] = y0
        cornerY0[2] = y1 - patchHeight
        cornerY0[3] = y1 - patchHeight
        cornerX0[0] = x0
        cornerX0[1] = x1 - patchWidth
        cornerX0[2] = x0
        cornerX0[3] = x1 - patchWidth

        for (k in 0 until 4) {
            var n = 0
            for (y in cornerY0[k] until cornerY0[k] + patchHeight) {
                val rowOff = y * SIDE * 3
                for (x in cornerX0[k] until cornerX0[k] + patchWidth) {
                    val idx = rowOff + x * 3
                    cornerR[n] = (warpRgb[idx].toInt() and 0xFF).toDouble()
                    cornerG[n] = (warpRgb[idx + 1].toInt() and 0xFF).toDouble()
                    cornerB[n] = (warpRgb[idx + 2].toInt() and 0xFF).toDouble()
                    n++
                }
            }
            cornerMeds[k][0] = medianInPlace(cornerR, n)
            cornerMeds[k][1] = medianInPlace(cornerG, n)
            cornerMeds[k][2] = medianInPlace(cornerB, n)
        }

        // Pick the 3 most mutually consistent corners (rejects a logo or finger on 1 corner).
        var worstIdx = 0
        var worstDist = -1.0
        for (i in 0 until 4) {
            var dSum = 0.0
            for (j in 0 until 4) {
                if (i == j) continue
                val dr = cornerMeds[i][0] - cornerMeds[j][0]
                val dg = cornerMeds[i][1] - cornerMeds[j][1]
                val db = cornerMeds[i][2] - cornerMeds[j][2]
                dSum += sqrt(dr * dr + dg * dg + db * db)
            }
            if (dSum > worstDist) {
                worstDist = dSum
                worstIdx = i
            }
        }

        var n = 0
        for (k in 0 until 4) {
            if (k == worstIdx) continue
            for (y in cornerY0[k] until cornerY0[k] + patchHeight) {
                val rowOff = y * SIDE * 3
                for (x in cornerX0[k] until cornerX0[k] + patchWidth) {
                    val idx = rowOff + x * 3
                    rScratch[n] = (warpRgb[idx].toInt() and 0xFF).toDouble()
                    gScratch[n] = (warpRgb[idx + 1].toInt() and 0xFF).toDouble()
                    bScratch[n] = (warpRgb[idx + 2].toInt() and 0xFF).toDouble()
                    n++
                }
            }
        }
        return n
    }

    private data class CellRegion(
        val x0: Int,
        val x1: Int,
        val y0: Int,
        val y1: Int,
    )

    private companion object {
        val NO_CELL_COLORS = List(9) { RgbColor(0.0, 0.0, 0.0) }
        val NO_CELL_QUALITIES = List(9) { 0.0 }

        const val SIDE = 96
        const val MAX_CELL_PIXELS = SIDE * SIDE
        const val MAX_CORNER_PIXELS = (SIDE / 3) * (SIDE / 3)

        const val MIN_AVAILABLE_CELLS = 6

        // Allow only floating-point roundoff when the projection lands exactly on a border pixel.
        const val EDGE_EPS = 1e-9

        // With 8-bit RGB, a high minimum channel also bounds the channel spread.
        const val HIGHLIGHT_MIN_CHANNEL = 239.0
        const val SATURATED_CHANNEL_SPREAD = 35.0
        const val MIN_HIGHLIGHT_SHARE = 0.05
        const val MIN_SATURATED_SURROUND_SHARE = 0.60
        const val WASHOUT_MIN_CHANNEL = 250.0
        const val MIN_WASHOUT_SHARE = 0.90

        val UNAVAILABLE_RGB = RgbColor(0.0, 0.0, 0.0)

        val CELL_REGIONS =
            List(9) { idx ->
                val cellSz = SIDE / 3.0
                val row = idx / 3
                val col = idx % 3
                // GH #438: [0.20..0.80] clears black plastic sticker borders at 2-3 px homography offset
                // while keeping the four 6x6 corner patches outside a centered logo.
                val inset = if (idx == 4) 0.20 else 0.26
                val end = 1.0 - inset
                CellRegion(
                    x0 = ((col + inset) * cellSz).roundToInt(),
                    x1 = ((col + end) * cellSz).roundToInt(),
                    y0 = ((row + inset) * cellSz).roundToInt(),
                    y1 = ((row + end) * cellSz).roundToInt(),
                )
            }

        val DST_CORNERS =
            listOf(
                Point2D(0.0, 0.0),
                Point2D((SIDE - 1).toDouble(), 0.0),
                Point2D((SIDE - 1).toDouble(), (SIDE - 1).toDouble()),
                Point2D(0.0, (SIDE - 1).toDouble()),
            )

        fun laplacianVariance(
            gray: FloatArray,
            inside: BooleanArray,
        ): Double {
            var sum = 0.0
            var sumSq = 0.0
            var total = 0
            for (y in 0 until SIDE) {
                val yUp = if (y == 0) 1 else y - 1
                val yDn = if (y == SIDE - 1) SIDE - 2 else y + 1
                val row = y * SIDE
                val rowUp = yUp * SIDE
                val rowDn = yDn * SIDE
                for (x in 0 until SIDE) {
                    val xLt = if (x == 0) 1 else x - 1
                    val xRt = if (x == SIDE - 1) SIDE - 2 else x + 1
                    // Every source pixel in the stencil must come from the image, including its centre.
                    if (!inside[row + x] || !inside[rowUp + x] || !inside[rowDn + x] || !inside[row + xLt] || !inside[row + xRt]) {
                        continue
                    }
                    val lap =
                        (
                            gray[rowUp + x] +
                                gray[rowDn + x] +
                                gray[row + xLt] +
                                gray[row + xRt] -
                                4.0f * gray[row + x]
                        ).toDouble()
                    sum += lap
                    sumSq += lap * lap
                    total++
                }
            }
            if (total == 0) return 0.0
            val mean = sum / total
            return max(0.0, sumSq / total - mean * mean)
        }

        fun medianInPlace(
            values: DoubleArray,
            count: Int,
        ): Double {
            values.sort(0, count)
            val mid = count / 2
            return if (count % 2 == 1) values[mid] else 0.5 * (values[mid - 1] + values[mid])
        }

        fun sortedPercentile(
            sorted: DoubleArray,
            count: Int,
            p: Double,
        ): Double {
            if (count <= 0) return 0.0
            if (count == 1) return sorted[0]
            val pos = (p / 100.0) * (count - 1)
            val lo = floor(pos).toInt().coerceIn(0, count - 1)
            val hi = ceil(pos).toInt().coerceIn(0, count - 1)
            val frac = pos - lo
            return sorted[lo] * (1.0 - frac) + sorted[hi] * frac
        }
    }
}
