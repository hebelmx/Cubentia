package dev.cubentia.app.camera.replay

import dev.cubentia.app.camera.StickerCenterPeak
import dev.cubentia.app.camera.continuous.LiteRtStickerCenterDetector
import dev.cubentia.app.camera.continuous.StickerCenterModelContract
import dev.cubentia.app.camera.continuous.StickerCenterModelTransform
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionManifest
import dev.cubentia.domain.recognition.continuous.session.SessionGeometry

/**
 * GH #497: how the instrumented image replay reads a recorded session's stored model inputs, so that it decodes them as
 * the live pipeline did.
 */
internal object ContinuousImageReplay {
    /** Recording builds whose peaks the current decoder cannot reproduce, by commit prefix, with the reason. */
    private val EXCLUDED_BUILDS =
        mapOf(
            "b7db0fe5" to
                "recorded before 08d95086 (one peak per heatmap plateau in decodePeaks, Refs #435): " +
                "its recorded peaks include plateau duplicates the current decoder no longer emits",
        )

    /** Why a session recorded by [buildCommit] is left out of the image replay, or null when it is replayed. */
    fun exclusionReason(buildCommit: String): String? = EXCLUDED_BUILDS.entries.firstOrNull { buildCommit.startsWith(it.key) }?.value

    /**
     * Why the session of [manifest] is left out of the image replay, or null when it is replayed: its images are a blanked
     * repository copy (GH #498), not the detector's inputs, or its recording build is one [exclusionReason] names.
     */
    fun exclusionReason(manifest: ContinuousSessionManifest): String? =
        if (manifest.imagesBlankedOutsidePreview) BLANKED_COPY else exclusionReason(manifest.buildCommit)

    private const val BLANKED_COPY =
        "its images were blanked outside the preview for the repository (GH #498): they are not the detector inputs, " +
            "so replay the original recording"

    /** The session geometry in force at [frameIndex]: the latest change at or before it, else the manifest's first one. */
    fun geometryAt(
        manifest: ContinuousSessionManifest,
        frameIndex: Int,
    ): SessionGeometry? = manifest.geometryChanges.lastOrNull { it.frameIndex <= frameIndex }?.geometry ?: manifest.geometry

    /**
     * The letterbox of one stored model input ([rgb], packed, model-input square). A frame the detector read in full keeps
     * [geometry]'s black padding. A tracked-cube region (GH #407) is square and fills the input, and the recording does not
     * say which frame was one, so the pixels decide: the padding of [geometry] counts only when all of it is black.
     */
    fun letterboxOf(
        rgb: ByteArray,
        geometry: SessionGeometry?,
    ): StickerCenterModelTransform.LetterboxParams {
        val size = StickerCenterModelContract.INPUT_SIZE
        val filled = checkNotNull(StickerCenterModelTransform.letterbox(size, size))
        if (geometry == null) return filled
        val full = StickerCenterModelTransform.letterbox(geometry.uprightWidth, geometry.uprightHeight) ?: return filled
        if (full.padLeft == 0 && full.padTop == 0) return full
        for (y in 0 until size) {
            for (x in 0 until size) {
                val inside =
                    x >= full.padLeft && x < full.padLeft + full.resizedWidth &&
                        y >= full.padTop && y < full.padTop + full.resizedHeight
                if (inside) continue
                val i = (y * size + x) * 3
                if (rgb[i] != ZERO || rgb[i + 1] != ZERO || rgb[i + 2] != ZERO) return filled
            }
        }
        return full
    }

    /**
     * The peaks of one stored model input in model-input pixels, as a recording holds them: decoded like a live frame with
     * [letterboxOf], then mapped back with the session writer's upright × scale + pad.
     */
    fun peaks(
        detector: LiteRtStickerCenterDetector,
        rgb: ByteArray,
        geometry: SessionGeometry?,
        threshold: Float,
        maxPeaks: Int,
    ): List<StickerCenterPeak> {
        val letterbox = letterboxOf(rgb, geometry)
        return detector
            .detectModelInput(rgb, letterbox, threshold, maxPeaks)
            .peaks
            .map { it.copy(x = it.x * letterbox.scale + letterbox.padLeft, y = it.y * letterbox.scale + letterbox.padTop) }
    }

    private const val ZERO: Byte = 0
}
