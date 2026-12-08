package dev.cubentia.domain.recognition.continuous

import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.Lab
import dev.cubentia.domain.recognition.StickerConfidence

/** Neutral 2D point in image coordinates (X right, Y down). */
data class Point2D(
    val x: Double,
    val y: Double,
) {
    fun isFinite(): Boolean = x.isFinite() && y.isFinite()
}

/** Neutral 2D detected peak with confidence score (Story 10.37 E4, AD-9). */
data class ScoredPeak(
    val point: Point2D,
    val score: Double = 1.0,
) {
    val x: Double get() = point.x
    val y: Double get() = point.y

    fun isFinite(): Boolean = point.isFinite() && score.isFinite()
}

/** Four clockwise image-space corners `[TL, TR, BR, BL]` of a projected cube face. */
data class Quad2D(
    val corners: List<Point2D>,
) {
    init {
        require(corners.size == CORNERS) { "Quad2D requires $CORNERS corners, got ${corners.size}" }
    }

    fun isFinite(): Boolean = corners.all { it.isFinite() }

    companion object {
        const val CORNERS = 4
    }
}

/** One projective 3×3 face lattice fitted from unordered 2D sticker-center detections. */
data class FittedFace(
    val quad: Quad2D,
    val score: Double,
    val inlierIndices: List<Int>,
    val gridCenters: List<Point2D>,
    val meanError: Double,
    val trackingOnly: Boolean = false,
    /**
     * GH #498: the grid cells (row-major, ascending) that took an inlier peak, as the fitter matched them: one per
     * [inlierIndices] entry for a fitted face. The matched cell is not always the cell nearest the peak.
     */
    val inlierCells: List<Int> = emptyList(),
)

/** Neutral sRGB triplet with channel values in `[0.0, 255.0]`. */
data class RgbColor(
    val r: Double,
    val g: Double,
    val b: Double,
) {
    fun isFinite(): Boolean = r.isFinite() && g.isFinite() && b.isFinite()
}

/**
 * Neutral per-face observation crossing from the camera layer into `:core:domain` (AD-9).
 *
 * [quad] holds 4 clockwise corners; [cellRgbs] and [cellQualities] hold 9 row-major patches in
 * [quad]'s raw corner order (index 0 near corner 0, index 2 near corner 1, index 8 near corner 2,
 * index 6 near corner 3, index 4 center). A nonpositive [cellQualities] value marks an unavailable
 * patch; its RGB is a placeholder and carries no colour evidence.
 */
data class QuadObservation(
    val quad: Quad2D,
    val cellRgbs: List<RgbColor>,
    val cellQualities: List<Double>,
    val sharpness: Double,
    val hasGlare: Boolean,
    val score: Double = 1.0,
    val trackingOnly: Boolean = false,
) {
    init {
        require(cellRgbs.size == CELLS) { "QuadObservation requires $CELLS cellRgbs, got ${cellRgbs.size}" }
        require(cellQualities.size == CELLS) { "QuadObservation requires $CELLS cellQualities, got ${cellQualities.size}" }
    }

    companion object {
        const val CELLS = 9
    }
}

/** A canonical or local sticker position `(face, cellIndex)` in row-major `0..8` order. */
data class FaceSlot(
    val face: Face,
    val cellIndex: Int,
) : Comparable<FaceSlot> {
    init {
        require(cellIndex in 0 until QuadObservation.CELLS) { "cellIndex out of bounds: $cellIndex" }
    }

    override fun compareTo(other: FaceSlot): Int = compareValuesBy(this, other, { it.face.ordinal }, { it.cellIndex })
}

/**
 * One confirmed face of a Quick Scan for Review, and of the kept-face Guided Scan handover (Story 10.17) and
 * Solve-tab Editor seeding (#321) that `ScanAssembler` and `ScanReview` still accept. Story 10.42: the free-order
 * reader exports all six faces of an accepted cube or none, so no live path hands over a partial set.
 */
data class ContinuousFaceHandoff(
    val face: Face,
    val colors: List<Color?>,
    val confidence: List<StickerConfidence>,
    val labs: List<Lab?>,
    val orientationLocked: Boolean,
) {
    init {
        require(colors.size == QuadObservation.CELLS) { "colors must have 9 entries, got ${colors.size}" }
        require(confidence.size == QuadObservation.CELLS) { "confidence must have 9 entries, got ${confidence.size}" }
        require(labs.size == QuadObservation.CELLS) { "labs must have 9 entries, got ${labs.size}" }
    }
}

/**
 * Typed domain handoff payload of a Quick Scan.
 *
 * When [globalAnchored] is true, every entry in [faces] is canonicalized to `Orientation.HOME`
 * (`U=WHITE, F=GREEN, R=RED, D=YELLOW, L=ORANGE, B=BLUE`) and [calibration] carries the six
 * self-calibrated center Labs once all six centers have been observed.
 */
data class ContinuousScanHandoff(
    val faces: Map<Face, ContinuousFaceHandoff>,
    val calibration: CalibrationCenters? = null,
    val globalAnchored: Boolean = true,
) {
    init {
        require(faces.all { (k, v) -> k == v.face }) { "face-key-mismatch" }
    }

    /** True when all 6 canonical faces are orientation-locked and have 9 confident non-null stickers. */
    val isComplete: Boolean
        get() =
            globalAnchored &&
                faces.size == Face.entries.size &&
                Face.entries.all { f ->
                    val fh = faces[f] ?: return@all false
                    fh.orientationLocked &&
                        fh.colors.none { it == null } &&
                        fh.confidence.all { it == StickerConfidence.CONFIDENT }
                }

    /**
     * 54 URFDLB stickers for seeding the Solve-tab Manual Editor (#321): confirmed confident stickers
     * are set; unmapped, unoriented, uncertain, or unanchored cells stay `null`.
     */
    fun toFallbackStickers(): List<Color?> {
        if (!globalAnchored || faces.isEmpty()) return List(Facelets.SIZE) { null }
        return List(Facelets.SIZE) { index ->
            val face = Face.entries[index / QuadObservation.CELLS]
            val cell = index % QuadObservation.CELLS
            val handoffFace = faces[face] ?: return@List null
            if (cell == CENTER_CELL) {
                Color.home(face)
            } else if (!handoffFace.orientationLocked) {
                null
            } else {
                handoffFace.colors[cell].takeIf { handoffFace.confidence[cell] == StickerConfidence.CONFIDENT }
            }
        }
    }

    companion object {
        private const val CENTER_CELL = 4
    }
}

/** Exported outcome of a Quick Scan session: the accepted cube, or nothing confirmed yet. */
sealed interface ContinuousScanExport {
    val handoff: ContinuousScanHandoff

    data class Complete(
        val state: CubeState,
        val facelets: Facelets,
        override val handoff: ContinuousScanHandoff,
    ) : ContinuousScanExport

    data class Partial(
        override val handoff: ContinuousScanHandoff,
    ) : ContinuousScanExport
}
