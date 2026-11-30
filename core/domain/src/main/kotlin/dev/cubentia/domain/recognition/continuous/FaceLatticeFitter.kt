package dev.cubentia.domain.recognition.continuous

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure-JVM port of `pc_spike/lattice_fit.py`: converts unordered 2D sticker-center detections
 * into up to `maxFaces` non-overlapping clockwise projective 3×3 face quads.
 *
 * Enhanced in Story 10.37 with:
 * - E4: Score-aware two-tier peak decoding and lattice fitting
 * - E5: Shared-edge guided 2nd/3rd face hypotheses
 * - E6: Guarded temporal quad priors with tracking-only mode for < 6 inliers
 */
object FaceLatticeFitter {
    private val GRID_UV: List<Point2D> =
        List(9) { gi -> Point2D((gi % 3).toDouble(), (gi / 3).toDouble()) }

    private val OUTER_UV: List<Point2D> =
        listOf(
            Point2D(-0.5, -0.5),
            Point2D(2.5, -0.5),
            Point2D(2.5, 2.5),
            Point2D(-0.5, 2.5),
        )

    private const val FULL_SPAN_MASK = 7
    private const val SEED_SCORE_THRESHOLD = 0.45

    /**
     * Backward-compatible delegation: fits [centers] with default confidence scores of 1.0.
     */
    fun fit(
        centers: List<Point2D>,
        maxFaces: Int = 3,
        minInliers: Int = 6,
    ): List<FittedFace> {
        val scored = centers.map { ScoredPeak(it, 1.0) }
        return fitScored(scored, maxFaces, minInliers)
    }

    /**
     * Extract up to [maxFaces] non-overlapping projective 3×3 face quads from scored [peaks].
     *
     * Guardrail 1 (Scale immunity): `nn1` scale estimation (`dMed`, `p25`, `p75`) uses strictly
     * seed peaks (`score >= 0.45`).
     * Guardrail 2 (Seed immunity): Unconstrained lattice triples `(i, j, k)` are generated strictly
     * from `score >= 0.45` seed peaks.
     * Support inliers (`0.25 <= score < 0.45`) act as reprojection inliers. Candidates require
     * at least 4 seed peaks in addition to total inliers `>= minInliers` (or 4..5 for temporal priors).
     */
    fun fitScored(
        peaks: List<ScoredPeak>,
        maxFaces: Int = 3,
        minInliers: Int = 6,
        priorQuads: List<Quad2D> = emptyList(),
    ): List<FittedFace> {
        if (maxFaces <= 0 || minInliers < 4 || peaks.isEmpty()) return emptyList()
        if (peaks.any { !it.isFinite() }) return emptyList()
        val validPriors = priorQuads.filter { q -> q.corners.size == 4 && q.corners.all { it.isFinite() } }
        if (priorQuads.isNotEmpty() && validPriors.size != priorQuads.size) return emptyList()

        val n = peaks.size
        val points = peaks.map { it.point }
        val scores = DoubleArray(n) { peaks[it].score }

        // Scale estimation strictly over seed peaks (score >= 0.45)
        val seedIndices = (0 until n).filter { scores[it] >= SEED_SCORE_THRESHOLD }
        val nSeeds = seedIndices.size
        if (nSeeds < 4 && validPriors.isEmpty()) return emptyList()

        val dMed: Double
        val p75: Double
        val p25: Double

        if (nSeeds >= 4) {
            val seedNn1 = DoubleArray(nSeeds)
            for (si in 0 until nSeeds) {
                var best = Double.POSITIVE_INFINITY
                val pi = points[seedIndices[si]]
                for (sj in 0 until nSeeds) {
                    if (si == sj) continue
                    val d = hypot(pi.x - points[seedIndices[sj]].x, pi.y - points[seedIndices[sj]].y)
                    if (d < best) best = d
                }
                seedNn1[si] = best
            }
            val sortedSeedNn1 = seedNn1.sortedArray()
            dMed = percentile(sortedSeedNn1, 50.0)
            p75 = percentile(sortedSeedNn1, 75.0)
            p25 = percentile(sortedSeedNn1, 25.0)
            if (dMed < 6.0 && p75 < 6.0 && validPriors.isEmpty()) return emptyList()
        } else {
            // If few seeds but prior quads exist, derive nominal scale from prior quad edge lengths
            val meanPriorEdge = validPriors.map { meanQuadEdgeLength(it) / 3.0 }.average()
            dMed = if (meanPriorEdge.isFinite() && meanPriorEdge >= 6.0) meanPriorEdge else 30.0
            p75 = dMed
            p25 = dMed
        }

        val scales = mutableListOf(dMed)
        if (nSeeds > 12 && p75 > 1.6 * max(1.0, p25)) {
            for (s in listOf(p75, p25)) {
                if (s >= 6.0 && scales.all { prev -> abs(s - prev) / max(prev, 1.0) > 0.25 }) {
                    scales.add(s)
                }
            }
        }

        var bestFaces: List<FittedFace> = emptyList()
        var bestCount = -1
        var bestArea = -1.0

        for (scD in scales) {
            if (scD < 6.0) continue
            var avail = (0 until n).toList()
            val faces = mutableListOf<FittedFace>()
            val existingQuads = mutableListOf<Quad2D>()

            for (faceIter in 0 until maxFaces) {
                val fitted =
                    fitOneFace(
                        points = points,
                        scores = scores,
                        availIdx = avail,
                        dMed = scD,
                        existingQuads = existingQuads,
                        minInliers = minInliers,
                        priorQuads = validPriors,
                        fittedFaces = faces,
                    ) ?: break
                faces.add(fitted)
                existingQuads.add(fitted.quad)
                val claimed = fitted.inlierIndices.toHashSet()
                avail = avail.filter { it !in claimed }
                if (avail.size < minInliers) break
            }

            val totalArea = faces.sumOf { ProjectiveGeometry.quadArea(it.quad) }
            if (faces.isNotEmpty() && (faces.size > bestCount || (faces.size == bestCount && totalArea > bestArea))) {
                bestCount = faces.size
                bestArea = totalArea
                bestFaces = faces
            }
            if (scales.size == 1 || (faces.size == maxFaces && scD == dMed)) break
        }
        return bestFaces
    }

