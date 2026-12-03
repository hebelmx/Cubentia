package dev.cubentia.domain.recognition.continuous

import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeValidator
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.Orientation
import dev.cubentia.domain.cube.ValidationResult
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.Lab
import dev.cubentia.domain.recognition.StickerConfidence
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Cap on each per-cell observation list in [ContinuousFaceletMapper] (GitHub issue #402; parity id I402). This is a deliberate deviation
 * from `pc_spike/mapper.py`, which appends without bound: unbounded lists make per-frame time and heap grow linearly
 * with scan length on a long or stalled scan. While every list is <= the cap, results are identical to the uncapped
 * mapper; 256 is well above the longest per-cell list measured across the S1-S7 stress, hand-off and golden replay
 * sessions (86), so those stay bit-identical. Beyond the cap it is a deliberate approximation: the retained list is the
 * first K entries of the stable descending-quality order by insertion position (a merge appends pending observations
 * after master's own, whatever their frame index), and the robust value's top-K size, count and quality sum are then
 * derived from that retained list, not the full history. Trade-off: once a list is full, a new observation (including a
 * merged pending one) enters only if its quality is strictly above the retained minimum, so later equal-or-lower-quality
 * evidence is ignored.
 */
internal const val MAX_OBS_PER_CELL = 256

/**
 * Consecutive unmatched non-empty frames required to clear `master.tracked` (GitHub issue #433; parity id I433):
 * `master.tracked` survives `MASTER_UNMATCHED_GRACE_FRAMES - 1` (2) unmatched non-empty frames and clears on the 3rd,
 * matching the 3-frame empty-frame grace (`emptyStreak >= 3`) and confirmed-pending miss grace (`maxMiss = 3`).
 */
internal const val MASTER_UNMATCHED_GRACE_FRAMES = 3

/**
 * Pure-JVM mapper derived from `pc_spike/mapper.py` (not an exact port): intrinsics-free 2D shared-edge face graph,
 * historical center-color lock, 24-SO(3) regrip merger with symmetry/outlier guards, zero-mean bounded log-RGB AWB drift,
 * shading-invariant CIELAB + WHITE-referenced hue + exact 8-per-color balanced solver, local cubie invariant reopening,
 * mid-scan layer-twist detection, and canonical `Orientation.HOME` handoff export.
 *
 * Tests can restore mapper.py's behaviour at one site of D1-D4, I401, I402, I405, I432, I434, E3 and E8 through the internal
 * constructor ([MapperDeviation], GitHub #498); the public constructor sets no switch.
 *
 * Deviations from mapper.py (GitHub #411). Each id is catalogued in `Fixtures/continuous/mapper-parity/expected-differences.json`;
 * `MapperParityReplayTest` pins the per-frame differences of its synthetic sessions: three run_spike scenarios (part a; there
 * only E3 produces any) and the part (b) scenarios built per named deviation, on which each of D1-D4, I401, I402 and I432
 * has a listed compared difference (some only jointly with another deviation, `alsoCausedBy` in that file); the part (b)
 * sessions also show E3 cue differences in every session, E8 differences in `pyspike-d4-pastel-strong-cast-v1` and I434
 * differences in two regrip sessions. D1-D4, I401, I402 and I432 are deliberate and each carries a verdict decided by
 * truth labels: Kotlin is kept where on its evidence sessions it is not worse (no more wrong stickers, the true outcome
 * whenever the other side reaches it) than mapper.py and than Kotlin with only that deviation switched off. E1-E8 are
 * differences found by #411 and not yet reviewed. I1037, I412, I433 and I436 are deliberate and change no compared field
 * in the existing parity sessions.
 * - **D1** (verdict: keep; Kotlin detects an early twist mapper.py misses): a face whose outer line looks twisted adds no
 *   observations on that frame, and the frame's AWB step is withheld when any face is line-twisted; mapper.py records them
 *   until the 5-frame twist streak fires and always applies the step.
 * - **D2** (verdict: keep; tie): the zero-mean log-AWB is bounded by scaling all channels jointly to max |channel| 0.36;
 *   mapper.py clips each channel to ±0.36. Since I405 its own evidence session replays identically with it on or off.
 *   Recorded real-phone sessions do not confirm this verdict (docs/evidence/gh-498/).
 * - **D3** (verdict: keep; Kotlin completes a scan mapper.py leaves empty): a merge rescales pending's `rgbAwb` by master's
 *   AWB scale and adds pending's log-AWB into master's; mapper.py copies `rgb_awb` unchanged and leaves master's log-AWB alone.
 *   Recorded real-phone sessions do not confirm this verdict (docs/evidence/gh-498/).
 * - **D4** (verdict: keep; Kotlin completes a scan the raw guard leaves empty): the shared-edge contradiction guard
 *   compares the AWB-compensated centre Lab; mapper.py the raw centre Lab.
 *   Recorded real-phone sessions do not confirm this verdict (docs/evidence/gh-498/).
 * - **I401** (verdict: keep; Kotlin completes where mapper.py reports a false twist): a candidate outer-line twist is
 *   verified structurally against the three ring-neighbour edges around the adjacent turn face (confirming a match,
 *   rejecting when all three neighbours are observed with no match or a visible neighbour's edge did not turn), falling
 *   back to the sticker-colour check (both history and new colour near a sticker prototype) only when structural
 *   evidence is inconclusive (#401); mapper.py counts any non-glare change.
 *   Recorded real-phone sessions do not confirm this verdict (docs/evidence/gh-498/).
 * - **I402** (verdict: keep; tie): per-cell observation lists are capped at [MAX_OBS_PER_CELL] (#402); mapper.py appends
 *   without bound.
 * - **E1**: once a twist is detected, [processFrame] returns at once (no tracking or sampling) and the detecting frame keeps
 *   the previous trackers; mapper.py keeps tracking after the twist.
 * - **E2**: `AllVerified` is checked first (before `BringIntoView` and the pending cues) and needs a valid cube; a 54-sticker
 *   net that does not validate cues `ResolveConflict`. mapper.py says "All 54 stickers verified!" on 54 committed with no
 *   conflict, only while a quad is tracked, no fragment is pending and six faces are seen.
 * - **E3**: the remaining-sides cues count master's confirmed faces; mapper.py counts its observed faces.
 * - **E4**: an empty frame resets the "previous frame had a lone quad" flag; mapper.py keeps `_prev_unattached`.
 * - **E5**: a pending fragment with no live tracker is reset on its first unmatched frame; mapper.py waits for its miss streak.
 * - **E6**: plausible quads must also be finite, convex and clockwise with finite samples; mapper.py checks area and angle only.
 * - **E7**: every pending-to-master promotion also clears the net, support, conflicts and centre prototypes; mapper.py keeps
 *   the old net until the next anchored solve.
 * - **E8**: `ResolveConflict` names the first conflicted slot in URFDLB order; mapper.py sorts by face letter.
 * - **I436** (GH #436 B6): zero-quality cells mark regions outside the camera frame. They retain the quad for
 *   geometry-based tracking and attachment but supply no centre colour evidence and no sticker history. On a
 *   clipped face with only three stable stickers, strong changes along one edge are withheld without counting a twist.
 * - **I437**: shared-edge tolerance is scaled by the shorter of the two matched edges. The mapper selects the
 *   lowest-error match and attaches only if every assigned geometric neighbor predicts the same face and rotation.
 *   mapper.py scales by the quads' mean edge lengths and accepts the first eligible neighbor.
 * - **I1037** (Story 10.37 E9): when the built-in 3-5-centre anchor fails, a saved calibration passed to [processFrame]
 *   may anchor the orientation ([SavedCalibrationAnchor]); mapper.py has no saved calibration. Such an anchor is never
 *   latched: it is dropped before every colour solve and holds only while that frame's centres still pass. Once centre
 *   evidence exists, a change of the applied torch turns the calibration off until [reset] and revokes its anchor. With six
 *   centres a calibration anchor is dropped unless the six-centre solve is decisive, and any ambiguous six-centre solve bars
 *   the calibration from that master fragment. The #401 twist guard (I401) and both pending-to-master promotion rules of
 *   the regrip merger ignore a calibration-made anchor and behave as when unanchored. With no saved calibration (every parity and replay session) nothing changes.
 * - **I432** (verdict: keep; tie, resolves two extra true stickers on frame 107): [ContinuousColorModel.whiteReferencedHueDistance]
 *   linearly blends from weighted Euclidean Lab distance at `min(cx, cp) <= 6.0` to hue-weighted distance at
 *   `min(cx, cp) >= 20.0`, eliminating the discontinuity at `6.0` for slightly tinted white stickers (#432);
 *   mapper.py hard-branches at `cx < 6.0 || cp < 6.0`.
 * - **I433** (GitHub #433): `master.tracked` survives up to [MASTER_UNMATCHED_GRACE_FRAMES] - 1 (2) consecutive
 *   unmatched non-empty frames while a tentative `pending` fragment tracks in parallel; if `master.tracked` re-matches
 *   within the grace window, `pending` is cancelled and direct master tracking resumes without a 24-SO(3) regrip merge.
 *   On the 3rd consecutive unmatched non-empty frame `master.tracked` clears (matching `emptyStreak >= 3`). mapper.py
 *   clears `master.tracked` immediately on the 1st unmatched non-empty frame.
 * - **I434** (GH #434 B4): [filterPlausibleQuads] lowers the relative-area cutoff from `0.28 * maxA` to `0.18 * maxA`
 *   (keeping the `2800.0` px² absolute floor and `quadQuality > 0.0` check) so steeply foreshortened/skewed side faces
 *   fitted by [FaceLatticeFitter] are not silently discarded downstream; mapper.py uses `0.28 * maxA`.
 * - **I405** (GH #405; no verdict): the balanced 8-per-colour solve runs once 40 of the 48 non-centre cells are ready;
 *   mapper.py runs it only with all 48 and reads cells one by one below that.
 * - **I412** (GH #412): [processFrame] accepts an optional `frameIntervalMs: Long? = null`. When provided,
 *   [matchToTracked] scales its displacement tolerance by the elapsed interval since the fragment's last tracked update
 *   (clamped to `[0.42, 0.90] * edgeLen`, with centre-colour evidence for matches beyond the nominal distance).
 *   Empty-frame, master-miss, confirmed-pending-miss, and twist streak limits
 *   are evaluated against elapsed time (`99 ms` / `165 ms`) with minimum frame floors (`>= 2` frames; single-frame loss
 *   only on gaps `>= 250 ms`). Sessions without timing keep the original frame-count rules;
 *   mapper.py uses fixed 30 fps per-frame constants.
 * - **I1037-E6** (Story 10.37): tracking-only quads update matched geometry without supplying color evidence.
 */
class ContinuousFaceletMapper internal constructor(
    spikeBehaviour: Set<MapperDeviation>,
) {
    /** The production mapper: every deviation from `mapper.py` in effect. */
    constructor() : this(emptySet())

    // GH #498: each flag restores mapper.py's behaviour at one deviation's site; all false in production.
    private val spikeD1 = MapperDeviation.D1 in spikeBehaviour
    private val spikeD2 = MapperDeviation.D2 in spikeBehaviour
    private val spikeD3 = MapperDeviation.D3 in spikeBehaviour
    private val spikeD4 = MapperDeviation.D4 in spikeBehaviour
    private val spikeI401 = MapperDeviation.I401 in spikeBehaviour
    private val spikeI402 = MapperDeviation.I402 in spikeBehaviour
    private val spikeI405 = MapperDeviation.I405 in spikeBehaviour
    private val spikeI432 = MapperDeviation.I432 in spikeBehaviour
    private val spikeI434 = MapperDeviation.I434 in spikeBehaviour
    private val spikeE3 = MapperDeviation.E3 in spikeBehaviour
    private val spikeE8 = MapperDeviation.E8 in spikeBehaviour

    private data class LabVec(
        val l: Double,
        val a: Double,
        val b: Double,
    ) {
        fun dist(o: LabVec): Double {
            val dl = l - o.l
            val da = a - o.a
            val db = b - o.b
            return sqrt(dl * dl + da * da + db * db)
        }

        operator fun plus(o: LabVec): LabVec = LabVec(l + o.l, a + o.a, b + o.b)

        operator fun minus(o: LabVec): LabVec = LabVec(l - o.l, a - o.a, b - o.b)

        fun toDomainLab(): Lab = Lab(l.coerceIn(0.0, 100.0), a, b)

        companion object {
            fun from(lab: Lab): LabVec = LabVec(lab.l, lab.a, lab.b)
        }
    }

    private data class CellObs(
        val frameIndex: Int,
        val rgbAwb: RgbColor,
        val lab: LabVec,
        val quality: Double,
    )

    private data class RobustLab(
        val lab: LabVec,
        val standardLab: Lab?,
        val qualitySum: Double,
        val count: Int,
    )

    private data class TrackedFace(
        val fragFace: Face,
        val alignedQuad: Quad2D,
        val rawRgbs: List<RgbColor>,
        val quals: List<Double>,
    )

    private data class AssignedFace(
        val fragFace: Face,
        val alignedQuad: Quad2D,
        val shift: Int,
    )

    /** Cumulative count of uncached [CubeFragment.faceRobustLab] computations, shared by every fragment of one mapper. */
    private class RobustRecomputeCounter {
        var count: Long = 0
    }

    private class CubeFragment(
        val fragId: Int,
        private val recomputeCounter: RobustRecomputeCounter,
        private val obsCap: Int,
    ) {
        private val obs: Array<ArrayList<CellObs>> = Array(Face.entries.size * 9) { ArrayList() }
        private val robustCache: Array<RobustLab?> = arrayOfNulls(Face.entries.size * 9)
        private val robustCacheValid: BooleanArray = BooleanArray(Face.entries.size * 9)
        private val robustStdCache: Array<RobustLab?> = arrayOfNulls(Face.entries.size * 9)
        private val robustStdCacheValid: BooleanArray = BooleanArray(Face.entries.size * 9)
        val observedFaces: MutableSet<Face> = LinkedHashSet()
        var tracked: MutableMap<Face, TrackedFace> = LinkedHashMap()
        val logAwb: DoubleArray = DoubleArray(3)
        val twistStreak: IntArray = IntArray(Face.entries.size)
        val twistStreakMs: LongArray = LongArray(Face.entries.size)

        fun clearTimedTwistStreaks(keep: Set<Face> = emptySet()) {
            for (face in Face.entries) {
                if (face in keep) continue
                twistStreak[face.ordinal] = 0
                twistStreakMs[face.ordinal] = 0L
            }
        }

        var msSinceTrackedUpdate: Long = 0L
        var frameCount: Int = 0

        /** Read-only view of one cell's observations; every mutation goes through [addObs]. */
        fun obsList(
            face: Face,
            cellIdx: Int,
        ): List<CellObs> = obs[face.ordinal * 9 + cellIdx]

        /** Largest per-cell observation list in this fragment. */
        fun maxObsListSize(): Int = obs.maxOf { it.size }

        /**
         * The only mutation path for a cell's observation list. Keeps at most [MAX_OBS_PER_CELL] entries: when the list
         * is full, the observation that sorts last in the stable descending-quality order is dropped (minimum quality;
         * on ties the latest by insertion position, which may be [o] itself), so the retained membership is the first K
         * entries of that order. Results match the uncapped list only while it is <= the cap; past it this is a
         * deliberate approximation (see [MAX_OBS_PER_CELL]), and a new observation enters a full list only if its
         * quality is strictly above the retained minimum. The cell's robust cache is invalidated only when the list
         * actually changes.
         */
        fun addObs(
            face: Face,
            cellIdx: Int,
            o: CellObs,
        ) {
            val idx = face.ordinal * 9 + cellIdx
            val lst = obs[idx]
            // Kept (GH #411 I402): the cap bounds per-frame time and heap on a long scan; its long-hold evidence ends equal to mapper.py.
            if (lst.size >= obsCap) {
                var minIdx = 0
                for (i in 1 until lst.size) {
                    // <= keeps the latest index among equal minimum qualities.
                    if (lst[i].quality <= lst[minIdx].quality) minIdx = i
                }
                // The new observation is the latest, so it loses every tie and is the one dropped.
                if (o.quality <= lst[minIdx].quality) return
                lst.removeAt(minIdx)
            }
            lst.add(o)
            robustCacheValid[idx] = false
            robustStdCacheValid[idx] = false
            robustCache[idx] = null
            robustStdCache[idx] = null
        }

        /** Cached robust value of one cell; identical to [computeFaceRobustLab] for the cell's current list. */
        fun faceRobustLab(
            face: Face,
            cellIdx: Int,
            includeStandardLab: Boolean = false,
        ): RobustLab? {
            val idx = face.ordinal * 9 + cellIdx
            val valid = if (includeStandardLab) robustStdCacheValid else robustCacheValid
            val cache = if (includeStandardLab) robustStdCache else robustCache
            if (valid[idx]) return cache[idx]
            val r = computeFaceRobustLab(obs[idx], includeStandardLab = includeStandardLab)
            recomputeCounter.count++
            cache[idx] = r
            valid[idx] = true
            return r
        }

        private fun computeFaceRobustLab(
            lst: List<CellObs>,
            topKFrac: Double = 0.45,
            includeStandardLab: Boolean = false,
        ): RobustLab? {
            if (lst.isEmpty()) return null
            val ordered = lst.sortedByDescending { it.quality }
            val maxQ = ordered[0].quality
            val qFloor = max(0.12, 0.45 * maxQ)
            val clean = ordered.filter { it.quality >= qFloor }.ifEmpty { listOf(ordered[0]) }
            val k = max(min(3, clean.size), ceil(clean.size * topKFrac).toInt()).coerceAtMost(clean.size)
            var top = clean.subList(0, k)
            if (top.size == 2 && top[0].lab.dist(top[1].lab) > 18.0) return null

            if (top.size >= 4) {
                val medL = medianOf(DoubleArray(top.size) { top[it].lab.l })
                val medA = medianOf(DoubleArray(top.size) { top[it].lab.a })
                val medB = medianOf(DoubleArray(top.size) { top[it].lab.b })
                val med = LabVec(medL, medA, medB)
                val ds = DoubleArray(top.size) { top[it].lab.dist(med) }
                val p75 = FaceLatticeFitter.percentile(ds.sortedArray(), 75.0)
                val thresh = max(12.0, p75 * 1.4)
                val inliers = top.filterIndexed { idx, _ -> ds[idx] <= thresh }
                if (inliers.isNotEmpty()) top = inliers
            }

            var wSum = 0.0
            var lSum = 0.0
            var aSum = 0.0
            var bSum = 0.0
            var stdLSum = 0.0
            var stdASum = 0.0
            var stdBSum = 0.0
            for (o in top) {
                wSum += o.quality
                lSum += o.lab.l * o.quality
                aSum += o.lab.a * o.quality
                bSum += o.lab.b * o.quality
                if (includeStandardLab) {
                    val stdLab = ContinuousColorModel.rgbToLab(o.rgbAwb)
                    stdLSum += stdLab.l * o.quality
                    stdASum += stdLab.a * o.quality
                    stdBSum += stdLab.b * o.quality
                }
            }
            val denom = max(1e-6, wSum)
            val est = LabVec(lSum / denom, aSum / denom, bSum / denom)
            val stdEst =
                if (includeStandardLab) {
                    Lab((stdLSum / denom).coerceIn(0.0, 100.0), stdASum / denom, stdBSum / denom)
                } else {
                    null
                }
            val cleanQSum = clean.sumOf { it.quality }
            return RobustLab(est, stdEst, cleanQSum, clean.size)
        }

        fun confirmedFaces(
            minN: Int = 2,
            minQ: Double = 0.40,
        ): Set<Face> {
            val out = LinkedHashSet<Face>()
            for (f in observedFaces) {
                val r = faceRobustLab(f, 4)
                if (r != null && r.count >= minN && r.qualitySum >= minQ) {
                    out.add(f)
                }
            }
            return out
        }
    }

    private var master: CubeFragment? = null
    private var pending: CubeFragment? = null
    private var nextFragId: Int = 0
    private var hasPrevUnattached: Boolean = false
    private var globalRotIdx: Int? = null
    private var centerPrototypes: Map<Color, LabVec>? = null
    private var net: MutableMap<Face, Array<Color?>> = emptyNet()
    private var slotSupport: MutableMap<FaceSlot, Double> = HashMap()
    private var conflictedSlots: MutableSet<FaceSlot> = LinkedHashSet()
    private var twistDetected: Boolean = false
    private var twistFrame: Int? = null
    private var emptyStreak: Int = 0
    private var emptyStreakMs: Long = 0L
    private var masterMissStreak: Int = 0
    private var masterMissStreakMs: Long = 0L
    private var pendingMissStreak: Int = 0
    private var pendingMissStreakMs: Long = 0L
    private var lastFrameIntervalMs: Long? = null
    private var timedSession = false
    private var lastCue: ContinuousScanCue = ContinuousScanCue.BringIntoView

    // Story 10.37 E9 (I1037): whether [globalRotIdx] was made by the saved calibration (never latched); whether the
    // calibration may no longer anchor the current master fragment (any ambiguous six-centre solve on it); whether
    // a torch change after centre evidence turned it off until [reset]; and the torch lit on the previous frame.
    private var calibrationAnchored: Boolean = false
    private var calibrationBarred: Boolean = false
    private var calibrationOff: Boolean = false
    private var lastTorchLit: Boolean? = null
    private var lastFrameCalibration: CalibrationCenters? = null
    private val reappearanceMergeCountInternal: MutableList<Int> = mutableListOf()

    private val robustRecomputeCounter = RobustRecomputeCounter()

    // GH #405: per-canonical-slot record of the latest colour solve, preallocated (kind code, then qualitySum / bestD /
    // chosenD, margin and count); read only by [unreadSlots].
    private var unreadValid = false
    private val unreadKind = ByteArray(Face.entries.size * 9)
    private val unreadA = DoubleArray(Face.entries.size * 9)
    private val unreadB = DoubleArray(Face.entries.size * 9)
    private val unreadCount = IntArray(Face.entries.size * 9)

    /** Test hook: largest per-cell observation list across the live master and pending fragments. */
    internal val maxObsListSize: Int
        get() = max(master?.maxObsListSize() ?: 0, pending?.maxObsListSize() ?: 0)

    /** Test hook: retained (frameIndex, quality) observations of one master cell, in insertion order. */
    internal fun masterCellObservations(
        face: Face,
        cellIdx: Int,
    ): List<Pair<Int, Double>> = master?.obsList(face, cellIdx)?.map { it.frameIndex to it.quality } ?: emptyList()

    /** Test hook: latest white-balance-compensated RGB stored for one master cell. */
    internal fun masterLatestCellRgb(
        face: Face,
        cellIdx: Int,
    ): RgbColor? = master?.obsList(face, cellIdx)?.lastOrNull()?.rgbAwb

    /** Test hook: cumulative number of uncached per-cell robust-Lab computations since construction. */
    internal val robustRecomputeCount: Long get() = robustRecomputeCounter.count

    /** Whether the master still has a tracked geometry to match on the next frame. */
    internal val hasTrackedMaster: Boolean get() = master?.tracked?.isNotEmpty() == true

    /** Number of pending fragments created since reset, including replacements before a merge. */
    internal val pendingFragmentsStarted: Int get() = (nextFragId - 1).coerceAtLeast(0)

    /** Number of regrip reappearance merges/promotions recorded during this session. */
    val reappearanceMergeCount: Int get() = reappearanceMergeCountInternal.size

    /** Current running log-RGB AWB drift of the active master fragment (zero if none). */
    val masterLogAwb: DoubleArray get() = master?.logAwb?.copyOf() ?: DoubleArray(3)

    /** Consecutive frames with no plausible quad so far (read-only, GH #403 tests). */
    val emptyFrameStreak: Int get() = emptyStreak

    private var plausibleCount = 0

    /**
     * GH #409 (debug overlay): how many of the last [processFrame]'s detections passed the plausibility filter; 0 on a
     * frame after a twist (not processed) and after [reset].
     */
    val lastPlausibleQuadCount: Int get() = plausibleCount

    /** Reset all session state in place. */
    fun reset() {
        unreadValid = false
        plausibleCount = 0
        master = null
        pending = null
        nextFragId = 0
        hasPrevUnattached = false
        globalRotIdx = null
        centerPrototypes = null
        net = emptyNet()
        slotSupport = HashMap()
        conflictedSlots = LinkedHashSet()
        twistDetected = false
        twistFrame = null
        emptyStreak = 0
        emptyStreakMs = 0L
        masterMissStreak = 0
        masterMissStreakMs = 0L
        pendingMissStreak = 0
        pendingMissStreakMs = 0L
        lastFrameIntervalMs = null
        timedSession = false
        lastCue = ContinuousScanCue.BringIntoView
        reappearanceMergeCountInternal.clear()
        calibrationAnchored = false
        calibrationBarred = false
        calibrationOff = false
        lastTorchLit = null
        lastFrameCalibration = null
    }

    /** Story 10.37 E9 (debug and wiring tests): the saved calibration the last processed frame was given; null after [reset]. */
    val frameCalibration: CalibrationCenters? get() = lastFrameCalibration

    /** Story 10.37 E9 (debug and wiring tests): the torch state the last processed frame was given; null after [reset]. */
    val frameTorchLit: Boolean? get() = lastTorchLit

    /** GH #412 (wiring tests): the analysed frame interval in ms the last processed frame was given; null when omitted or after [reset]. */
    val frameIntervalMs: Long? get() = lastFrameIntervalMs

    /** Story 10.37 E9 (test hook): whether the current global anchor was made by the saved calibration. */
    internal val anchoredByCalibration: Boolean get() = calibrationAnchored

    /** Story 10.37 E9 (test hook): whether the saved calibration may no longer anchor (barred fragment or torch change). */
    internal val calibrationUnavailable: Boolean get() = calibrationBarred || calibrationOff

    /**
     * Process one frame of neutral [QuadObservation] detections and return the updated snapshot. Parity E1 (GH #411): after
     * a twist the frame is not processed at all.
     *
     * Story 10.37 E9 (I1037): [savedCalibration] is the Learner's persisted calibration as of this frame (null: none) and
     * [torchLit] the torch applied to it; with the defaults the mapper behaves exactly as before.
     *
     * GH #412 (I412): [frameIntervalMs] is the elapsed milliseconds since the previous analysed frame. A missing
     * interval uses the original frame-count rules until the first measured interval, then a nominal 33 ms fallback.
     */
    fun processFrame(
        frameIndex: Int,
        detections: List<QuadObservation>,
        savedCalibration: CalibrationCenters? = null,
        torchLit: Boolean = false,
        frameIntervalMs: Long? = null,
    ): ContinuousScanSnapshot {
        lastFrameIntervalMs = frameIntervalMs
        if (twistDetected) {
            plausibleCount = 0
            val cue = ContinuousScanCue.LayerTwistDetected
            lastCue = cue
            return buildSnapshot(frameIndex, emptyList(), cue)
        }
        lastFrameCalibration = savedCalibration
        if (frameIntervalMs != null) timedSession = true
        val dtMs = if (timedSession) (frameIntervalMs ?: FALLBACK_FRAME_INTERVAL_MS).coerceIn(1L, MAX_FRAME_INTERVAL_MS) else null
        if (dtMs != null && dtMs >= SINGLE_FRAME_LOSS_MS) master?.clearTimedTwistStreaks()
        trackTorch(torchLit)
        val plausible = filterPlausibleQuads(detections)
        plausibleCount = plausible.size
        if (plausible.isEmpty()) {
            // Parity E4 (GH #411): mapper.py keeps _prev_unattached across empty frames.
            hasPrevUnattached = false
            emptyStreak++
            if (dtMs != null) {
                emptyStreakMs += dtMs
                master?.clearTimedTwistStreaks()
            }
            if (lossStreakExceeded(emptyStreak, emptyStreakMs, dtMs, nominalFrames = 3)) {
                master?.tracked?.clear()
                master?.msSinceTrackedUpdate = 0L
                pending?.tracked?.clear()
                pending?.msSinceTrackedUpdate = 0L
                masterMissStreak = 0
                masterMissStreakMs = 0L
            } else if (dtMs != null) {
                master?.let {
                    if (it.tracked.isNotEmpty()) {
                        it.msSinceTrackedUpdate = (it.msSinceTrackedUpdate + dtMs).coerceAtMost(MAX_FRAME_INTERVAL_MS)
                    }
                }
                pending?.let {
                    if (it.tracked.isNotEmpty()) {
                        it.msSinceTrackedUpdate = (it.msSinceTrackedUpdate + dtMs).coerceAtMost(MAX_FRAME_INTERVAL_MS)
                    }
                }
            }
            val cue = computeCue(anyGlare = false, trackedNow = emptyList())
            lastCue = cue
            return buildSnapshot(frameIndex, emptyList(), cue)
        }

        emptyStreak = 0
        emptyStreakMs = 0L
        var anyGlare = false

        val currentMaster = master
        val trusted = plausible.indices.filter { !plausible[it].trackingOnly }
        if (currentMaster == null) {
            if (trusted.size >= 2 || (trusted.isNotEmpty() && hasPrevUnattached)) {
                val created = newFragment()
                master = created
                val order = trusted.sortedByDescending { ProjectiveGeometry.quadArea(plausible[it].quad) }
                val assigned = LinkedHashMap<Int, AssignedFace>()
                assigned[order[0]] = AssignedFace(Face.F, plausible[order[0]].quad, shift = 0)
                attachBySharedEdge(created, plausible, assigned, order.drop(1))
                anyGlare = updateFragmentObservations(created, frameIndex, plausible, assigned, dtMs)
                hasPrevUnattached = false
            } else {
                hasPrevUnattached = trusted.isNotEmpty()
            }
        } else {
            var masterMatched = false
            if (currentMaster.tracked.isNotEmpty()) {
                val (assigned, unmatched) = matchToTracked(currentMaster, plausible, dtMs)
                if (assigned.isNotEmpty()) {
                    masterMatched = true
                    masterMissStreak = 0
                    masterMissStreakMs = 0L
                    pending = null
                    pendingMissStreak = 0
                    pendingMissStreakMs = 0L
                    attachBySharedEdge(currentMaster, plausible, assigned, unmatched)
                    anyGlare = updateFragmentObservations(currentMaster, frameIndex, plausible, assigned, dtMs)
                } else {
                    // GH #433 (I433): keep master.tracked alive across transient 1-2 frame disturbances while
                    // tracking a tentative pending fragment in parallel so real regrips incur zero latency.
                    masterMissStreak++
                    if (dtMs != null) {
                        masterMissStreakMs += dtMs
                        currentMaster.clearTimedTwistStreaks()
                    }
                    if (lossStreakExceeded(masterMissStreak, masterMissStreakMs, dtMs, nominalFrames = MASTER_UNMATCHED_GRACE_FRAMES)) {
                        currentMaster.tracked.clear()
                        currentMaster.msSinceTrackedUpdate = 0L
                        masterMissStreak = 0
                        masterMissStreakMs = 0L
                    } else if (dtMs != null) {
                        currentMaster.msSinceTrackedUpdate =
                            (currentMaster.msSinceTrackedUpdate + dtMs).coerceAtMost(MAX_FRAME_INTERVAL_MS)
                    }
                }
            }

            if (!masterMatched) {
                val curPending = pending
                if (curPending == null && trusted.isNotEmpty()) {
                    val created = newFragment()
                    pending = created
                    pendingMissStreak = 0
                    pendingMissStreakMs = 0L
                    val order = trusted.sortedByDescending { ProjectiveGeometry.quadArea(plausible[it].quad) }
                    val assigned = LinkedHashMap<Int, AssignedFace>()
                    assigned[order[0]] = AssignedFace(Face.F, plausible[order[0]].quad, shift = 0)
                    attachBySharedEdge(created, plausible, assigned, order.drop(1))
                    anyGlare = updateFragmentObservations(created, frameIndex, plausible, assigned, dtMs)
                } else if (curPending != null) {
                    val (assigned, unmatched) = matchToTracked(curPending, plausible, dtMs)
                    if (assigned.isEmpty()) {
                        pendingMissStreak++
                        if (dtMs != null) {
                            pendingMissStreakMs += dtMs
                        }
                        val pendingTimedOut =
                            if (curPending.confirmedFaces().isNotEmpty()) {
                                lossStreakExceeded(pendingMissStreak, pendingMissStreakMs, dtMs, nominalFrames = 3)
                            } else {
                                dtMs == null || pendingMissStreakMs >= FALLBACK_FRAME_INTERVAL_MS
                            }
                        // Parity E5 (GH #411): the tracked.isEmpty() reset is not in mapper.py.
                        if (trusted.isNotEmpty() && (curPending.tracked.isEmpty() || pendingTimedOut)) {
                            val resetFrag = newFragment()
                            pending = resetFrag
                            pendingMissStreak = 0
                            pendingMissStreakMs = 0L
                            val order =
                                trusted.sortedByDescending {
                                    ProjectiveGeometry.quadArea(plausible[it].quad)
                                }
                            val freshAssigned = LinkedHashMap<Int, AssignedFace>()
                            freshAssigned[order[0]] = AssignedFace(Face.F, plausible[order[0]].quad, shift = 0)
                            attachBySharedEdge(resetFrag, plausible, freshAssigned, order.drop(1))
                            anyGlare = updateFragmentObservations(resetFrag, frameIndex, plausible, freshAssigned, dtMs)
                        } else if (dtMs != null) {
                            curPending.msSinceTrackedUpdate =
                                (curPending.msSinceTrackedUpdate + dtMs).coerceAtMost(MAX_FRAME_INTERVAL_MS)
                        }
                    } else {
                        pendingMissStreak = 0
                        pendingMissStreakMs = 0L
                        attachBySharedEdge(curPending, plausible, assigned, unmatched)
                        anyGlare = updateFragmentObservations(curPending, frameIndex, plausible, assigned, dtMs)
                    }
                }
                if (currentMaster.tracked.isEmpty()) {
                    tryMergePending(frameIndex)
                }
            }
        }

        solveGlobalColorsAndNet(savedCalibration, torchLit)

        val active =
            pending?.takeIf { it.tracked.isNotEmpty() }
                ?: master
        val visQuads = ArrayList<TrackedQuadOverlay>()
        if (active != null) {
            val rot = globalRotIdx
            for ((fname, tf) in active.tracked) {
                val canonical =
                    if (active === master && rot != null) {
                        ContinuousCubeGeometry.rotateFace(fname, rot)
                    } else {
                        null
                    }
                visQuads.add(TrackedQuadOverlay(face = canonical, localFace = fname, quad = tf.alignedQuad))
            }
        }

        val cue = computeCue(anyGlare, visQuads)
        lastCue = cue
        return buildSnapshot(frameIndex, visQuads, cue)
    }

    /** Export the current scan as a typed domain handoff payload (canonicalized to `Orientation.HOME` when anchored). */
    fun exportHandoff(): ContinuousScanHandoff {
        val m = master ?: return ContinuousScanHandoff(emptyMap(), calibration = null, globalAnchored = false)
        val rot = globalRotIdx
        val confirmed = m.confirmedFaces()
        if (rot == null) {
            val localFaces = LinkedHashMap<Face, ContinuousFaceHandoff>()
            for (mf in confirmed) {
                val labs = List(9) { mi -> m.faceRobustLab(mf, mi, includeStandardLab = true)?.standardLab }
                localFaces[mf] =
                    ContinuousFaceHandoff(
                        face = mf,
                        colors = List(9) { null },
                        confidence = List(9) { StickerConfidence.UNCERTAIN },
                        labs = labs,
                        orientationLocked = false,
                    )
            }
            return ContinuousScanHandoff(faces = localFaces, calibration = null, globalAnchored = false)
        }

        val exportFaces: Set<Face> =
            if (validateCompleteNet() != null) {
                m.observedFaces
            } else {
                confirmed
            }
        val locked = exportFaces.size >= 2
        val canonFaces = LinkedHashMap<Face, ContinuousFaceHandoff>()
        val standardCenters = LinkedHashMap<Color, Lab>()
        for (mf in exportFaces) {
            val cf = ContinuousCubeGeometry.rotateFace(mf, rot)
            val labs = arrayOfNulls<Lab>(9)
            for (mi in 0 until 9) {
                val slot = ContinuousCubeGeometry.rotateSlot(mf, mi, rot)
                labs[slot.cellIndex] = m.faceRobustLab(mf, mi, includeStandardLab = true)?.standardLab
            }
            labs[4]?.takeIf { it.isValid() }?.let { standardCenters[Color.home(cf)] = it }
            val faceColors = net.getValue(cf)
            val colors =
                List(9) { ci ->
                    if (ci == 4) Color.home(cf) else faceColors[ci]
                }
            val confidence =
                List(9) { ci ->
                    if (colors[ci] != null) StickerConfidence.CONFIDENT else StickerConfidence.UNCERTAIN
                }
            canonFaces[cf] =
                ContinuousFaceHandoff(
                    face = cf,
                    colors = colors,
                    confidence = confidence,
                    labs = labs.toList(),
                    orientationLocked = locked,
                )
        }

        val calibration =
            standardCenters
                .takeIf { it.size == Color.entries.size }
                ?.let { centers ->
                    CalibrationCenters(Color.entries.associateWith { c -> centers.getValue(c) })
                }

        val orderedFaces = Face.entries.mapNotNull { f -> canonFaces[f]?.let { f to it } }.toMap()
        return ContinuousScanHandoff(faces = orderedFaces, calibration = calibration, globalAnchored = true)
    }

    /** Export the current scan result (`Complete`, `Partial`, or `TwistDetected`), validating via [CubeValidator]. */
    fun export(): ContinuousScanExport {
        val handoff = exportHandoff()
        if (twistDetected) {
            return ContinuousScanExport.TwistDetected(twistFrame = twistFrame, handoff = handoff)
        }
        val validated = validateCompleteNet()
        if (validated != null && handoff.isComplete) {
            val homeState = validated.reoriented(Orientation.HOME)
            return ContinuousScanExport.Complete(
                state = homeState,
                facelets = homeState.toFacelets(),
                handoff = handoff,
            )
        }
        return ContinuousScanExport.Partial(handoff = handoff)
    }

    private fun validateCompleteNet(): dev.cubentia.domain.cube.CubeState? {
        if (globalRotIdx == null || twistDetected) return null
        val all = ArrayList<Color>(Facelets.SIZE)
        for (f in Face.entries) {
            val cells = net.getValue(f)
            for (i in 0 until 9) {
                val c = cells[i] ?: return null
                all.add(c)
            }
        }
        return (CubeValidator.validate(Facelets(all)) as? ValidationResult.Valid)?.state
    }

    private fun newFragment(): CubeFragment =
        CubeFragment(nextFragId++, robustRecomputeCounter, obsCap = if (spikeI402) Int.MAX_VALUE else MAX_OBS_PER_CELL)

    /**
     * Story 10.37 E9 (I1037): once centre evidence exists, a change of the applied torch turns the saved calibration off
     * until [reset] and revokes an anchor it made; a change before any evidence only records the new state.
     */
    private fun trackTorch(torchLit: Boolean) {
        val previous = lastTorchLit
        lastTorchLit = torchLit
        if (previous == null || previous == torchLit) return
        val evidence = master?.observedFaces?.isNotEmpty() == true || pending?.observedFaces?.isNotEmpty() == true
        if (!evidence) return
        calibrationOff = true
        revokeCalibrationAnchor()
    }

    /** Story 10.37 E9 (I1037): drops a calibration-made anchor with the net it built; built-in and six-centre anchors stay. */
    private fun revokeCalibrationAnchor() {
        if (!calibrationAnchored) return
        calibrationAnchored = false
        unreadValid = false
        globalRotIdx = null
        centerPrototypes = null
        net = emptyNet()
        slotSupport = HashMap()
        conflictedSlots = LinkedHashSet()
    }

    /** Area and angle filter of mapper.py plus parity E6 (GH #411): finite, convex, clockwise quads with finite samples only. */
    private fun filterPlausibleQuads(detections: List<QuadObservation>): List<QuadObservation> {
        if (detections.isEmpty()) return emptyList()
        val finite =
            detections.filter { det ->
                det.quad.isFinite() &&
                    ProjectiveGeometry.isConvexQuad(det.quad) &&
                    ProjectiveGeometry.signedArea2(det.quad.corners) > 0.0 &&
                    det.sharpness.isFinite() &&
                    det.cellRgbs.all { it.isFinite() } &&
                    det.cellQualities.all { it.isFinite() }
            }
        if (finite.isEmpty()) return emptyList()
        val areas = DoubleArray(finite.size) { ProjectiveGeometry.quadArea(finite[it].quad) }
        var maxA = 0.0
        var maxColorArea = 0.0
        for (i in areas.indices) {
            val area = areas[i]
            if (!area.isFinite()) continue
            maxA = max(maxA, area)
            if (!finite[i].trackingOnly) maxColorArea = max(maxColorArea, area)
        }
        val out = ArrayList<QuadObservation>(finite.size)
        for (i in finite.indices) {
            val a = areas[i]
            // Deliberate deviation I434 (GH #434 B4): 0.18 * maxA (vs mapper.py's 0.28 * maxA) keeps steeply foreshortened side faces.
            // Geometry-only detections cannot raise the minimum size for faces supplying color.
            val referenceArea = if (finite[i].trackingOnly) maxA else maxColorArea
            val minAreaFraction = if (spikeI434) SPIKE_MIN_AREA_FRACTION else MIN_AREA_FRACTION
            if (!a.isFinite() || a < 2800.0 || a < minAreaFraction * referenceArea) continue
            val (qAng, _) = ProjectiveGeometry.quadQuality(finite[i].quad)
            if (!qAng.isFinite() || qAng <= 0.0) continue
            out.add(finite[i])
        }
        return out
    }

    private data class TrackCandidate(
        val dist: Double,
        val detIndex: Int,
        val face: Face,
        val alignedQuad: Quad2D,
        val shift: Int,
    )

    private fun matchToTracked(
        frag: CubeFragment,
        detections: List<QuadObservation>,
        dtMs: Long?,
    ): Pair<MutableMap<Int, AssignedFace>, MutableList<Int>> {
        val matched = LinkedHashMap<Int, AssignedFace>()
        val usedFaces = HashSet<Face>()
        val candidates = ArrayList<TrackCandidate>()
        val centerCache = HashMap<Int, LabVec>()

        val awbScaleR = exp(-frag.logAwb[0])
        val awbScaleG = exp(-frag.logAwb[1])
        val awbScaleB = exp(-frag.logAwb[2])
        // GH #412 (I412): scale corner displacement tolerance with elapsed interval since frag.tracked was updated.
        val dispFrac =
            if (dtMs == null) {
                BASE_TRACK_DISP_FRAC
            } else {
                val elapsedMs = (frag.msSinceTrackedUpdate + dtMs).coerceAtMost(MAX_FRAME_INTERVAL_MS)
                val rateScale = (elapsedMs / NOMINAL_FRAME_INTERVAL_MS).coerceAtLeast(1.0)
                min(MAX_TRACK_DISP_FRAC, BASE_TRACK_DISP_FRAC * rateScale)
            }

        for (di in detections.indices) {
            val det = detections[di]
            for ((fname, tf) in frag.tracked) {
                val edgeLen = ProjectiveGeometry.quadQuality(tf.alignedQuad).second
                val maxDisp = dispFrac * edgeLen
                var bestShift = 0
                var bestD = 1e9
                for (shift in 0 until 4) {
                    val cand = ContinuousColorModel.rollQuad(det.quad, shift)
                    var dSum = 0.0
                    for (k in 0 until 4) {
                        dSum += ProjectiveGeometry.distance(cand.corners[k], tf.alignedQuad.corners[k])
                    }
                    val d = dSum / 4.0
                    if (d < bestD) {
                        bestD = d
                        bestShift = shift
                    }
                }
                if (bestD < maxDisp) {
                    val aligned = ContinuousColorModel.rollQuad(det.quad, bestShift)
                    val curQ = if (det.trackingOnly) 0.0 else det.cellQualities[4]
                    if (curQ > 0.20 && tf.quals[4] > 0.20) {
                        val curLab =
                            centerCache.getOrPut(di) { LabVec.from(ContinuousColorModel.shadingInvariantLab(det.cellRgbs[4])) }
                        val prevLab = LabVec.from(ContinuousColorModel.shadingInvariantLab(tf.rawRgbs[4]))
                        if (curLab.dist(prevLab) > 24.0) continue
                    }

                    val histC = if (curQ > 0.20) frag.faceRobustLab(fname, 4) else null
                    val confirmedCenter = histC?.takeIf { it.count >= 2 && it.qualitySum >= 0.40 }
                    // Wider searches can pull a plausible clutter quad into tracking when neither colour check runs.
                    if (bestD >= BASE_TRACK_DISP_FRAC * edgeLen && (curQ <= 0.20 || (tf.quals[4] <= 0.20 && confirmedCenter == null))) {
                        continue
                    }
                    if (confirmedCenter != null) {
                        val cRgb = det.cellRgbs[4]
                        val awbRgb =
                            RgbColor(
                                (cRgb.r * awbScaleR).coerceIn(0.0, 255.0),
                                (cRgb.g * awbScaleG).coerceIn(0.0, 255.0),
                                (cRgb.b * awbScaleB).coerceIn(0.0, 255.0),
                            )
                        val curAwbLab = LabVec.from(ContinuousColorModel.shadingInvariantLab(awbRgb))
                        if (curAwbLab.dist(confirmedCenter.lab) > 26.0) continue
                    }
                    candidates.add(TrackCandidate(bestD, di, fname, aligned, bestShift))
                }
            }
        }

        candidates.sortWith(compareBy({ detections[it.detIndex].trackingOnly }, { it.dist }))
        for (c in candidates) {
            if (c.detIndex in matched || c.face in usedFaces) continue
            matched[c.detIndex] = AssignedFace(c.face, c.alignedQuad, c.shift)
            usedFaces.add(c.face)
        }
        val unmatched = detections.indices.filterTo(ArrayList()) { it !in matched && !detections[it].trackingOnly }
        return matched to unmatched
    }

    private data class EdgeAttachment(
        val face: Face,
        val shift: Int,
        val error: Double,
    )

    private fun attachBySharedEdge(
        frag: CubeFragment,
        detections: List<QuadObservation>,
        assigned: MutableMap<Int, AssignedFace>,
        unmatched: List<Int>,
    ) {
        val remaining = unmatched.toMutableList()
        val centerCache = HashMap<Int, LabVec>()

        fun centerOf(di: Int): LabVec? {
            val obs = detections[di]
            if (obs.cellQualities[4] <= 0.25) return null
            return centerCache.getOrPut(di) { LabVec.from(ContinuousColorModel.shadingInvariantLab(obs.cellRgbs[4])) }
        }

        val assignedCenters = assigned.keys.mapNotNullTo(ArrayList()) { centerOf(it) }
        val confirmed = frag.confirmedFaces()
        val awbScaleR = exp(-frag.logAwb[0])
        val awbScaleG = exp(-frag.logAwb[1])
        val awbScaleB = exp(-frag.logAwb[2])

        var changed = true
        while (changed && remaining.isNotEmpty()) {
            changed = false
            val usedFaces = assigned.values.mapTo(HashSet()) { it.fragFace }
            for (i in remaining.indices) {
                val di = remaining[i]
                val detQ = detections[di].quad
                val predictions =
                    assigned.values.mapNotNull { af ->
                        val edge = ProjectiveGeometry.sharedEdgeMatch(af.alignedQuad, detQ) ?: return@mapNotNull null
                        val (fb, ebCanon) = ContinuousCubeGeometry.FACE_ADJACENCY.getValue(af.fragFace to edge.edgeA)
                        EdgeAttachment(fb, Math.floorMod(edge.edgeB - ebCanon, 4), edge.error)
                    }
                val best = predictions.minByOrNull { it.error } ?: continue
                val (fb, rotB) = best
                if (fb in usedFaces || predictions.any { it.face != fb || it.shift != rotB }) continue
                val cLab = centerOf(di)

                // Duplicate quad guard on the same frame
                if (cLab != null && assignedCenters.any { cLab.dist(it) < 11.0 }) {
                    continue
                }
                // Contradiction guard against already-confirmed center in this fragment (AWB-compensated: parity D4, GH #411;
                // mapper.py compares the raw centre Lab)
                // Kept (GH #411 D4): compensated centre against compensated history compares like with like under a strong cast.
                if (fb in confirmed && cLab != null) {
                    val hist = frag.faceRobustLab(fb, 4)
                    if (hist != null) {
                        val cRgb = detections[di].cellRgbs[4]
                        val awbRgb =
                            RgbColor(
                                (cRgb.r * awbScaleR).coerceIn(0.0, 255.0),
                                (cRgb.g * awbScaleG).coerceIn(0.0, 255.0),
                                (cRgb.b * awbScaleB).coerceIn(0.0, 255.0),
                            )
                        val guardLab = if (spikeD4) cLab else LabVec.from(ContinuousColorModel.shadingInvariantLab(awbRgb))
                        if (guardLab.dist(hist.lab) > 26.0) continue
                    }
                }

                val qb = ContinuousColorModel.rollQuad(detQ, rotB)
                assigned[di] = AssignedFace(fb, qb, rotB)
                if (cLab != null) assignedCenters.add(cLab)
                remaining.removeAt(i)
                changed = true
                break
            }
        }
    }

    private data class SampledFace(
        val alignedQuad: Quad2D,
        val rgbs: List<RgbColor>,
        val quals: List<Double>,
        val trackingOnly: Boolean = false,
    )

    private fun updateFragmentObservations(
        frag: CubeFragment,
        frameIndex: Int,
        detections: List<QuadObservation>,
        assigned: Map<Int, AssignedFace>,
        dtMs: Long?,
    ): Boolean {
        var anyGlare = false
        val sampled = LinkedHashMap<Face, SampledFace>()
        for ((di, af) in assigned) {
            val obs = detections[di]
            anyGlare = anyGlare || (!obs.trackingOnly && obs.hasGlare)
            val rgbs = ContinuousColorModel.rotateGridCcw(obs.cellRgbs, af.shift)
            val quals =
                ContinuousColorModel.rotateGridCcw(obs.cellQualities, af.shift).map {
                    if (it <= 0.0) 0.0 else it.coerceAtLeast(0.01)
                }
            sampled[af.fragFace] = SampledFace(af.alignedQuad, rgbs, quals, obs.trackingOnly)
        }

        // 1. Incremental zero-mean bounded log-RGB chromaticity AWB drift
        val chromaR = ArrayList<Double>()
        val chromaG = ArrayList<Double>()
        val chromaB = ArrayList<Double>()
        val colorSamples = sampled.filterValues { !it.trackingOnly }
        for ((fname, sf) in colorSamples) {
            val prev = frag.tracked[fname] ?: continue
            val dR = ArrayList<Double>(9)
            val dG = ArrayList<Double>(9)
            val dB = ArrayList<Double>(9)
            for (ci in 0 until 9) {
                if (sf.quals[ci] > 0.50 && prev.quals[ci] > 0.50) {
                    val c = sf.rgbs[ci]
                    val p = prev.rawRgbs[ci]
                    val dr = ln(c.r.coerceIn(4.0, 255.0)) - ln(p.r.coerceIn(4.0, 255.0))
                    val dg = ln(c.g.coerceIn(4.0, 255.0)) - ln(p.g.coerceIn(4.0, 255.0))
                    val db = ln(c.b.coerceIn(4.0, 255.0)) - ln(p.b.coerceIn(4.0, 255.0))
                    val mean = (dr + dg + db) / 3.0
                    dR.add(dr - mean)
                    dG.add(dg - mean)
                    dB.add(db - mean)
                }
            }
            if (dR.size >= 5) {
                chromaR.add(medianOf(dR.toDoubleArray()))
                chromaG.add(medianOf(dG.toDoubleArray()))
                chromaB.add(medianOf(dB.toDoubleArray()))
            }
        }
        val nextLogAwb = frag.logAwb.copyOf()
        if (chromaR.isNotEmpty()) {
            val stepR = medianOf(chromaR.toDoubleArray()).coerceIn(-0.025, 0.025)
            val stepG = medianOf(chromaG.toDoubleArray()).coerceIn(-0.025, 0.025)
            val stepB = medianOf(chromaB.toDoubleArray()).coerceIn(-0.025, 0.025)
            nextLogAwb[0] += stepR
            nextLogAwb[1] += stepG
            nextLogAwb[2] += stepB
            normalizeLogAwbInPlace(nextLogAwb, clipPerChannel = spikeD2)
        }

        fun compensatedObservations(logAwb: DoubleArray): Map<Face, Triple<List<RgbColor>, List<LabVec>, List<Double>>> {
            val awbScaleR = exp(-logAwb[0])
            val awbScaleG = exp(-logAwb[1])
            val awbScaleB = exp(-logAwb[2])
            return colorSamples.mapValues { (_, sf) ->
                val rgbsAwb =
                    sf.rgbs.map { raw ->
                        RgbColor(
                            (raw.r * awbScaleR).coerceIn(0.0, 255.0),
                            (raw.g * awbScaleG).coerceIn(0.0, 255.0),
                            (raw.b * awbScaleB).coerceIn(0.0, 255.0),
                        )
                    }
                val labs = rgbsAwb.map { LabVec.from(ContinuousColorModel.shadingInvariantLab(it)) }
                Triple(rgbsAwb, labs, sf.quals)
            }
        }

        // 2. Nonrigid layer-twist check across ALL visible faces BEFORE mutating AWB or appending observations
        val pendingObs = compensatedObservations(nextLogAwb)
        // Parity D1 (GH #411): line-twisted faces skip this frame's observations and withhold its AWB step (see below).
        // Kept (GH #411 D1): a line-twisted face adds no samples, so a twist seen soon after the face is first observed is still detected.
        val lineTwistedFaces = HashSet<Face>()
        val withheldCells = HashMap<Face, Set<Int>>()
        // Issue #401 (parity I401): a real layer turn rotates the entire ring of four faces around the adjacent turn
        // face. Confirm structurally when an observed ring-neighbour edge matches; reject when all three ring-neighbour
        // edges are observed with no match or when a currently visible ring-neighbour's corresponding edge did not turn;
        // fall back to the sticker-colour check only when structural evidence is inconclusive.
        val stickerPrototypes by lazy(LazyThreadSafetyMode.NONE) { twistStickerPrototypes(frag) }
        for ((fname, sf) in colorSamples) {
            val labs = pendingObs.getValue(fname).second

            val centerHist = frag.faceRobustLab(fname, 4)
            if (
                frag === master &&
                !anyGlare &&
                centerHist != null &&
                centerHist.count >= 5 &&
                sf.quals[4] > 0.55
            ) {
                val centerDe = labs[4].dist(centerHist.lab)
                if (centerDe < 12.0) {
                    val rawFlippedCells = HashSet<Int>()
                    var stableCells = 0
                    val faceBrights =
                        DoubleArray(9) { k ->
                            (sf.rgbs[k].r + sf.rgbs[k].g + sf.rgbs[k].b) / 3.0
                        }
                    val clippedFace = sf.quals.any { it == 0.0 }
                    val visibleBrights =
                        if (clippedFace) {
                            faceBrights.filterIndexed { ci, _ -> sf.quals[ci] > 0.0 }.toDoubleArray()
                        } else {
                            faceBrights
                        }
                    val faceMedBright = medianOf(visibleBrights)
                    val cellHists = arrayOfNulls<RobustLab>(9)
                    for (ci in 0 until 9) {
                        if (ci == 4 || sf.quals[ci] < 0.60) continue
                        val h = frag.faceRobustLab(fname, ci)
                        cellHists[ci] = h
                        if (h != null && h.count >= 5 && h.qualitySum >= 2.2) {
                            val deAll = labs[ci].dist(h.lab)
                            if (deAll < 14.0) {
                                stableCells++
                            } else if (deAll > 33.0) {
                                val chromaCur = hypot(labs[ci].a, labs[ci].b)
                                val chromaHist = hypot(h.lab.a, h.lab.b)
                                val rawBright = faceBrights[ci]
                                val isGlareWashout =
                                    (chromaCur < chromaHist - 10.0) && (rawBright > faceMedBright + 18.0)
                                if (!isGlareWashout) {
                                    rawFlippedCells.add(ci)
                                }
                            }
                        }
                    }
                    val matchedEdge =
                        if (rawFlippedCells.size >= 2 && (stableCells >= 4 || (stableCells == 3 && clippedFace))) {
                            (0 until 4).firstOrNull { e ->
                                val line = OUTER_LINE_BY_EDGE[e]
                                rawFlippedCells.all { it == line[0] || it == line[1] || it == line[2] }
                            }
                        } else {
                            null
                        }
                    // A clipped face can lack the fourth stable cell required to detect a turn.
                    // Withhold only the contradictory line cells and continue recording the others.
                    if (matchedEdge != null && stableCells == 3) {
                        withheldCells[fname] = rawFlippedCells
                    }
                    val lineTwist =
                        if (spikeI401 && matchedEdge != null && stableCells >= 4) {
                            true
                        } else if (matchedEdge != null && stableCells >= 4) {
                            // Kept (GH #411 I401): structural ring-neighbour check first, colour fallback otherwise.
                            var allSourcesObserved = true
                            var anyMatchedSource = false
                            var visibleNeighbourUnchanged = false
                            for (src in OUTER_LINE_RING_SOURCES[fname.ordinal][matchedEdge]) {
                                var flippedHaveHist = true
                                var allHighQMatch = true
                                for (k in 0 until 3) {
                                    val ci = src.lineCells[k]
                                    val sh = frag.faceRobustLab(src.srcFace, src.srcCells[k])
                                    val hasHist = sh != null && sh.count >= 2 && sh.qualitySum >= 0.40
                                    if (ci in rawFlippedCells && !hasHist) {
                                        flippedHaveHist = false
                                        break
                                    }
                                    if (hasHist && sf.quals[ci] >= 0.60 && labs[ci].dist(sh.lab) >= STRUCTURAL_MATCH_MAX_DE) {
                                        allHighQMatch = false
                                    }
                                }
                                if (flippedHaveHist) {
                                    if (allHighQMatch) {
                                        anyMatchedSource = true
                                    }
                                } else {
                                    allSourcesObserved = false
                                }
                                // If this ring-neighbour is visible on the same frame and its corresponding edge is
                                // still completely unchanged against its own history, the ring did not turn.
                                val nbrObs = pendingObs[src.srcFace]
                                if (nbrObs != null) {
                                    val nbrLabs = nbrObs.second
                                    val nbrQuals = nbrObs.third
                                    var checkedCells = 0
                                    var allStable = true
                                    for (k in 0 until 3) {
                                        val nci = src.srcCells[k]
                                        if (nbrQuals[nci] < 0.60) continue
                                        val nh = frag.faceRobustLab(src.srcFace, nci)
                                        if (nh != null && nh.count >= 5 && nh.qualitySum >= 2.2) {
                                            checkedCells++
                                            if (nbrLabs[nci].dist(nh.lab) >= 14.0) {
                                                allStable = false
                                                break
                                            }
                                        }
                                    }
                                    if (checkedCells >= 2 && allStable) {
                                        visibleNeighbourUnchanged = true
                                    }
                                }
                            }
                            if (visibleNeighbourUnchanged) {
                                false
                            } else if (anyMatchedSource) {
                                true
                            } else if (allSourcesObserved) {
                                false
                            } else {
                                rawFlippedCells.count { ci ->
                                    val h = cellHists[ci]
                                    h != null &&
                                        isStickerColour(labs[ci], stickerPrototypes) &&
                                        isStickerColour(h.lab, stickerPrototypes)
                                } >= 2
                            }
                        } else {
                            false
                        }
                    if (lineTwist) {
                        lineTwistedFaces.add(fname)
                        frag.twistStreak[fname.ordinal]++
                        if (dtMs != null) {
                            frag.twistStreakMs[fname.ordinal] +=
                                if (dtMs >= SINGLE_FRAME_LOSS_MS) FALLBACK_FRAME_INTERVAL_MS else dtMs
                        }
                        val twistReached =
                            if (dtMs == null) {
                                frag.twistStreak[fname.ordinal] >= 5
                            } else {
                                frag.twistStreak[fname.ordinal] >= MIN_TWIST_STREAK_FRAMES &&
                                    frag.twistStreakMs[fname.ordinal] >= TWIST_STREAK_MS
                            }
                        if (twistReached) {
                            twistDetected = true
                            if (twistFrame == null) twistFrame = frameIndex
                        }
                    } else {
                        frag.twistStreak[fname.ordinal] = 0
                        frag.twistStreakMs[fname.ordinal] = 0L
                    }
                }
            }
        }

        if (dtMs != null && frag === master) frag.clearTimedTwistStreaks(lineTwistedFaces)

        // Parity D1 / E1 (GH #411): mapper.py applies the AWB step, records line-twisted faces and updates the trackers here
        // whatever the twist state.
        if (!twistDetected) {
            if ((spikeD1 || lineTwistedFaces.isEmpty()) && withheldCells.isEmpty()) {
                nextLogAwb.copyInto(frag.logAwb)
            }
            // Withheld colors may have skewed the proposed AWB step. Record the remaining cells with the last trusted AWB.
            val recordedObs = if (withheldCells.isEmpty()) pendingObs else compensatedObservations(frag.logAwb)
            for ((fname, triple) in recordedObs) {
                if (!spikeD1 && fname in lineTwistedFaces) continue
                val (rgbsAwb, labs, quals) = triple
                val withheld = withheldCells[fname]
                for (ci in 0 until 9) {
                    if (quals[ci] == 0.0 || withheld?.contains(ci) == true) continue
                    frag.addObs(
                        fname,
                        ci,
                        CellObs(
                            frameIndex = frameIndex,
                            rgbAwb = rgbsAwb[ci],
                            lab = labs[ci],
                            quality = quals[ci],
                        ),
                    )
                }
                frag.observedFaces.add(fname)
            }
            val newTracked = LinkedHashMap<Face, TrackedFace>()
            for ((fname, sf) in sampled) {
                if (sf.trackingOnly) {
                    val previous = frag.tracked[fname]
                    if (previous != null) newTracked[fname] = previous.copy(alignedQuad = sf.alignedQuad)
                    continue
                }
                val withheld = withheldCells[fname]
                // A withheld color cannot serve as the next frame's white-balance reference.
                val quals = if (withheld == null) sf.quals else sf.quals.mapIndexed { ci, q -> if (ci in withheld) 0.0 else q }
                newTracked[fname] = TrackedFace(fname, sf.alignedQuad, sf.rgbs, quals)
            }
            frag.tracked = newTracked
            frag.msSinceTrackedUpdate = 0L
            frag.frameCount++
        }
        return anyGlare
    }

    /**
     * Sticker colours for the colour fallback of the layer-twist guard (issue #401), used only when structural
     * ring-neighbour evidence is inconclusive (`!visibleNeighbourUnchanged && !anyMatchedSource && !allSourcesObserved`).
     * Returns null when the colour fallback cannot judge: before global anchoring, a strict majority of observed centres
     * off every reference colour (a pastel or off-palette cube) switches the colour fallback off while a single
     * finger-occluded, logo, or drifted centre on a standard cube keeps it on (and is excluded from the returned
     * prototypes so skin on a centre cannot match itself). Parity id I401 (GH #411).
     */
    private fun twistStickerPrototypes(frag: CubeFragment): List<LabVec>? {
        val ref = ContinuousColorModel.REF_CENTER_LAB.values.map { LabVec.from(it) }
        // Story 10.37 E9 (I1037, PO 2026-11-27): a calibration-made anchor is ignored; the guard behaves as before anchoring.
        val anchored = centerPrototypes.takeIf { !calibrationAnchored }
        if (globalRotIdx != null && anchored != null && anchored.size == 6) return anchored.values.toList() + ref
        val observed = ArrayList<LabVec>(6)
        for (f in frag.observedFaces) {
            val r = frag.faceRobustLab(f, 4)
            if (r != null && r.qualitySum >= 0.40) observed.add(r.lab)
        }
        // Anchored on fewer than six centres: the guard stays on after anchoring, whatever the palette.
        if (globalRotIdx != null && anchored != null) return anchored.values.toList() + observed + ref
        if (observed.isNotEmpty() && observed.count { !isStickerColour(it, ref) } * 2 > observed.size) return null
        return observed.filter { isStickerColour(it, ref) } + ref
    }

    private data class MergeRotScore(
        val meanErr: Double,
        val overlapFaces: Int,
        val rotIdx: Int,
        val shift: LabVec,
        val maxCenterErr: Double,
        val severeMismatches: Int,
    )

    /**
     * Aligns and merges [pending] into [master] over the 24 SO(3) rotations with symmetry and outlier guards. Parity D3
     * (GH #411): merged observations' `rgbAwb` are rescaled by master's AWB scale and pending's log-AWB is added into
     * master's; mapper.py does neither.
     */
    private fun tryMergePending(frameIndex: Int) {
        val m = master ?: return
        val p = pending ?: return
        val pConf = p.confirmedFaces()
        val mConf = m.confirmedFaces()
        if (pConf.isEmpty()) return

        // Story 10.37 E9 (I1037): a calibration-made anchor counts as unanchored for both promotion rules.
        val unanchored = globalRotIdx == null || calibrationAnchored
        if (unanchored && mConf.size < 3 && pConf.size > mConf.size) {
            promotePendingToMaster(p)
            return
        }

        val pSlots = LinkedHashMap<FaceSlot, Pair<LabVec, Double>>()
        for (f in pConf) {
            for (i in 0 until 9) {
                val r = p.faceRobustLab(f, i)
                if (r != null && r.qualitySum >= 0.35) {
                    pSlots[FaceSlot(f, i)] = r.lab to r.qualitySum
                }
            }
        }
        val mSlots = LinkedHashMap<FaceSlot, Pair<LabVec, Double>>()
        for (f in mConf) {
            for (i in 0 until 9) {
                val r = m.faceRobustLab(f, i)
                if (r != null && r.qualitySum >= 0.35) {
                    mSlots[FaceSlot(f, i)] = r.lab to r.qualitySum
                }
            }
        }
        if (pSlots.isEmpty() || mSlots.isEmpty()) return

        val rotScores = ArrayList<MergeRotScore>(ContinuousCubeGeometry.SO3_COUNT)
        for (rotIdx in 0 until ContinuousCubeGeometry.SO3_COUNT) {
            val pairsP = ArrayList<LabVec>()
            val pairsM = ArrayList<LabVec>()
            val weights = ArrayList<Double>()
            val isCenter = ArrayList<Boolean>()
            val overlapFaces = HashSet<Face>()

            for ((pSlot, pVal) in pSlots) {
                val mSlot = ContinuousCubeGeometry.rotateSlot(pSlot.face, pSlot.cellIndex, rotIdx)
                val mVal = mSlots[mSlot] ?: continue
                pairsP.add(pVal.first)
                pairsM.add(mVal.first)
                weights.add(min(pVal.second, mVal.second) * if (pSlot.cellIndex == 4) 2.5 else 1.0)
                isCenter.add(pSlot.cellIndex == 4)
                overlapFaces.add(mSlot.face)
            }
            if (overlapFaces.isEmpty()) continue

            val count = pairsP.size
            val diffL = DoubleArray(count) { pairsM[it].l - pairsP[it].l }
            val diffA = DoubleArray(count) { pairsM[it].a - pairsP[it].a }
            val diffB = DoubleArray(count) { pairsM[it].b - pairsP[it].b }
            val shift =
                LabVec(
                    medianOf(diffL).coerceIn(-12.0, 12.0),
                    medianOf(diffA).coerceIn(-14.0, 14.0),
                    medianOf(diffB).coerceIn(-14.0, 14.0),
                )

            var errWeightSum = 0.0
            var weightSum = 0.0
            var maxCenterErr = 0.0
            var severeMismatches = 0
            for (i in 0 until count) {
                val e = (pairsP[i] + shift).dist(pairsM[i])
                val w = weights[i]
                errWeightSum += e * w
                weightSum += w
                if (isCenter[i]) {
                    if (e > maxCenterErr) maxCenterErr = e
                } else if (w >= 0.8 && e > 35.0) {
                    severeMismatches++
                }
            }
            val meanErr = errWeightSum / max(1e-6, weightSum)
            rotScores.add(MergeRotScore(meanErr, overlapFaces.size, rotIdx, shift, maxCenterErr, severeMismatches))
        }

        if (rotScores.isEmpty()) return
        rotScores.sortBy { it.meanErr }
        val best = rotScores[0]
        val secondErr = if (rotScores.size > 1) rotScores[1].meanErr else 999.0
        val margin = secondErr - best.meanErr
        val maxAllowedErr = if (best.overlapFaces == 1) 14.5 else 16.5

        val canMerge =
            !(
                (pConf.size < 2 && margin < 12.0) ||
                    best.meanErr > maxAllowedErr ||
                    margin < 6.0 ||
                    best.maxCenterErr > 26.0 ||
                    best.severeMismatches >= 2
            )
        if (!canMerge) {
            if (
                (mConf.size < 6 && pConf.size == 6) ||
                (unanchored && mConf.size < 5 && pConf.size >= mConf.size + 2)
            ) {
                promotePendingToMaster(p)
                reappearanceMergeCountInternal.add(frameIndex)
            }
            return
        }

        // Kept (GH #411 D3): adding pending's log-AWB keeps the cast that drifted while pending was alive (mapper.py loses it).
        val mergeAwbScaleR = if (spikeD3) 1.0 else exp(-m.logAwb[0])
        val mergeAwbScaleG = if (spikeD3) 1.0 else exp(-m.logAwb[1])
        val mergeAwbScaleB = if (spikeD3) 1.0 else exp(-m.logAwb[2])
        val mergeFaces = HashSet<Face>(pConf)
        for (pf in p.tracked.keys) {
            if (p.obsList(pf, 4).size >= 2) mergeFaces.add(pf)
        }
        for (pf in mergeFaces) {
            for (pi in 0 until 9) {
                val obsList = p.obsList(pf, pi)
                if (obsList.isEmpty()) continue
                val mSlot = ContinuousCubeGeometry.rotateSlot(pf, pi, best.rotIdx)
                for (o in obsList) {
                    val alignedRgbAwb =
                        RgbColor(
                            (o.rgbAwb.r * mergeAwbScaleR).coerceIn(0.0, 255.0),
                            (o.rgbAwb.g * mergeAwbScaleG).coerceIn(0.0, 255.0),
                            (o.rgbAwb.b * mergeAwbScaleB).coerceIn(0.0, 255.0),
                        )
                    m.addObs(mSlot.face, mSlot.cellIndex, CellObs(o.frameIndex, alignedRgbAwb, o.lab + best.shift, o.quality))
                }
                m.observedFaces.add(mSlot.face)
            }
        }
        if (!spikeD3) {
            for (c in 0 until 3) {
                m.logAwb[c] += p.logAwb[c]
            }
            normalizeLogAwbInPlace(m.logAwb, clipPerChannel = spikeD2)
        }

        val newTracked = LinkedHashMap<Face, TrackedFace>()
        for ((pf, tf) in p.tracked) {
            val mf = ContinuousCubeGeometry.rotateFace(pf, best.rotIdx)
            val mTlIdx = ContinuousCubeGeometry.rotateSlot(pf, 0, best.rotIdx).cellIndex
            val cwRot = CORNER_ORDER.indexOf(mTlIdx)
            val alignedM = ContinuousColorModel.rollQuad(tf.alignedQuad, -cwRot)
            newTracked[mf] =
                TrackedFace(
                    fragFace = mf,
                    alignedQuad = alignedM,
                    rawRgbs = ContinuousColorModel.rotateGridCw(tf.rawRgbs, cwRot),
                    quals = ContinuousColorModel.rotateGridCw(tf.quals, cwRot),
                )
        }
        m.tracked = newTracked
        m.msSinceTrackedUpdate = p.msSinceTrackedUpdate
        pending = null
        pendingMissStreak = 0
        pendingMissStreakMs = 0L
        masterMissStreak = 0
        masterMissStreakMs = 0L
        reappearanceMergeCountInternal.add(frameIndex)
    }

    /** Parity E7 (GH #411): also clears the net, support, conflicts and prototypes, which mapper.py keeps. */
    private fun promotePendingToMaster(p: CubeFragment) {
        unreadValid = false
        master = p
        pending = null
        globalRotIdx = null
        centerPrototypes = null
        net = emptyNet()
        slotSupport.clear()
        conflictedSlots.clear()
        pendingMissStreak = 0
        pendingMissStreakMs = 0L
        masterMissStreak = 0
        masterMissStreakMs = 0L
        // Story 10.37 E9 (I1037): a new master fragment; the calibration may anchor it (unless turned off by the torch).
        calibrationAnchored = false
        calibrationBarred = false
    }

    private data class ReadyCell(
        val face: Face,
        val cellIndex: Int,
        val qualitySum: Double,
        val dists: DoubleArray,
    )

    private fun solveGlobalColorsAndNet(
        savedCalibration: CalibrationCenters? = null,
        torchLit: Boolean = false,
    ) {
        // GH #405: every early return below leaves the diagnostics empty; they are valid only once the colour solve runs.
        unreadValid = false
        val m = master ?: return
        if (twistDetected) return
        // Story 10.37 E9 (I1037): a calibration anchor is never latched; it holds only while this frame still passes.
        revokeCalibrationAnchor()

        val centerLabs = LinkedHashMap<Face, LabVec>()
        for (f in m.observedFaces) {
            val r = m.faceRobustLab(f, 4)
            if (r != null && r.qualitySum >= 0.40) {
                centerLabs[f] = r.lab
            }
        }
        if (centerLabs.size < 2) return

        val refLabs = Color.entries.associateWith { LabVec.from(ContinuousColorModel.REF_CENTER_LAB.getValue(it)) }

        if (centerLabs.size == 6) {
            val obsVals = centerLabs.values.toList()
            val refVals = refLabs.values.toList()
            val obsMean = meanLab(obsVals)
            val refMean = meanLab(refVals)
            val obsStd = stdLab(obsVals, obsMean, floor = 6.0)
            val refStd = stdLab(refVals, refMean, floor = 1e-9)

            val normCenters =
                centerLabs.mapValues { (_, lab) ->
                    LabVec(
                        (lab.l - obsMean.l) / obsStd.l,
                        (lab.a - obsMean.a) / obsStd.a,
                        (lab.b - obsMean.b) / obsStd.b,
                    )
                }
            val normRefs =
                refLabs.mapValues { (_, lab) ->
                    LabVec(
                        (lab.l - refMean.l) / refStd.l,
                        (lab.a - refMean.a) / refStd.a,
                        (lab.b - refMean.b) / refStd.b,
                    )
                }

            var bestCost = Double.POSITIVE_INFINITY
            var secondCost = Double.POSITIVE_INFINITY
            var bestRot = 0
            for (rotIdx in 0 until ContinuousCubeGeometry.SO3_COUNT) {
                var cost = 0.0
                for ((mf, nLab) in normCenters) {
                    val cf = ContinuousCubeGeometry.rotateFace(mf, rotIdx)
                    val cc = Color.home(cf)
                    cost += nLab.dist(normRefs.getValue(cc))
                }
                if (cost < bestCost) {
                    secondCost = bestCost
                    bestCost = cost
                    bestRot = rotIdx
                } else if (cost < secondCost) {
                    secondCost = cost
                }
            }
            if (secondCost - bestCost >= 0.35) {
                globalRotIdx = bestRot
            } else {
                // Story 10.37 E9 (I1037): six centres are the authority. An ambiguous six-centre solve drops a calibration
                // anchor (already revoked above) and bars the calibration from this master fragment, even if a centre
                // later drops out. Without a saved calibration the flag is never read.
                calibrationBarred = true
            }
        } else if (globalRotIdx == null && centerLabs.size >= 3) {
            var bestCost = Double.POSITIVE_INFINITY
            var secondCost = Double.POSITIVE_INFINITY
            var bestRot = 0
            val denom = centerLabs.size.toDouble()
            for (rotIdx in 0 until ContinuousCubeGeometry.SO3_COUNT) {
                var cost = 0.0
                for ((mf, lab) in centerLabs) {
                    val cf = ContinuousCubeGeometry.rotateFace(mf, rotIdx)
                    val cc = Color.home(cf)
                    cost += lab.dist(refLabs.getValue(cc))
                }
                val avgCost = cost / denom
                if (avgCost < bestCost) {
                    secondCost = bestCost
                    bestCost = avgCost
                    bestRot = rotIdx
                } else if (avgCost < secondCost) {
                    secondCost = avgCost
                }
            }
            if (bestCost < 20.0 && (secondCost - bestCost) >= 8.0) {
                globalRotIdx = bestRot
            } else if (savedCalibration != null && !calibrationOff && !calibrationBarred) {
                // Story 10.37 E9 (I1037): the built-in anchor failed; the saved calibration may anchor this frame only.
                val centres = m.observedFaces.associateWith { f -> m.faceRobustLab(f, 4, includeStandardLab = true)?.standardLab }
                val rot = SavedCalibrationAnchor.orientation(centres, savedCalibration, torchLit)
                if (rot != null) {
                    globalRotIdx = rot
                    calibrationAnchored = true
                }
            }
        }

        val rot = globalRotIdx ?: return

        val protos = LinkedHashMap<Color, LabVec>()
        for ((mf, lab) in centerLabs) {
            val cf = ContinuousCubeGeometry.rotateFace(mf, rot)
            protos[Color.home(cf)] = lab
        }
        centerPrototypes = protos

        val newNet = emptyNet()
        val newSupport = HashMap<FaceSlot, Double>()

        for (mf in centerLabs.keys) {
            val cf = ContinuousCubeGeometry.rotateFace(mf, rot)
            newNet.getValue(cf)[4] = Color.home(cf)
            newSupport[FaceSlot(cf, 4)] = 1e6
        }

        if (protos.size == 6) {
            val protoColors = Color.entries
            val protoLabs = protoColors.map { protos.getValue(it).toDomainLab() }
            val whiteProto = protos.getValue(Color.WHITE)
            val readyCells = ArrayList<ReadyCell>(48)
            unreadKind.fill(UNREAD_NOT_OBSERVED)
            unreadValid = true

            for (mf in m.observedFaces) {
                for (mi in 0 until 9) {
                    if (mi == 4) continue
                    val r = m.faceRobustLab(mf, mi) ?: continue
                    val slot = ContinuousCubeGeometry.rotateSlot(mf, mi, rot)
                    if (r.qualitySum < UnreadSlot.MIN_READY_QUALITY_SUM || r.count < UnreadSlot.MIN_READY_COUNT) {
                        val si = slotIndex(slot.face, slot.cellIndex)
                        unreadKind[si] = UNREAD_NOT_READY
                        unreadA[si] = r.qualitySum
                        unreadCount[si] = r.count
                        continue
                    }
                    val cellLab = r.lab.toDomainLab()
                    val dists =
                        DoubleArray(6) { k ->
                            ContinuousColorModel.hueDistance(
                                lab = cellLab,
                                proto = protoLabs[k],
                                whiteA = whiteProto.a,
                                whiteB = whiteProto.b,
                                isWhiteProto = protoColors[k] == Color.WHITE,
                                spikeLowChromaCutoff = spikeI432,
                            )
                        }
                    readyCells.add(ReadyCell(slot.face, slot.cellIndex, r.qualitySum, dists))
                }
            }

            // Deliberate deviation I405 (GH #405): the balanced solve runs from 40 ready cells; mapper.py needs all 48.
            val minBalancedCells = if (spikeI405) SPIKE_MIN_BALANCED_CELLS else MIN_BALANCED_CELLS
            if (readyCells.size >= minBalancedCells) {
                val costMat =
                    Array(readyCells.size) { i ->
                        val d = readyCells[i].dists
                        DoubleArray(6) { k -> d[k] * d[k] }
                    }
                val balAssign = ContinuousColorModel.solveBalanced8PerColor(costMat, cap = 8)
                for (i in readyCells.indices) {
                    val rc = readyCells[i]
                    val chosen = balAssign[i]
                    val chosenD = rc.dists[chosen]
                    var otherD = Double.POSITIVE_INFINITY
                    for (k in 0 until 6) {
                        if (k != chosen && rc.dists[k] < otherD) otherD = rc.dists[k]
                    }
                    val margin = otherD - chosenD
                    val si = slotIndex(rc.face, rc.cellIndex)
                    if (chosenD < UnreadSlot.MAX_BALANCED_DISTANCE) {
                        newNet.getValue(rc.face)[rc.cellIndex] = protoColors[chosen]
                        newSupport[FaceSlot(rc.face, rc.cellIndex)] = rc.qualitySum * (1.0 + 0.1 * max(0.0, margin))
                        unreadKind[si] = UNREAD_READ
                    } else {
                        unreadKind[si] = UNREAD_ABOVE_DISTANCE
                        unreadA[si] = chosenD
                    }
                }
            } else {
                for (rc in readyCells) {
                    var bestIdx = 0
                    var bestD = Double.POSITIVE_INFINITY
                    var secondD = Double.POSITIVE_INFINITY
                    for (k in 0 until 6) {
                        val d = rc.dists[k]
                        if (d < bestD) {
                            secondD = bestD
                            bestD = d
                            bestIdx = k
                        } else if (d < secondD) {
                            secondD = d
                        }
                    }
                    val margin = secondD - bestD
                    val si = slotIndex(rc.face, rc.cellIndex)
                    if (bestD < UnreadSlot.MAX_PER_CELL_DISTANCE && margin >= UnreadSlot.MIN_PER_CELL_MARGIN) {
                        newNet.getValue(rc.face)[rc.cellIndex] = protoColors[bestIdx]
                        newSupport[FaceSlot(rc.face, rc.cellIndex)] = rc.qualitySum * (1.0 + 0.1 * margin)
                        unreadKind[si] = UNREAD_READ
                    } else {
                        unreadKind[si] = UNREAD_BELOW_MARGIN
                        unreadA[si] = bestD
                        unreadB[si] = margin
                    }
                }
            }
        }

        // Immediate local physical invariants + evidence-weighted conflict reopening (up to 12 passes)
        val conflicted = LinkedHashSet<FaceSlot>()
        for (pass in 0 until 12) {
            val netView = Face.entries.associateWith { f -> newNet.getValue(f).toList() }
            val viols = ContinuousCubeGeometry.checkLocalInvariants(netView)
            if (viols.isEmpty()) break
            var reopenedAny = false
            for (v in viols) {
                val candSlots = v.slots.filter { s -> s.cellIndex != 4 && newNet.getValue(s.face)[s.cellIndex] != null }
                if (candSlots.isEmpty()) continue
                val weakest = candSlots.minBy { s -> newSupport[s] ?: 0.0 }
                newNet.getValue(weakest.face)[weakest.cellIndex] = null
                conflicted.add(weakest)
                reopenedAny = true
                break
            }
            if (!reopenedAny) break
        }

        net = newNet
        slotSupport = newSupport
        conflictedSlots = conflicted
    }

    /**
     * GH #405 (debug diagnostics): why each non-centre canonical slot holds no colour after the latest colour solve,
     * sorted by slot. Empty while the solve has not run with an anchored global rotation and all six centre prototypes
     * (or a layer twist is detected). A slot reopened by the local-invariant loop is [UnreadSlot.Reopened]; read slots
     * and centres are never listed. Builds objects only when called; the solve itself fills primitive arrays.
     */
    fun unreadSlots(): List<UnreadSlot> {
        if (!unreadValid || twistDetected || globalRotIdx == null) return emptyList()
        val out = ArrayList<UnreadSlot>()
        for (f in Face.entries) {
            val cells = net.getValue(f)
            for (ci in 0 until 9) {
                if (ci == 4) continue
                val slot = FaceSlot(f, ci)
                if (slot in conflictedSlots) {
                    out.add(UnreadSlot.Reopened(slot))
                    continue
                }
                if (cells[ci] != null) continue
                val si = slotIndex(f, ci)
                when (unreadKind[si]) {
                    UNREAD_NOT_OBSERVED -> out.add(UnreadSlot.NotObserved(slot))
                    UNREAD_NOT_READY -> out.add(UnreadSlot.NotReady(slot, unreadA[si], unreadCount[si]))
                    UNREAD_BELOW_MARGIN -> out.add(UnreadSlot.BelowMargin(slot, unreadA[si], unreadB[si]))
                    UNREAD_ABOVE_DISTANCE -> out.add(UnreadSlot.AboveDistance(slot, unreadA[si]))
                    else -> Unit
                }
            }
        }
        return out
    }

    /**
     * The guidance cue. Parity (GH #411): E2 (AllVerified first, validated), E3 (confirmed-face side count), E8 (URFDLB
     * conflict order) differ from mapper.py's `_compute_cue`.
     */
    private fun computeCue(
        anyGlare: Boolean,
        trackedNow: List<TrackedQuadOverlay>,
    ): ContinuousScanCue {
        if (twistDetected) return ContinuousScanCue.LayerTwistDetected
        val committed = Face.entries.sumOf { f -> net.getValue(f).count { it != null } }
        if (committed == Facelets.SIZE && conflictedSlots.isEmpty() && validateCompleteNet() != null) {
            return ContinuousScanCue.AllVerified
        }
        if (trackedNow.isEmpty()) return ContinuousScanCue.BringIntoView
        val curPending = pending
        if (curPending != null) {
            return if (curPending.observedFaces.size < 2) {
                ContinuousScanCue.TiltAdjacent
            } else {
                ContinuousScanCue.KeepTurningRealign
            }
        }
        val curMaster = master
        val confirmedCount = (if (spikeE3) curMaster?.observedFaces?.size else curMaster?.confirmedFaces()?.size) ?: 0
        if (curMaster == null || confirmedCount < Face.entries.size) {
            val missing = Face.entries.size - confirmedCount
            return if (anyGlare) {
                ContinuousScanCue.TiltAwayLightRemaining(missing)
            } else {
                ContinuousScanCue.TurnRemaining(missing)
            }
        }
        if (conflictedSlots.isNotEmpty()) {
            val ordered = if (spikeE8) conflictedSlots.sortedWith(SPIKE_SLOT_ORDER) else conflictedSlots.sorted()
            val firstFace = ordered.first().face
            return ContinuousScanCue.ResolveConflict(firstFace)
        }
        if (committed == Facelets.SIZE) {
            return ContinuousScanCue.ResolveConflict(globalInvalidFace())
        }
        if (anyGlare) return ContinuousScanCue.TiltAwayLight
        return ContinuousScanCue.TiltRemainingStickers(committed)
    }

    private fun globalInvalidFace(): Face {
        val all = ArrayList<Color>(Facelets.SIZE)
        for (f in Face.entries) {
            val cells = net.getValue(f)
            for (i in 0 until 9) {
                all.add(cells[i] ?: return f)
            }
        }
        val problemPos =
            CubeValidator
                .problems(Facelets(all))
                .firstOrNull { it.positions.isNotEmpty() }
                ?.positions
                ?.firstOrNull()
        if (problemPos != null && problemPos in 0 until Facelets.SIZE) {
            return Face.entries[problemPos / 9]
        }
        return Face.entries.minByOrNull { f ->
            (0 until 9).filter { it != 4 }.sumOf { ci -> slotSupport[FaceSlot(f, ci)] ?: 0.0 }
        } ?: Face.U
    }

    private fun buildSnapshot(
        frameIndex: Int,
        visQuads: List<TrackedQuadOverlay>,
        cue: ContinuousScanCue,
    ): ContinuousScanSnapshot {
        val netCopy = Face.entries.associateWith { f -> net.getValue(f).toList() }
        val committed = Face.entries.sumOf { f -> netCopy.getValue(f).count { it != null } }
        val viols = ContinuousCubeGeometry.checkLocalInvariants(netCopy)
        val sortedConflicts = conflictedSlots.sorted()
        val mappedFaces = master?.confirmedFaces()?.size ?: 0
        val pendingFaces = pending?.observedFaces?.size ?: 0

        if (twistDetected) {
            return ContinuousScanSnapshot.TwistDetected(
                frameIndex = frameIndex,
                twistFrame = twistFrame ?: frameIndex,
                net = netCopy,
                conflictedSlots = sortedConflicts,
                trackedQuads = visQuads,
                globalAnchored = globalRotIdx != null,
                cue = cue,
                committedCount = committed,
                mappedFacesCount = mappedFaces,
                invariantViolationCount = viols.size,
                pendingFragmentFaces = pendingFaces,
            )
        }
        val validState = if (committed == Facelets.SIZE && viols.isEmpty()) validateCompleteNet() else null
        if (validState != null) {
            return ContinuousScanSnapshot.Complete(
                frameIndex = frameIndex,
                state = validState.reoriented(Orientation.HOME),
                net = netCopy,
                conflictedSlots = sortedConflicts,
                trackedQuads = visQuads,
                cue = cue,
                committedCount = committed,
                mappedFacesCount = Face.entries.size,
                pendingFragmentFaces = pendingFaces,
            )
        }
        return ContinuousScanSnapshot.Scanning(
            frameIndex = frameIndex,
            net = netCopy,
            conflictedSlots = sortedConflicts,
            trackedQuads = visQuads,
            globalAnchored = globalRotIdx != null,
            cue = cue,
            committedCount = committed,
            mappedFacesCount = mappedFaces,
            invariantViolationCount = viols.size,
            pendingFragmentFaces = pendingFaces,
        )
    }

    private companion object {
        // GH #412 (I412): nominal 30 fps frame interval and time-scaled tracking/streak constants.
        const val NOMINAL_FRAME_INTERVAL_MS = 1000.0 / 30.0
        const val FALLBACK_FRAME_INTERVAL_MS = 33L
        const val MAX_FRAME_INTERVAL_MS = 500L
        const val BASE_TRACK_DISP_FRAC = 0.42
        const val MAX_TRACK_DISP_FRAC = 0.90
        const val STREAK_LOSS_MS = 99L
        const val MIN_LOSS_FRAMES = 2
        const val SINGLE_FRAME_LOSS_MS = 250L
        const val TWIST_STREAK_MS = 165L
        const val MIN_TWIST_STREAK_FRAMES = 2

        fun lossStreakExceeded(
            streakFrames: Int,
            streakMs: Long,
            dtMs: Long?,
            nominalFrames: Int,
        ): Boolean =
            if (dtMs == null) {
                streakFrames >= nominalFrames
            } else {
                (streakFrames >= MIN_LOSS_FRAMES && streakMs >= STREAK_LOSS_MS) ||
                    streakMs >= SINGLE_FRAME_LOSS_MS
            }

        const val UNREAD_NOT_OBSERVED: Byte = 0
        const val UNREAD_NOT_READY: Byte = 1
        const val UNREAD_BELOW_MARGIN: Byte = 2
        const val UNREAD_ABOVE_DISTANCE: Byte = 3
        const val UNREAD_READ: Byte = 4

        fun slotIndex(
            face: Face,
            cellIndex: Int,
        ): Int = face.ordinal * 9 + cellIndex

        val CORNER_ORDER = intArrayOf(0, 2, 8, 6)

        private class RingSource(
            val srcFace: Face,
            val lineCells: IntArray,
            val srcCells: IntArray,
        )

        /** Canonical outer lines indexed by quad edge (`0=top, 1=right, 2=bottom, 3=left`). */
        private val OUTER_LINE_BY_EDGE: Array<IntArray> =
            arrayOf(
                intArrayOf(0, 1, 2),
                intArrayOf(2, 5, 8),
                intArrayOf(6, 7, 8),
                intArrayOf(0, 3, 6),
            )

        /**
         * For each `(face, edgeIdx)`, the three ring-neighbour strips (CW, CCW, and 180° around the adjacent turn face)
         * whose stickers can move onto that outer line during a real layer turn (issue #401).
         */
        private val OUTER_LINE_RING_SOURCES: Array<Array<List<RingSource>>> =
            Array(Face.entries.size) { fOrd ->
                val face = Face.entries[fOrd]
                Array(4) { edgeIdx ->
                    val line = OUTER_LINE_BY_EDGE[edgeIdx]
                    val turnFace = ContinuousCubeGeometry.FACE_ADJACENCY.getValue(face to edgeIdx).first
                    val sources = ArrayList<RingSource>(3)
                    for (r in 0 until ContinuousCubeGeometry.SO3_COUNT) {
                        if (ContinuousCubeGeometry.rotateFace(turnFace, r) != turnFace) continue
                        val srcFace = ContinuousCubeGeometry.rotateFace(face, r)
                        if (srcFace == face) continue
                        val srcCells = IntArray(3) { k -> ContinuousCubeGeometry.rotateSlot(face, line[k], r).cellIndex }
                        sources.add(RingSource(srcFace, line, srcCells))
                    }
                    sources
                }
            }

        /**
         * Maximum shading-invariant ΔE between a flipped outer-line cell's current colour and a ring-neighbour edge's
         * historical colour for the structural twist guard (issue #401). Sits above cross-face same-sticker variance
         * and below the minimum pairwise sticker separation across all supported palettes (≥ 25 ΔE).
         */
        const val STRUCTURAL_MATCH_MAX_DE = 18.0

        /**
         * A cell's history or new colour counts as a sticker colour for the single-face twist-guard fallback when it
         * lies within this shading-invariant ΔE of a sticker prototype: the same tolerance the check uses to call a
         * cell stable (issue #401).
         */
        const val STICKER_COLOUR_MAX_DE = 14.0

        fun isStickerColour(
            lab: LabVec,
            prototypes: List<LabVec>?,
        ): Boolean = prototypes == null || prototypes.any { lab.dist(it) < STICKER_COLOUR_MAX_DE }

        const val MIN_BALANCED_CELLS = 40
        const val SPIKE_MIN_BALANCED_CELLS = 48
        const val MIN_AREA_FRACTION = 0.18
        const val SPIKE_MIN_AREA_FRACTION = 0.28

        /** mapper.py sorts conflicted slots by face letter, then cell (switch [MapperDeviation.E8]). */
        val SPIKE_SLOT_ORDER: Comparator<FaceSlot> = compareBy({ it.face.name }, { it.cellIndex })

        /**
         * Zero-mean, then joint scaling to max |channel| 0.36. Parity D2 (GH #411): mapper.py clips each channel instead
         * ([clipPerChannel], GH #498 switch [MapperDeviation.D2]).
         */
        fun normalizeLogAwbInPlace(
            logAwb: DoubleArray,
            clipPerChannel: Boolean,
        ) {
            // Kept (GH #411 D2): joint scaling keeps the cast direction past the bound; clipping was not better on its evidence.
            val meanAwb = (logAwb[0] + logAwb[1] + logAwb[2]) / 3.0
            var maxAbsAwb = 0.0
            for (c in 0 until 3) {
                logAwb[c] -= meanAwb
                val a = abs(logAwb[c])
                if (a > maxAbsAwb) maxAbsAwb = a
            }
            if (clipPerChannel) {
                for (c in 0 until 3) {
                    logAwb[c] = logAwb[c].coerceIn(-0.36, 0.36)
                }
            } else if (maxAbsAwb > 0.36) {
                val scale = 0.36 / maxAbsAwb
                for (c in 0 until 3) {
                    logAwb[c] *= scale
                }
            }
        }

        fun emptyNet(): MutableMap<Face, Array<Color?>> = Face.entries.associateWithTo(LinkedHashMap()) { arrayOfNulls(9) }

        fun medianOf(values: DoubleArray): Double {
            if (values.isEmpty()) return 0.0
            val s = values.sortedArray()
            val mid = s.size / 2
            return if (s.size % 2 == 1) s[mid] else 0.5 * (s[mid - 1] + s[mid])
        }

        fun meanLab(labs: List<LabVec>): LabVec {
            val n = labs.size.toDouble()
            return LabVec(labs.sumOf { it.l } / n, labs.sumOf { it.a } / n, labs.sumOf { it.b } / n)
        }

        fun stdLab(
            labs: List<LabVec>,
            mean: LabVec,
            floor: Double,
        ): LabVec {
            val n = labs.size.toDouble()
            val vl = labs.sumOf { (it.l - mean.l) * (it.l - mean.l) } / n
            val va = labs.sumOf { (it.a - mean.a) * (it.a - mean.a) } / n
            val vb = labs.sumOf { (it.b - mean.b) * (it.b - mean.b) } / n
            return LabVec(max(sqrt(vl), floor), max(sqrt(va), floor), max(sqrt(vb), floor))
        }
    }
}
