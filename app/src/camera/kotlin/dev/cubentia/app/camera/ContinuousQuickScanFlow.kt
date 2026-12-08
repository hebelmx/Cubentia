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
import dev.cubentia.domain.recognition.continuous.ContinuousScanHandoff
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.freeface.FreeFaceCue
import dev.cubentia.domain.text.Text

internal data class TrackedOutline(
    val corners: List<Point2D>,
    val missingFrames: Int = 0,
)

internal data class CountAnnouncement(
    val count: Int,
    val serial: Int,
)

internal data class ContinuousQuickScanFlow(
    /** The faces read in the latest read frame, as read: the reader tracks none, so nothing is averaged between frames. */
    val outlines: List<TrackedOutline> = emptyList(),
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
    /** Story 10.40: the free-order reader's state after the latest frame; null before the first. */
    val free: FreeOrderFrame? = null,
    /** Story 10.40: consecutive analysed frames in which the reader read no face; a new scan has none in view. */
    val facelessFrames: Int = FRAMING_CUE_FRAMES,
    /** Story 10.40: when six sides were first seen, on the clock [next] is given; null before. */
    val sixSeenAtMs: Long? = null,
    /** Story 10.40: [STILL_UNSURE_MS] have passed since [sixSeenAtMs] without an accepted cube. */
    val stillUnsure: Boolean = false,
) {
    /** The sides the count line shows: those seen so far, all six once a cube is accepted. */
    val count: Int get() =
        when {
            free == null -> 0
            free.accepted != null -> Face.entries.size
            else -> minOf(free.progress.sides.size, Face.entries.size)
        }

    /**
     * Story 10.40: the one cue line, one cue in this order: all 54 verified; "Bring the cube into view." while no face
     * was read for [FRAMING_CUE_FRAMES] analysed frames; the two framing cues (GH #415 / GH #407); "Still not sure" from
     * 30 s after six sides were first seen, until the scan is accepted or reset; "Tilt the cube away from the light."
     * while more than half of the last second's face reads had glare; then the reader's cue (PO-approved order,
     * 2026-12-07).
     */
    val cueText: Text get() {
        val read = free
        return when {
            read?.accepted != null -> FreeFaceCue.AllVerified.toText()
            read == null || facelessFrames >= FRAMING_CUE_FRAMES -> Text(BRING_INTO_VIEW_KEY)
            framingShown -> Text(MOVE_INTO_FRAME_KEY)
            moveCloserShown -> Text(MOVE_CLOSER_KEY)
            stillUnsure -> Text(STILL_UNSURE_KEY)
            read.glareShare > GLARE_CUE_SHARE -> Text(TILT_AWAY_LIGHT_KEY)
            else -> read.progress.cue.toText()
        }
    }

    /** The scan is complete: the reader accepted a cube. */
    val complete: Boolean get() = free?.accepted != null

    /** The count line for [n] sides: "Sides seen: N/6". */
    fun countLabel(n: Int = count): Text = Text(SIDES_SEEN_KEY, mapOf("n" to n))

    val confirmClose get() = count > 0

    /** This state with the count announced when it is above [before]'s. */
    private fun announcingFrom(before: ContinuousQuickScanFlow) =
        if (count > before.count) {
            copy(announcement = CountAnnouncement(count, (before.announcement?.serial ?: 0) + 1))
        } else {
            this
        }

    /**
     * The state after [frame], read at [nowMs]. [viewCurrent] is false when the preview was resized, replaced or stopped
     * after the frame's analysis began (GH #499): everything from the reader still applies, but what was placed on the old
     * preview (outlines, the framing cues' counts, the probe layer) stays as it was. Those outlines are only drawn until
     * the next current frame, which does not keep them (GH #558).
     *
     * Story 10.40: the outlines are the faces read in this frame, as read: a frame that was not read leaves them as they
     * were (gone once two frames in a row were not read), and an accepted scan has none.
     */
    fun next(
        frame: ContinuousFrame,
        nowMs: Long,
        viewCurrent: Boolean = true,
    ): ContinuousQuickScanFlow {
        val read = frame.free
        val accepted = read.accepted != null
        val drawn =
            when {
                accepted -> {
                    emptyList()
                }

                !viewCurrent -> {
                    outlines
                }

                !frame.analysed -> {
                    (if (outlinesStale) emptyList() else outlines)
                        .filter { it.missingFrames < 2 }
                        .map { it.copy(missingFrames = it.missingFrames + 1) }
                }

                else -> {
                    // GH #415: a face read wholly outside the visible preview has no outline (it still counts).
                    frame.viewOverlays
                        .filter { ViewClip.visibleArea(it.viewCorners) > 0.0 }
                        .map { TrackedOutline(it.viewCorners) }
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
            free = read,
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

    enum class Pulse { Tick, Confirm }

    fun pulsesSince(before: ContinuousQuickScanFlow): List<Pulse> =
        buildList {
            if (count > before.count) add(Pulse.Tick)
            if (complete && !before.complete) add(Pulse.Confirm)
        }

    companion object {
        /**
         * GH #415: the faces read are "mostly out of view" when more than this fraction of the summed area of all
         * quads of a frame lies outside the visible preview.
         */
        const val MOSTLY_OUT_OF_VIEW_FRACTION = 0.5

        /** GH #415: the framing cue shows after, and clears after, this many consecutive analysed frames. */
        const val FRAMING_CUE_FRAMES = 3

        /** "Bring the cube into view." (the key keeps its name from the removed continuous mapper, Story 10.42). */
        const val BRING_INTO_VIEW_KEY = "msg.quick-scan.continuous.bring-into-view"

        /** GH #415: "Move the cube into the frame." */
        const val MOVE_INTO_FRAME_KEY = "msg.quick-scan.continuous.move-into-frame"

        /** GH #407: show "Move the cube closer." when full-frame 256-px scaled spacing stays below this threshold. */
        const val MOVE_CLOSER_SHOW_PX = 12.0

        /** GH #407: clear "Move the cube closer." when full-frame 256-px scaled spacing stays above this threshold. */
        const val MOVE_CLOSER_CLEAR_PX = 14.0

        /** GH #407: "Move the cube closer." */
        const val MOVE_CLOSER_KEY = "msg.quick-scan.continuous.move-closer"

        /** Story 10.40: "Sides seen: N/6", the count line. */
        const val SIDES_SEEN_KEY = "msg.quick-scan.sides-seen"

        /** Story 10.40: "Still not sure. Tap Reset, or scan face by face." */
        const val STILL_UNSURE_KEY = "msg.quick-scan.free.still-unsure"

        /** Story 10.40: shown this long after six sides were first seen while no cube is accepted. */
        const val STILL_UNSURE_MS = 30_000L

        /** Story 10.40: "Tilt the cube away from the light." */
        const val TILT_AWAY_LIGHT_KEY = "msg.quick-scan.free.tilt-away-light"

        /** Story 10.40: the glare cue shows while more than this share of the last second's face reads had glare. */
        const val GLARE_CUE_SHARE = 0.5

        /** Every text the cue line can show: the reader's cues and those the screen adds (the layout is sized for the longest). */
        fun allCueTexts(): List<Text> =
            (0..Face.entries.size).map { FreeFaceCue.TurnToShowEverySide(it).toText() } +
                FreeFaceCue.ShowTwoSides.toText() + FreeFaceCue.AllVerified.toText() +
                Text(STILL_UNSURE_KEY) + Text(TILT_AWAY_LIGHT_KEY) + Text(BRING_INTO_VIEW_KEY) +
                Text(MOVE_INTO_FRAME_KEY) + Text(MOVE_CLOSER_KEY)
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
