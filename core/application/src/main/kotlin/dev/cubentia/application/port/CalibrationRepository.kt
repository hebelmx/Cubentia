package dev.cubentia.application.port

import dev.cubentia.domain.recognition.CalibrationCenters

interface CalibrationRepository {
    /**
     * The latest saved calibration, whatever its torch tag. Read only by the continuous Quick Scan's live fallback
     * (which uses it only while its tag equals the lit torch, AD-9) and by the calibration screen.
     */
    suspend fun load(): CalibrationLoad

    /**
     * The calibration that classifies stickers everywhere else (GH #501, PO decision 2026-12-03, AD-10): Quick Scan's
     * review and retakes when the scan's own six centres are not valid, its face-by-face hand-over, Case capture, the
     * Guided 6-face Scan and the partial Quick Check. It is the latest one unless that is tagged torch-on, else the
     * torch-off (or untagged) one it was saved over; none when only torch-on ones were saved.
     */
    suspend fun loadTorchless(): CalibrationLoad

    suspend fun save(calibration: CalibrationCenters): CalibrationWrite

    suspend fun reset(): CalibrationWrite
}

sealed interface CalibrationLoad {
    data class Loaded(
        val calibration: CalibrationCenters?,
    ) : CalibrationLoad

    data object Failed : CalibrationLoad
}

sealed interface CalibrationWrite {
    data object Saved : CalibrationWrite

    data object Rejected : CalibrationWrite

    data object Failed : CalibrationWrite
}
