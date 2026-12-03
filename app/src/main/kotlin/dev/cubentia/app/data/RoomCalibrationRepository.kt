package dev.cubentia.app.data

import androidx.room3.withWriteTransaction
import dev.cubentia.application.port.CalibrationLoad
import dev.cubentia.application.port.CalibrationRepository
import dev.cubentia.application.port.CalibrationWrite
import dev.cubentia.domain.recognition.CalibrationCenters
import kotlinx.coroutines.CancellationException

class RoomCalibrationRepository(
    private val database: CubentiaDatabase,
) : CalibrationRepository {
    override suspend fun load(): CalibrationLoad = read { database.calibration().load() }

    override suspend fun loadTorchless(): CalibrationLoad = read { database.calibration().loadTorchless() }

    /**
     * GH #501: a torch-on save over a torch-off (or untagged) calibration copies that one to the kept row first, in one
     * transaction, so a failed save changes nothing. Nothing is deleted (AD-10): an older kept row stays unread while the
     * latest one is torch-less, and the next torch-on save over it overwrites it.
     */
    override suspend fun save(calibration: CalibrationCenters): CalibrationWrite =
        attempt {
            database.withWriteTransaction {
                val dao = database.calibration()
                if (calibration.torchOn == true) {
                    dao
                        .load()
                        ?.takeIf { it.torchOn != true }
                        ?.let { dao.save(it.copy(id = ColorCalibrationEntity.KEPT_TORCHLESS_ID)) }
                }
                dao.save(ColorCalibrationEntity.of(calibration))
            }
        }

    override suspend fun reset(): CalibrationWrite = attempt { database.calibration().reset() }

    private suspend fun read(row: suspend () -> ColorCalibrationEntity?): CalibrationLoad =
        try {
            CalibrationLoad.Loaded(row()?.calibration())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            CalibrationLoad.Failed
        }

    private suspend fun attempt(block: suspend () -> Unit): CalibrationWrite =
        try {
            block()
            CalibrationWrite.Saved
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            CalibrationWrite.Failed
        }
}
