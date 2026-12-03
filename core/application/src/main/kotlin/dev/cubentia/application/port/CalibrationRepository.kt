package dev.cubentia.application.port

import dev.cubentia.domain.recognition.CalibrationCenters

interface CalibrationRepository {
    /** The latest saved calibration. */
    suspend fun load(): CalibrationLoad

    /**
     * The calibration the Guided 6-face Scan and the partial Quick Check read (GH #501, AD-10): the latest one unless it
     * is tagged torch-on, else the torch-off (or untagged) one it was saved over; none when only torch-on ones were saved.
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
