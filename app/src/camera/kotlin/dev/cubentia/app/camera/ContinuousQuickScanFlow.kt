package dev.cubentia.app.camera

import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.CalibrationOffer
import dev.cubentia.domain.recognition.FaceSample
import dev.cubentia.domain.recognition.Lab
import dev.cubentia.domain.recognition.ScanAssembler
import dev.cubentia.domain.recognition.ScanReview
import dev.cubentia.domain.recognition.SelfCalibration
import dev.cubentia.domain.recognition.StickerClassifier
import dev.cubentia.domain.recognition.continuous.ContinuousScanCue
import dev.cubentia.domain.recognition.continuous.ContinuousScanHandoff
import dev.cubentia.domain.recognition.continuous.ContinuousScanSnapshot
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.freeface.FreeFaceCue
import dev.cubentia.domain.text.Text

/** One outline per tracked quad: its HOME face once [anchored], else the fragment's local face label. */
internal data class OutlineKey(
    val face: Face,
    val anchored: Boolean,
)

internal data class TrackedOutline(
    val corners: List<Point2D>,
    val missingFrames: Int = 0,
)

internal data class CountAnnouncement(
    val count: Int,
    val serial: Int,
)

internal data class ContinuousQuickScanFlow(
    val snapshot: ContinuousScanSnapshot? = null,
    val outlines: Map<OutlineKey, TrackedOutline> = emptyMap(),
    val announcement: CountAnnouncement? = null,
    val reviewAtMs: Long? = null,
    /** GH #558: the outlines were placed on a preview that has since changed; the next current frame starts fresh. */
    val outlinesStale: Boolean = false,
    /** GH #409 / GH #498: the latest frame's probe layer; null in every build without a probe (release). */
    val layer: ContinuousFrameLayer? = null,
    /** GH #415: whether "Move the cube into the frame." is on (see [cueText]); it changes only after [FRAMING_CUE_FRAMES]. */
    val framingShown: Boolean = false,
    /** GH #415: consecutive analysed frames whose mostly-out-of-view reading differs from [framingShown]. */
    val framingRun: Int = 0,
    /** GH #407: whether "Move the cube closer." is on (see [cueText]); it changes only after [FRAMING_CUE_FRAMES]. */
    val moveCloserShown: Boolean = false,
    /** GH #407: consecutive analysed frames whose spacing reading wants to flip [moveCloserShown]. */
    val moveCloserRun: Int = 0,
    /** GH #499: when the last [Pulse.Reject] was due, on the clock [next] is given; null before the first. */
    val lastRejectMs: Long? = null,
    /**
     * Story 10.40: the free-order reader reads this scan: the screen shows side tiles and "Sides seen", and offers no
     * *Review and Correct*. Set from the engine when the scan opens, and by the first frame that carries [free].
     */
    val freeOrder: Boolean = false,
    /** Story 10.40: the free-order reader's state after the latest frame; null before the first, and with the mapper. */
    val free: FreeOrderFrame? = null,
    /** Story 10.40: consecutive analysed frames in which the free-order reader read no face; a new scan has none in view. */
    val facelessFrames: Int = FRAMING_CUE_FRAMES,
    /** Story 10.40: when six sides were first seen, on the clock [next] is given; null before. */
    val sixSeenAtMs: Long? = null,
    /** Story 10.40: [STILL_UNSURE_MS] have passed since [sixSeenAtMs] without an accepted cube. */
    val stillUnsure: Boolean = false,
) {
    val count: Int get() =
        when {
            free != null -> if (free.accepted != null) Face.entries.size else minOf(free.progress.sides.size, Face.entries.size)
            snapshot is ContinuousScanSnapshot.Complete -> 6
            snapshot?.globalAnchored == true -> snapshot.mappedFacesCount
            else -> 0
        }

    /** The mapper's cue (pulses and the hand-over read it); the cue line shows [cueText]. */
    val cue get() = snapshot?.cue ?: ContinuousScanCue.BringIntoView

    /**
     * GH #415 / GH #407: the one cue line, in the order of SCP 2026-11-27 quickscan-framing-crop section 3.4: a layer
     * turned mid-scan, all 54 verified, "Bring the cube into view." (nothing tracked anywhere in the frame), "Move the
     * cube into the frame." while [framingShown], "Move the cube closer." while [moveCloserShown], then the mapper's
     * other cues in their own order.
     */
    val cueText: Text get() {
        if (freeOrder) return freeOrderCueText
        val mapper = cue
        val first =
            mapper == ContinuousScanCue.LayerTwistDetected ||
                mapper == ContinuousScanCue.AllVerified ||
                mapper == ContinuousScanCue.BringIntoView ||
                snapshot?.twistDetected == true ||
                snapshot is ContinuousScanSnapshot.Complete
        return when {
            first -> mapper.toText()
            framingShown -> Text(MOVE_INTO_FRAME_KEY)
            moveCloserShown -> Text(MOVE_CLOSER_KEY)
            else -> mapper.toText()
        }
    }

    /**
     * Story 10.40: the cue line of a free-order scan, one cue in this order: all 54 verified; "Bring the cube into
     * view." while no face was read for [FRAMING_CUE_FRAMES] analysed frames; the two framing cues (GH #415 / GH #407,
     * unchanged); "Still not sure" from 30 s after six sides were first seen, until the scan is accepted or reset; "Tilt
     * the cube away from the light." while more than half of the last second's face reads had glare; then the reader's
     * cue (PO-approved order, 2026-12-07).
     */
    private val freeOrderCueText: Text get() {
        val read = free
        return when {
            read?.accepted != null -> FreeFaceCue.AllVerified.toText()
            read == null || facelessFrames >= FRAMING_CUE_FRAMES -> ContinuousScanCue.BringIntoView.toText()
            framingShown -> Text(MOVE_INTO_FRAME_KEY)
            moveCloserShown -> Text(MOVE_CLOSER_KEY)
            stillUnsure -> Text(STILL_UNSURE_KEY)
            read.glareShare > GLARE_CUE_SHARE -> Text(TILT_AWAY_LIGHT_KEY)
            else -> read.progress.cue.toText()
        }
    }

    /** The scan is complete: the mapper verified all 54 stickers, or the free-order reader accepted a cube. */
    val complete: Boolean get() = snapshot is ContinuousScanSnapshot.Complete || free?.accepted != null

    /** The count line for [n] sides: "Sides seen" for a free-order scan (Story 10.40), else "Sides mapped". */
    fun countLabel(n: Int = count): Text = if (freeOrder) Text(SIDES_SEEN_KEY, mapOf("n" to n)) else countText(n)

    val confirmClose get() = count > 0

    /**
     * Whether *Review and Correct* (PO clarification Q8) is on the screen: the shown count is more than [sidesFraction]
     * of the six sides and the stickers set in the shown net are more than [stickersFraction] of the 54. Also under a
     * latched twist (judged on the kept net); never before anchoring, nor once the scan is complete (Review opens by
     * itself then).
     */
    fun reviewAndCorrectOffered(
        sidesFraction: Double = REVIEW_SIDES_FRACTION,
        stickersFraction: Double = REVIEW_STICKERS_FRACTION,
    ): Boolean {
        // Story 10.40: a free-order scan has no partial net to review.
        if (freeOrder) return false
        val shown = snapshot ?: return false
        if (shown is ContinuousScanSnapshot.Complete || !shown.globalAnchored) return false
        return count > Face.entries.size * sidesFraction && shown.committedCount > Facelets.SIZE * stickersFraction
    }

    /**
     * The Scan Review indices of the shown snapshot's conflicted stickers (HOME face and cell, as the export uses): the
     * stickers an early Review checks first. The export itself carries them only as blanks.
     */
    val conflictedReviewIndices: Set<Int> get() =
        snapshot?.conflictedSlots.orEmpty().mapTo(sortedSetOf()) { it.face.ordinal * CELLS_PER_FACE + it.cellIndex }

    /**
     * The state after [frame], read at [nowMs]. [viewCurrent] is false when the preview was resized, replaced or stopped
     * after the frame's analysis began (GH #499): everything from the mapper still applies, but what was placed on the old
     * preview (outlines, the framing cues' counts, the probe layer) stays as it was. Those outlines are only drawn until
     * the next current frame, which neither averages with them nor keeps them (GH #558).
     */
    fun next(
        frame: ContinuousFrame,
        nowMs: Long,
        viewCurrent: Boolean = true,
    ): ContinuousQuickScanFlow {
        frame.free?.let { return nextFreeOrder(frame, it, nowMs, viewCurrent) }
        val snap = frame.snapshot
        val tracked = mutableMapOf<OutlineKey, TrackedOutline>()
        // No outline on a twist or once the scan is complete (the analysis has stopped: a kept outline would freeze on screen).
        val outlined = !snap.twistDetected && snap !is ContinuousScanSnapshot.Complete
        if (outlined && !viewCurrent) tracked.putAll(outlines)
        if (outlined && viewCurrent) {
            val previous = if (outlinesStale) emptyMap() else outlines
            for ((face, old) in previous) {
                if (old.missingFrames < 2) tracked[face] = old.copy(missingFrames = old.missingFrames + 1)
            }
            for (quad in frame.viewOverlays) {
                val local = OutlineKey(quad.localFace, anchored = false)
                val face = quad.face?.let { OutlineKey(it, anchored = true) } ?: local
                // A quad that just became anchored continues from its unanchored outline, which goes at once.
                if (face != local) tracked.remove(local)
                // GH #415: a face read wholly outside the visible preview has no outline (its stickers still count).
                if (ViewClip.visibleArea(quad.viewCorners) <= 0.0) {
                    tracked.remove(face)
                    continue
                }
                val old = (previous[face] ?: previous[local].takeIf { face != local })?.corners?.takeIf { it.size == quad.viewCorners.size }
                val corners =
                    if (old == null) {
                        quad.viewCorners
                    } else {
                        old.zip(quad.viewCorners) { a, b ->
                            Point2D((a.x + b.x) / 2, (a.y + b.y) / 2)
                        }
                    }
                tracked[face] = TrackedOutline(corners)
            }
        }
        val framed = framing(frame, viewCurrent)
        val next =
            copy(
                snapshot = snap,
                outlines = tracked,
                outlinesStale = !viewCurrent,
                layer = if (viewCurrent) frame.layer else layer,
                reviewAtMs = if (snap is ContinuousScanSnapshot.Complete) reviewAtMs ?: (nowMs + 1000L) else null,
                framingShown = framed.framingShown,
                framingRun = framed.framingRun,
                moveCloserShown = framed.moveCloserShown,
                moveCloserRun = framed.moveCloserRun,
            )
        // GH #499: a conflict that flaps buzzes at most once per interval; a Reject held back does not restart it.
        val reject =
            next.cue != cue && isRejected(next.cue) && lastRejectMs.let { it == null || nowMs - it >= REJECT_MIN_INTERVAL_MS }
        val paced = if (reject) next.copy(lastRejectMs = nowMs) else next
        return paced.announcingFrom(this)
    }

    /** This state with the count announced when it is above [before]'s. */
    private fun announcingFrom(before: ContinuousQuickScanFlow) =
        if (count > before.count) {
            copy(announcement = CountAnnouncement(count, (before.announcement?.serial ?: 0) + 1))
        } else {
            this
        }

    /**
     * Story 10.40: the state after a frame of the free-order reader. The outlines are the faces read in this frame, as
     * read (nothing is tracked, so nothing is averaged or kept): a frame that was not read, or one from a preview that
     * has since changed, leaves them as they were, and an accepted scan has none. The framing cues count as with the
     * mapper.
     */
    private fun nextFreeOrder(
        frame: ContinuousFrame,
        read: FreeOrderFrame,
        nowMs: Long,
        viewCurrent: Boolean,
    ): ContinuousQuickScanFlow {
        val accepted = read.accepted != null
        val drawn =
            when {
                accepted -> {
                    emptyMap()
                }

                !viewCurrent -> {
                    outlines
                }

                !frame.analysed -> {
                    // As with the mapper's outlines: gone once two frames in a row had no read of them.
                    (if (outlinesStale) emptyMap() else outlines)
                        .filterValues { it.missingFrames < 2 }
                        .mapValues { (_, outline) -> outline.copy(missingFrames = outline.missingFrames + 1) }
                }

                else -> {
                    buildMap {
                        frame.viewOverlays.forEachIndexed { index, quad ->
                            // GH #415: a face read wholly outside the visible preview has no outline (it still counts).
                            if (ViewClip.visibleArea(quad.viewCorners) > 0.0) {
                                put(OutlineKey(Face.entries[index % Face.entries.size], anchored = false), TrackedOutline(quad.viewCorners))
                            }
                        }
                    }
                }
            }
        val framed = framing(frame, viewCurrent)
        val faceless =
            when {
                !frame.analysed -> facelessFrames
                read.facesRead > 0 -> 0
                else -> minOf(facelessFrames + 1, FRAMING_CUE_FRAMES)
            }
        val sixSeen = sixSeenAtMs ?: nowMs.takeIf { read.progress.sides.size >= Face.entries.size }
        return copy(
            freeOrder = true,
            free = read,
            snapshot = null,
            outlines = drawn,
            outlinesStale = !viewCurrent,
            layer = if (viewCurrent) frame.layer else layer,
            reviewAtMs = if (accepted) reviewAtMs ?: (nowMs + 1000L) else null,
            framingShown = framed.framingShown,
            framingRun = framed.framingRun,
            moveCloserShown = framed.moveCloserShown,
            moveCloserRun = framed.moveCloserRun,
            facelessFrames = faceless,
            sixSeenAtMs = sixSeen,
            stillUnsure = !accepted && sixSeen != null && nowMs - sixSeen >= STILL_UNSURE_MS,
        ).announcingFrom(this)
    }

    /** GH #415 / GH #407: the framing cues' state after [frame]; a skipped frame neither advances nor resets the counts. */
    private fun framing(
        frame: ContinuousFrame,
        viewCurrent: Boolean,
    ): ContinuousQuickScanFlow {
        var shown = framingShown
        var run = framingRun
        var closerShown = moveCloserShown
        var closerRun = moveCloserRun
        if (frame.analysed && viewCurrent) {
            if (ViewClip.mostlyOutOfView(frame.viewOverlays.map { it.viewCorners }) != shown) {
                run++
                if (run >= FRAMING_CUE_FRAMES) {
                    shown = !shown
                    run = 0
                }
            } else {
                run = 0
            }
            val spacing = frame.cubeSpacingPx
            val wantsCloserFlip =
                if (!closerShown) {
                    spacing != null && spacing.isFinite() && spacing > 0.0 && spacing < MOVE_CLOSER_SHOW_PX
                } else {
                    spacing == null || !spacing.isFinite() || spacing <= 0.0 || spacing > MOVE_CLOSER_CLEAR_PX
                }
            if (wantsCloserFlip) {
                closerRun++
                if (closerRun >= FRAMING_CUE_FRAMES) {
                    closerShown = !closerShown
                    closerRun = 0
                }
            } else {
                closerRun = 0
            }
        }
        return copy(framingShown = shown, framingRun = run, moveCloserShown = closerShown, moveCloserRun = closerRun)
    }

    private fun isRejected(cue: ContinuousScanCue) = cue is ContinuousScanCue.ResolveConflict || cue == ContinuousScanCue.LayerTwistDetected

    enum class Pulse { Tick, Confirm, Reject }

    fun pulsesSince(before: ContinuousQuickScanFlow): List<Pulse> =
        buildList {
            if (count > before.count) add(Pulse.Tick)
            if (complete && !before.complete) add(Pulse.Confirm)
            if (lastRejectMs != null && lastRejectMs != before.lastRejectMs) add(Pulse.Reject)
        }

    /**
     * The stickers *Enter colors instead* seeds the Editor with, decided from the fresh export [handoff] (never from the
     * shown count, which can be one frame older): its confirmed stickers when it is anchored and holds a face, else none.
     */
    fun fallback(handoff: ContinuousScanHandoff) =
        handoff.toFallbackStickers().takeIf {
            // Story 10.40: a free-order scan never seeds the Editor, an accepted one included.
            !freeOrder &&
                handoff.globalAnchored &&
                handoff.faces.isNotEmpty()
        }

    /**
     * The faces *Scan face by face* keeps from the fresh export [handoff]: none when it is unanchored, else only those
     * whose nine stickers the mapper committed. At any number of mapped sides Guided is asked for every other face: the
     * absent ones and those holding a conflicted or still-unread sticker (below six sides the mapper commits centres
     * only, so that is every mapped face); when none is, the face the conflict cue names.
     */
    fun keptForGuided(handoff: ContinuousScanHandoff): ContinuousScanHandoff {
        // Story 10.40: from a free-order scan Guided asks for all six faces, whatever was read.
        if (freeOrder) return ContinuousScanHandoff(emptyMap(), globalAnchored = false)
        if (!handoff.globalAnchored) return handoff.copy(faces = emptyMap())
        if (snapshot is ContinuousScanSnapshot.Complete) return handoff
        val requested = snapshot?.conflictedSlots.orEmpty().mapTo(mutableSetOf()) { it.face }
        handoff.faces.forEach { (face, data) -> if (data.colors.any { it == null }) requested.add(face) }
        if (requested.isEmpty()) (cue as? ContinuousScanCue.ResolveConflict)?.let { requested.add(it.face) }
        return handoff.copy(faces = handoff.faces - requested)
    }

    companion object {
        /** GH #499: the least time between two [Pulse.Reject]s. */
        const val REJECT_MIN_INTERVAL_MS = 2000L

        /** *Review and Correct* needs more than this fraction of the six sides mapped. */
        const val REVIEW_SIDES_FRACTION = 0.5

        /** *Review and Correct* needs more than this fraction of the 54 stickers set in the shown net. */
        const val REVIEW_STICKERS_FRACTION = 0.5
        private const val CELLS_PER_FACE = 9

        /**
         * GH #415: the tracked faces are "mostly out of view" when more than this fraction of the summed area of all
         * tracked quads of a frame lies outside the visible preview.
         */
        const val MOSTLY_OUT_OF_VIEW_FRACTION = 0.5

        /** GH #415: the framing cue shows after, and clears after, this many consecutive analysed frames. */
        const val FRAMING_CUE_FRAMES = 3

        /** GH #415: "Move the cube into the frame." */
        const val MOVE_INTO_FRAME_KEY = "msg.quick-scan.continuous.move-into-frame"

        /** GH #407: show "Move the cube closer." when full-frame 256-px scaled spacing stays below this threshold. */
        const val MOVE_CLOSER_SHOW_PX = 12.0

        /** GH #407: clear "Move the cube closer." when full-frame 256-px scaled spacing stays above this threshold. */
        const val MOVE_CLOSER_CLEAR_PX = 14.0

        /** GH #407: "Move the cube closer." */
        const val MOVE_CLOSER_KEY = "msg.quick-scan.continuous.move-closer"

        /** Story 10.40: "Sides seen: N/6", the count line of a free-order scan. */
        const val SIDES_SEEN_KEY = "msg.quick-scan.sides-seen"

        /** Story 10.40: "Still not sure. Tap Reset, or scan face by face." */
        const val STILL_UNSURE_KEY = "msg.quick-scan.free.still-unsure"

        /** Story 10.40: shown this long after six sides were first seen while no cube is accepted. */
        const val STILL_UNSURE_MS = 30_000L

        /** Story 10.40: "Tilt the cube away from the light." */
        const val TILT_AWAY_LIGHT_KEY = "msg.quick-scan.free.tilt-away-light"

        /** Story 10.40: the glare cue shows while more than this share of the last second's face reads had glare. */
        const val GLARE_CUE_SHARE = 0.5

        fun countText(count: Int) = Text("msg.quick-scan.sides-mapped", mapOf("n" to count))

        /**
         * GH #415 / GH #407: every text the cue line can show (each mapper cue with each of its arguments, and the framing
         * cues). Story 10.40: with [freeOrder], the texts of a free-order scan instead; the two modes never share a screen.
         */
        fun allCueTexts(freeOrder: Boolean = false): List<Text> {
            val sides = 0..Face.entries.size
            val framing = listOf(Text(MOVE_INTO_FRAME_KEY), Text(MOVE_CLOSER_KEY))
            if (freeOrder) {
                // The free-order reader's cues and those the screen adds for it.
                return sides.map { FreeFaceCue.TurnToShowEverySide(it).toText() } +
                    FreeFaceCue.ShowTwoSides.toText() + FreeFaceCue.AllVerified.toText() +
                    Text(STILL_UNSURE_KEY) + Text(TILT_AWAY_LIGHT_KEY) + ContinuousScanCue.BringIntoView.toText() + framing
            }
            val cues =
                listOf(
                    ContinuousScanCue.BringIntoView,
                    ContinuousScanCue.TiltAdjacent,
                    ContinuousScanCue.KeepTurningRealign,
                    ContinuousScanCue.TiltAwayLight,
                    ContinuousScanCue.LayerTwistDetected,
                    ContinuousScanCue.AllVerified,
                ) + sides.map(ContinuousScanCue::TurnRemaining) + sides.map(ContinuousScanCue::TiltAwayLightRemaining) +
                    Face.entries.map(ContinuousScanCue::ResolveConflict) +
                    (0..Facelets.SIZE).map(ContinuousScanCue::TiltRemainingStickers)
            return cues.map(ContinuousScanCue::toText) + framing
        }
    }
}