    private data class Candidate(
        val primaryScore: Int,
        val inlierCount: Int,
        val scoreSum: Double,
        val meanErr: Double,
        val quad: Quad2D,
        val inliers: List<Int>,
        val gridCenters: List<Point2D>,
        val trackingOnly: Boolean = false,
    ) {
        fun beats(other: Candidate?): Boolean {
            if (other == null) return true
            // Non-tracking-only strictly beats tracking-only
            if (!trackingOnly && other.trackingOnly) return true
            if (trackingOnly && !other.trackingOnly) return false
            if (primaryScore != other.primaryScore) return primaryScore > other.primaryScore
            if (abs(scoreSum - other.scoreSum) > 0.05) return scoreSum > other.scoreSum
            if (inlierCount != other.inlierCount) return inlierCount > other.inlierCount
            return meanErr < other.meanErr
        }
    }

    private fun fitOneFace(
        points: List<Point2D>,
        scores: DoubleArray,
        availIdx: List<Int>,
        dMed: Double,
        existingQuads: List<Quad2D>,
        minInliers: Int,
        priorQuads: List<Quad2D>,
        fittedFaces: List<FittedFace>,
    ): FittedFace? {
        val n = availIdx.size
        if (n < 4) return null
        val pts = Array(n) { points[availIdx[it]] }
        val ptScores = DoubleArray(n) { scores[availIdx[it]] }

        var bestCandidate: Candidate? = null
        val seenMatchSets = HashSet<Set<Int>>()

        // --- Enhancement E6: Guarded Temporal Quad Priors ---
        if (priorQuads.isNotEmpty()) {
            for (priorQuad in priorQuads) {
                if (ProjectiveGeometry.overlapsExisting(priorQuad, existingQuads)) continue
                val priorEdgeLen = meanQuadEdgeLength(priorQuad)
                if (priorEdgeLen < 18.0) continue
                val hPrior = ProjectiveGeometry.findHomography(OUTER_UV, priorQuad.corners) ?: continue

                val priorGrid = ArrayList<Point2D>(9)
                var priorGridOk = true
                for (gi in 0 until 9) {
                    val p = ProjectiveGeometry.perspectiveTransform(hPrior, GRID_UV[gi])
                    if (p == null) {
                        priorGridOk = false
                        break
                    }
                    priorGrid.add(p)
                }
                if (!priorGridOk) continue

                val dLoc = min(dMed, priorEdgeLen / 3.0)
                val tolInit = 0.38 * dLoc
                val tolInitSq = tolInit * tolInit

                val matchGi = ArrayList<Int>(9)
                val matchPi = ArrayList<Int>(9)
                val usedP = BooleanArray(n)
                var rowsMask = 0
                var colsMask = 0

                for (gi in 0 until 9) {
                    val pg = priorGrid[gi]
                    var minD2 = Double.POSITIVE_INFINITY
                    var minIdx = -1
                    for (p in 0 until n) {
                        if (usedP[p]) continue
                        val dx = pg.x - pts[p].x
                        val dy = pg.y - pts[p].y
                        val d2 = dx * dx + dy * dy
                        if (d2 < minD2) {
                            minD2 = d2
                            minIdx = p
                        }
                    }
                    if (minIdx >= 0 && minD2 <= tolInitSq) {
                        usedP[minIdx] = true
                        matchGi.add(gi)
                        matchPi.add(minIdx)
                        rowsMask = rowsMask or (1 shl (gi / 3))
                        colsMask = colsMask or (1 shl (gi % 3))
                    }
                }

                // Guardrail 1: FULL_SPAN_MASK = 7 (all 3 rows and 3 columns spanned)
                if (rowsMask != FULL_SPAN_MASK || colsMask != FULL_SPAN_MASK) continue
                val priorInliers = matchGi.size
                if (priorInliers < 4) continue

                val srcG = List(matchGi.size) { m -> GRID_UV[matchGi[m]] }
                val dstP = List(matchPi.size) { m -> pts[matchPi[m]] }
                val hRefined = ProjectiveGeometry.findHomography(srcG, dstP) ?: continue

                val refinedCorners = ArrayList<Point2D>(4)
                var refinedOk = true
                for (k in 0 until 4) {
                    val pt = ProjectiveGeometry.perspectiveTransform(hRefined, OUTER_UV[k])
                    if (pt == null) {
                        refinedOk = false
                        break
                    }
                    refinedCorners.add(pt)
                }
                if (!refinedOk || ProjectiveGeometry.signedArea2(refinedCorners) <= 0.0) continue
                val refinedQuad = Quad2D(refinedCorners)

                // Guardrail 2: Displacement and distortion bound
                var maxCornerDisp = 0.0
                for (k in 0 until 4) {
                    val disp = hypot(refinedCorners[k].x - priorQuad.corners[k].x, refinedCorners[k].y - priorQuad.corners[k].y)
                    if (disp > maxCornerDisp) maxCornerDisp = disp
                }
                if (maxCornerDisp > 0.35 * priorEdgeLen) continue
                if (!ProjectiveGeometry.isValidFaceQuad(refinedQuad, dMed)) continue
                if (ProjectiveGeometry.overlapsExisting(refinedQuad, existingQuads)) continue

                // Check reprojection of 9 grid points against all available points
                val projGrid = ArrayList<Point2D>(9)
                for (gi in 0 until 9) {
                    val pt = ProjectiveGeometry.perspectiveTransform(hRefined, GRID_UV[gi]) ?: break
                    projGrid.add(pt)
                }
                if (projGrid.size != 9) continue

                val tolFinal = 0.28 * dLoc
                val usedF = BooleanArray(n)
                val fOrigIndices = ArrayList<Int>(9)
                var fRows = 0
                var fCols = 0
                var errSum = 0.0
                var scoreSum = 0.0
                var seedCount = 0

                for (gi in 0 until 9) {
                    val pg = projGrid[gi]
                    var minD2 = Double.POSITIVE_INFINITY
                    var minIdx = -1
                    for (p in 0 until n) {
                        val dx = pg.x - pts[p].x
                        val dy = pg.y - pts[p].y
                        val d2 = dx * dx + dy * dy
                        if (d2 < minD2) {
                            minD2 = d2
                            minIdx = p
                        }
                    }
                    val distV = sqrt(minD2)
                    if (minIdx >= 0 && distV <= tolFinal && !usedF[minIdx]) {
                        usedF[minIdx] = true
                        fOrigIndices.add(availIdx[minIdx])
                        errSum += distV
                        scoreSum += ptScores[minIdx]
                        if (ptScores[minIdx] >= SEED_SCORE_THRESHOLD) seedCount++
                        fRows = fRows or (1 shl (gi / 3))
                        fCols = fCols or (1 shl (gi % 3))
                    }
                }

                if (fRows != FULL_SPAN_MASK || fCols != FULL_SPAN_MASK) continue
                val fCount = fOrigIndices.size
                if (fCount < 4) continue
                val meanErr = errSum / fCount
                if (meanErr > 0.12 * dLoc) continue

                // Guardrail 3: Tracking-only below minInliers (6)
                val isTrackingOnly = fCount < minInliers
                fOrigIndices.sort()
                val edgeBonus = if (ProjectiveGeometry.sharesEdgeWithAny(refinedQuad, existingQuads)) 2 else 0
                val cand =
                    Candidate(
                        primaryScore = fCount + edgeBonus,
                        inlierCount = fCount,
                        scoreSum = scoreSum,
                        meanErr = meanErr,
                        quad = refinedQuad,
                        inliers = fOrigIndices,
                        gridCenters = projGrid,
                        trackingOnly = isTrackingOnly,
                    )
                if (cand.beats(bestCandidate)) {
                    bestCandidate = cand
                }
            }
        }

        // Distance matrix between available points
        val distMat = Array(n) { DoubleArray(n) }
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                val d = hypot(pts[i].x - pts[j].x, pts[i].y - pts[j].y)
                distMat[i][j] = d
                distMat[j][i] = d
            }
        }

        val nbrsPerPt =
            Array(n) { i ->
                val nb = mutableListOf<Int>()
                for (j in 0 until n) {
                    if (j != i && distMat[i][j] in (0.35 * dMed)..(1.65 * dMed)) {
                        nb.add(j)
                    }
                }
                nb.sortBy { distMat[i][it] }
                if (nb.size > 8) nb.subList(0, 8).toList() else nb
            }

        // --- Enhancement E5: Shared-Edge Guided 2nd/3rd Face Fitting ---
        if (fittedFaces.isNotEmpty()) {
            for (prevFace in fittedFaces) {
                val prevQuad = prevFace.quad
                val prevCenters = prevFace.gridCenters
                val edgeStickerIndices =
                    listOf(
                        listOf(0, 1, 2), // Edge 0 (top): row 0
                        listOf(2, 5, 8), // Edge 1 (right): col 2
                        listOf(8, 7, 6), // Edge 2 (bottom): row 2 (reverse)
                        listOf(6, 3, 0), // Edge 3 (left): col 0 (reverse)
                    )

                for (e in 0 until 4) {
                    val sIndices = edgeStickerIndices[e]
                    val s0 = prevCenters[sIndices[0]]
                    val s1 = prevCenters[sIndices[1]]
                    val s2 = prevCenters[sIndices[2]]

                    val edgeLen = hypot(s2.x - s0.x, s2.y - s0.y)
                    if (edgeLen < 12.0) continue
                    val stepAlong = edgeLen / 2.0

                    // Search unclaimed available points for candidate basis vector outward
                    for (anchorIdx in listOf(0, 1, 2)) {
                        val anchorPt =
                            if (anchorIdx == 0) {
                                s0
                            } else if (anchorIdx == 1) {
                                s1
                            } else {
                                s2
                            }
                        for (p in 0 until n) {
                            val dOut = hypot(pts[p].x - anchorPt.x, pts[p].y - anchorPt.y)
                            if (dOut !in (0.35 * dMed)..(1.65 * dMed)) continue
                            if (max(stepAlong, dOut) / max(1e-6, min(stepAlong, dOut)) > 3.0) continue

                            val vOutX = pts[p].x - anchorPt.x
                            val vOutY = pts[p].y - anchorPt.y
                            val vEdgeX = (s2.x - s0.x) / 2.0
                            val vEdgeY = (s2.y - s0.y) / 2.0

                            val cross = vEdgeX * vOutY - vEdgeY * vOutX
                            val sinTh = abs(cross) / max(1e-6, stepAlong * dOut)
                            if (sinTh < 0.40) continue

                            // 2 sign orientations for outward step
                            for (sign in listOf(1.0, -1.0)) {
                                val vx = vOutX * sign
                                val vy = vOutY * sign

                                val dLoc = min(dMed, max(stepAlong, dOut))
                                val tolInitSq = (0.34 * dLoc) * (0.34 * dLoc)
                                val tolFinal = 0.26 * dLoc

                                val matchGi = ArrayList<Int>(9)
                                val matchPi = ArrayList<Int>(9)
                                val usedP = BooleanArray(n)
                                var rowsMask = 0
                                var colsMask = 0

                                for (gi in 0 until 9) {
                                    val gc = gi % 3
                                    val gr = gi / 3
                                    // Project from shared edge along vx, vy
                                    val baseS =
                                        when (e) {
                                            0 -> Point2D(s0.x + gc * vEdgeX, s0.y + gc * vEdgeY)
                                            1 -> Point2D(s0.x + gr * vEdgeX, s0.y + gr * vEdgeY)
                                            2 -> Point2D(s2.x + (2 - gc) * (-vEdgeX), s2.y + (2 - gc) * (-vEdgeY))
                                            else -> Point2D(s2.x + (2 - gr) * (-vEdgeX), s2.y + (2 - gr) * (-vEdgeY))
                                        }
                                    val outStep =
                                        when (e) {
                                            0 -> (2 - gr)
                                            1 -> gc
                                            2 -> gr
                                            else -> (2 - gc)
                                        }
                                    val px = baseS.x + outStep * vx
                                    val py = baseS.y + outStep * vy

                                    var minD2 = Double.POSITIVE_INFINITY
                                    var minIdx = -1
                                    for (candP in 0 until n) {
                                        if (usedP[candP]) continue
                                        val dx = px - pts[candP].x
                                        val dy = py - pts[candP].y
                                        val d2 = dx * dx + dy * dy
                                        if (d2 < minD2) {
                                            minD2 = d2
                                            minIdx = candP
                                        }
                                    }
                                    if (minIdx >= 0 && minD2 <= tolInitSq) {
                                        usedP[minIdx] = true
                                        matchGi.add(gi)
                                        matchPi.add(minIdx)
                                        rowsMask = rowsMask or (1 shl gr)
                                        colsMask = colsMask or (1 shl gc)
                                    }
                                }

                                if (matchGi.size < minInliers || rowsMask != FULL_SPAN_MASK || colsMask != FULL_SPAN_MASK) continue

                                val sig = HashSet<Int>(matchGi.size * 2)
                                for (m in matchGi.indices) sig.add(matchGi[m] * n + matchPi[m])
                                if (!seenMatchSets.add(sig)) continue

                                val srcG = List(matchGi.size) { m -> GRID_UV[matchGi[m]] }
                                val dstP = List(matchPi.size) { m -> pts[matchPi[m]] }
                                val h = ProjectiveGeometry.findHomography(srcG, dstP) ?: continue

                                val projGrid = ArrayList<Point2D>(9)
                                var projOk = true
                                for (gi in 0 until 9) {
                                    val pt = ProjectiveGeometry.perspectiveTransform(h, GRID_UV[gi])
                                    if (pt == null) {
                                        projOk = false
                                        break
                                    }
                                    projGrid.add(pt)
                                }
                                if (!projOk) continue

                                val rawQuadPts = ArrayList<Point2D>(4)
                                for (kCorner in 0 until 4) {
                                    val pt = ProjectiveGeometry.perspectiveTransform(h, OUTER_UV[kCorner])
                                    if (pt == null) {
                                        projOk = false
                                        break
                                    }
                                    rawQuadPts.add(pt)
                                }
                                if (!projOk || ProjectiveGeometry.signedArea2(rawQuadPts) <= 0.0) continue
                                val projQuad = Quad2D(rawQuadPts)
                                if (!ProjectiveGeometry.isValidFaceQuad(projQuad, dMed)) continue
                                if (ProjectiveGeometry.overlapsExisting(projQuad, existingQuads)) continue

                                val usedF = BooleanArray(n)
                                val fOrigIndices = ArrayList<Int>(9)
                                var fRows = 0
                                var fCols = 0
                                var errSum = 0.0
                                var scoreSum = 0.0
                                var seedCount = 0

                                for (gi in 0 until 9) {
                                    val pg = projGrid[gi]
                                    var minD2 = Double.POSITIVE_INFINITY
                                    var minIdx = -1
                                    for (candP in 0 until n) {
                                        val dx = pg.x - pts[candP].x
                                        val dy = pg.y - pts[candP].y
                                        val d2 = dx * dx + dy * dy
                                        if (d2 < minD2) {
                                            minD2 = d2
                                            minIdx = candP
                                        }
                                    }
                                    val distV = sqrt(minD2)
                                    if (minIdx >= 0 && distV <= tolFinal && !usedF[minIdx]) {
                                        usedF[minIdx] = true
                                        fOrigIndices.add(availIdx[minIdx])
                                        errSum += distV
                                        scoreSum += ptScores[minIdx]
                                        if (ptScores[minIdx] >= SEED_SCORE_THRESHOLD) seedCount++
                                        fRows = fRows or (1 shl (gi / 3))
                                        fCols = fCols or (1 shl (gi % 3))
                                    }
                                }

                                val fCount = fOrigIndices.size
                                if (fCount < minInliers || fRows != FULL_SPAN_MASK || fCols != FULL_SPAN_MASK) continue
                                if (seedCount < 4) continue
                                val meanErr = errSum / fCount
                                if (meanErr > 0.12 * dLoc) continue

                                fOrigIndices.sort()
                                val edgeBonus = if (ProjectiveGeometry.sharesEdgeWithAny(projQuad, existingQuads)) 2 else 0
                                val cand =
                                    Candidate(
                                        primaryScore = fCount + edgeBonus,
                                        inlierCount = fCount,
                                        scoreSum = scoreSum,
                                        meanErr = meanErr,
                                        quad = projQuad,
                                        inliers = fOrigIndices,
                                        gridCenters = projGrid,
                                        trackingOnly = false,
                                    )
                                if (cand.beats(bestCandidate)) {
                                    bestCandidate = cand
                                }
                            }
                        }
                    }
                }
            }
        }

        // Guardrail 2 (Seed immunity): Seed triples (i, j, k) come strictly from score >= 0.45 peaks
        val seedOrder =
            (0 until n)
                .filter { ptScores[it] >= SEED_SCORE_THRESHOLD }
                .sortedBy { abs(nbrsPerPt[it].size - 4) }

        var earlyStop = false
        val bestPi = IntArray(9)
        val bestD2 = DoubleArray(9)
        val usedP = BooleanArray(n)
        val usedF = BooleanArray(n)

        for (i in seedOrder) {
            if (earlyStop) break
            val nbrs = nbrsPerPt[i].filter { ptScores[it] >= SEED_SCORE_THRESHOLD }
            if (nbrs.size < 2) continue
            val piXy = pts[i]
            for (aIdx in nbrs.indices) {
                if (earlyStop) break
                val j = nbrs[aIdx]
                val v1x = pts[j].x - piXy.x
                val v1y = pts[j].y - piXy.y
                val l1 = distMat[i][j]
                for (bIdx in nbrs.indices) {
                    if (aIdx == bIdx) continue
                    val k = nbrs[bIdx]
                    val v2x = pts[k].x - piXy.x
                    val v2y = pts[k].y - piXy.y
                    val l2 = distMat[i][k]
                    val cross = v1x * v2y - v1y * v2x
                    val sinTh = cross / max(1e-6, l1 * l2)
                    if (sinTh < 0.40) continue
                    if (max(l1, l2) / max(1e-6, min(l1, l2)) > 3.0) continue

                    val dLoc = min(dMed, max(l1, l2))
                    val tolInitSq = (0.34 * dLoc) * (0.34 * dLoc)
                    val tolFinal = 0.26 * dLoc

                    for (r0 in 0..1) {
                        for (c0 in 0..1) {
                            var closeCount = 0
                            for (gi in 0 until 9) {
                                val gc = gi % 3
                                val gr = gi / 3
                                val px = piXy.x + (gc - c0) * v1x + (gr - r0) * v2x
                                val py = piXy.y + (gc - c0) * v1y + (gr - r0) * v2y
                                var minD2 = Double.POSITIVE_INFINITY
                                var minIdx = 0
                                for (p in 0 until n) {
                                    val dx = px - pts[p].x
                                    val dy = py - pts[p].y
                                    val d2 = dx * dx + dy * dy
                                    if (d2 < minD2) {
                                        minD2 = d2
                                        minIdx = p
                                    }
                                }
                                bestPi[gi] = minIdx
                                bestD2[gi] = minD2
                                if (minD2 <= tolInitSq) closeCount++
                            }
                            if (closeCount < minInliers) continue

                            usedP.fill(false)
                            val matchGi = ArrayList<Int>(9)
                            val matchPi = ArrayList<Int>(9)
                            var rowsMask = 0
                            var colsMask = 0
                            for (gi in 0 until 9) {
                                if (bestD2[gi] <= tolInitSq) {
                                    val pi = bestPi[gi]
                                    if (!usedP[pi]) {
                                        usedP[pi] = true
                                        matchGi.add(gi)
                                        matchPi.add(pi)
                                        rowsMask = rowsMask or (1 shl (gi / 3))
                                        colsMask = colsMask or (1 shl (gi % 3))
                                    }
                                }
                            }
                            if (matchGi.size < minInliers || rowsMask != FULL_SPAN_MASK || colsMask != FULL_SPAN_MASK) {
                                continue
                            }

                            val sig = HashSet<Int>(matchGi.size * 2)
                            for (m in matchGi.indices) {
                                sig.add(matchGi[m] * n + matchPi[m])
                            }
                            if (!seenMatchSets.add(sig)) continue

                            val srcG = List(matchGi.size) { m -> GRID_UV[matchGi[m]] }
                            val dstP = List(matchPi.size) { m -> pts[matchPi[m]] }
                            val h = ProjectiveGeometry.findHomography(srcG, dstP) ?: continue

                            val projGrid = ArrayList<Point2D>(9)
                            var projOk = true
                            for (gi in 0 until 9) {
                                val pt = ProjectiveGeometry.perspectiveTransform(h, GRID_UV[gi])
                                if (pt == null) {
                                    projOk = false
                                    break
                                }
                                projGrid.add(pt)
                            }
                            if (!projOk) continue

                            val rawQuadPts = ArrayList<Point2D>(4)
                            for (kCorner in 0 until 4) {
                                val pt = ProjectiveGeometry.perspectiveTransform(h, OUTER_UV[kCorner])
                                if (pt == null) {
                                    projOk = false
                                    break
                                }
                                rawQuadPts.add(pt)
                            }
                            if (!projOk) continue

                            if (ProjectiveGeometry.signedArea2(rawQuadPts) <= 0.0) continue
                            val projQuad = Quad2D(rawQuadPts)
                            if (!ProjectiveGeometry.isValidFaceQuad(projQuad, dMed)) continue
                            if (ProjectiveGeometry.overlapsExisting(projQuad, existingQuads)) continue

                            usedF.fill(false)
                            val fOrigIndices = ArrayList<Int>(9)
                            var fRows = 0
                            var fCols = 0
                            var errSum = 0.0
                            var maxErr = 0.0
                            var scoreSum = 0.0
                            var seedCount = 0

                            for (gi in 0 until 9) {
                                val pg = projGrid[gi]
                                var minD2 = Double.POSITIVE_INFINITY
                                var minIdx = 0
                                for (p in 0 until n) {
                                    val dx = pg.x - pts[p].x
                                    val dy = pg.y - pts[p].y
                                    val d2 = dx * dx + dy * dy
                                    if (d2 < minD2) {
                                        minD2 = d2
                                        minIdx = p
                                    }
                                }
                                val distV = sqrt(minD2)
                                if (distV <= tolFinal && !usedF[minIdx]) {
                                    usedF[minIdx] = true
                                    fOrigIndices.add(availIdx[minIdx])
                                    errSum += distV
                                    scoreSum += ptScores[minIdx]
                                    if (ptScores[minIdx] >= SEED_SCORE_THRESHOLD) seedCount++
                                    if (distV > maxErr) maxErr = distV
                                    fRows = fRows or (1 shl (gi / 3))
                                    fCols = fCols or (1 shl (gi % 3))
                                }
                            }
                            val fCount = fOrigIndices.size
                            if (fCount < minInliers || fRows != FULL_SPAN_MASK || fCols != FULL_SPAN_MASK) continue
                            // Candidate must have at least 4 seed peaks
                            if (seedCount < 4) continue

                            val meanErr = errSum / fCount
                            if (meanErr > 0.12 * dLoc) continue

                            fOrigIndices.sort()
                            val edgeBonus = if (ProjectiveGeometry.sharesEdgeWithAny(projQuad, existingQuads)) 2 else 0
                            val cand =
                                Candidate(
                                    primaryScore = fCount + edgeBonus,
                                    inlierCount = fCount,
                                    scoreSum = scoreSum,
                                    meanErr = meanErr,
                                    quad = projQuad,
                                    inliers = fOrigIndices,
                                    gridCenters = projGrid,
                                    trackingOnly = false,
                                )
                            if (cand.beats(bestCandidate)) {
                                bestCandidate = cand
                                if (
                                    fCount == 9 &&
                                    meanErr < 0.032 * dLoc &&
                                    maxErr < 0.065 * dLoc &&
                                    (existingQuads.isEmpty() || edgeBonus > 0)
                                ) {
                                    earlyStop = true
                                    break
                                }
                            }
                        }
                        if (earlyStop) break
                    }
                    if (earlyStop) break
                }
            }
        }

        val best = bestCandidate ?: return null
        return FittedFace(
            quad = best.quad,
            score = best.inlierCount.toDouble() / 9.0,
            inlierIndices = best.inliers,
            gridCenters = best.gridCenters,
            meanError = best.meanErr,
            trackingOnly = best.trackingOnly,
        )
    }

    private fun meanQuadEdgeLength(quad: Quad2D): Double {
        val c = quad.corners
        var sum = 0.0
        for (i in 0 until 4) {
            sum += hypot(c[(i + 1) % 4].x - c[i].x, c[(i + 1) % 4].y - c[i].y)
        }
        return sum / 4.0
    }

    internal fun percentile(
        sorted: DoubleArray,
        p: Double,
    ): Double {
        if (sorted.isEmpty()) return 0.0
        if (sorted.size == 1) return sorted[0]
        val pos = (p / 100.0) * (sorted.size - 1)
        val lo = floor(pos).toInt().coerceIn(0, sorted.lastIndex)
        val hi = ceil(pos).toInt().coerceIn(0, sorted.lastIndex)
        val frac = pos - lo
        return sorted[lo] * (1.0 - frac) + sorted[hi] * frac
    }
}