/**
 * GH #415: polygon helpers on the visible preview, `[0, 1]²` in view fractions. View fractions are an affine image of
 * frame pixels, so area ratios computed here hold in pixels too.
 */
internal object ViewClip {
    /** The absolute (shoelace) area of [points]; 0 below three points. */
    fun area(points: List<Point2D>): Double {
        if (points.size < 3) return 0.0
        var twice = 0.0
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            twice += a.x * b.y - b.x * a.y
        }
        return kotlin.math.abs(twice) / 2
    }

    /** [points] clipped to `[0, 1]²` (Sutherland–Hodgman); empty when nothing of it lies inside. */
    fun clipToView(points: List<Point2D>): List<Point2D> {
        var poly = points
        for (edge in 0 until 4) {
            if (poly.isEmpty()) return poly
            val inside: (Point2D) -> Boolean =
                when (edge) {
                    0 -> { p -> p.x >= 0.0 }
                    1 -> { p -> p.x <= 1.0 }
                    2 -> { p -> p.y >= 0.0 }
                    else -> { p -> p.y <= 1.0 }
                }
            val bound = if (edge % 2 == 0) 0.0 else 1.0
            val vertical = edge < 2
            val out = ArrayList<Point2D>(poly.size + 2)
            for (i in poly.indices) {
                val cur = poly[i]
                val prev = poly[(i + poly.size - 1) % poly.size]
                val curIn = inside(cur)
                if (curIn != inside(prev)) out += crossing(prev, cur, bound, vertical)
                if (curIn) out += cur
            }
            poly = out
        }
        return poly
    }

    private fun crossing(
        a: Point2D,
        b: Point2D,
        bound: Double,
        vertical: Boolean,
    ): Point2D =
        if (vertical) {
            val t = (bound - a.x) / (b.x - a.x)
            Point2D(bound, a.y + t * (b.y - a.y))
        } else {
            val t = (bound - a.y) / (b.y - a.y)
            Point2D(a.x + t * (b.x - a.x), bound)
        }

    /** The area of [points] inside the visible preview. */
    fun visibleArea(points: List<Point2D>): Double = area(clipToView(points))

    /**
     * Whether more than [ContinuousQuickScanFlow.MOSTLY_OUT_OF_VIEW_FRACTION] of the summed area of [quads] lies outside
     * the visible preview: `1 - Σ area(clip(q)) / Σ area(q)`; false with no quads or no area.
     */
    fun mostlyOutOfView(quads: List<List<Point2D>>): Boolean {
        val total = quads.sumOf(::area)
        if (!(total > 0.0)) return false
        val outside = 1.0 - quads.sumOf(::visibleArea) / total
        return outside > ContinuousQuickScanFlow.MOSTLY_OUT_OF_VIEW_FRACTION
    }
}

/**
 * GH #499: the Editor seed of *Enter colors instead* in the hand-over viewfinder: [scanned] (what the hand-over's kept
 * and captured faces, [own], read) for those faces, and Quick Scan's confirmed stickers ([fallback]) for every other
 * face. An own face of which only the centre came out (the assembler could not place it) keeps what Quick Scan read of
 * it. Null when neither holds anything; an unread sticker stays null (AD-5).
 */
internal fun handOverStickers(
    scanned: List<Color?>?,
    own: Set<Face>,
    fallback: List<Color?>?,
): List<Color?>? {
    if (fallback == null) return scanned
    val cells = Facelets.SIZE / Face.entries.size
    val placed =
        own.filterTo(mutableSetOf()) { face ->
            val from = face.ordinal * cells
            (from until from + cells).any { it != from + FaceSample.CENTER_INDEX && scanned?.get(it) != null }
        }
    return List(Facelets.SIZE) { index ->
        val face = Face.entries[index / cells]
        when (face) {
            in placed -> scanned?.get(index)
            in own -> fallback[index] ?: scanned?.get(index)
            else -> fallback[index]
        }
    }
}

internal fun handoverReview(
    kept: ContinuousScanHandoff,
    added: List<FaceSample>,
    saved: CalibrationCenters?,
): GuidedScanPhase.Review {
    val result = ScanAssembler.assembleHandover(kept, added, saved, preserveUnread = true)
    val centers = handoverCenters(kept, added, saved)
    val review = ScanReview.from(result, centers)
    return GuidedScanPhase.Review(review, CalibrationOffer.offered(added, centers, review), samples = added, calibration = centers)
}

/**
 * The six centres a hand-over review is read with, so a later per-face retake can calibrate without six Guided samples:
 * the hand-off's own calibration, else the kept faces' measured centres (then [saved]) completed by the [added] Guided
 * samples, else [saved].
 */
private fun handoverCenters(
    kept: ContinuousScanHandoff,
    added: List<FaceSample>,
    saved: CalibrationCenters?,
): CalibrationCenters? {
    kept.calibration?.takeIf(StickerClassifier::isValid)?.let { return it }
    if (added.isEmpty()) return saved
    val known = LinkedHashMap<Color, Lab>()
    if (kept.globalAnchored) {
        kept.faces.forEach { (face, data) ->
            data.labs[FaceSample.CENTER_INDEX]?.takeIf { it.isValid() }?.let { known[Color.home(face)] = it }
        }
    }
    saved?.centers?.forEach { (color, lab) -> known.putIfAbsent(color, lab) }
    val fallback = known.takeIf { it.isNotEmpty() }?.let(::CalibrationCenters)
    return (SelfCalibration.from(added, fallback) as? SelfCalibration.Calibrated)?.calibration?.takeIf(StickerClassifier::isValid) ?: saved
}
