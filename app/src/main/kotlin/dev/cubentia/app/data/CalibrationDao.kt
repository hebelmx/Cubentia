package dev.cubentia.app.data

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query

@Dao
interface CalibrationDao {
    /**
     * The latest saved calibration (row [ColorCalibrationEntity.LATEST_ID]): what the continuous Quick Scan's live
     * fallback and the calibration screen read.
     */
    @Query("SELECT * FROM color_calibration WHERE id = ${ColorCalibrationEntity.LATEST_ID}")
    suspend fun load(): ColorCalibrationEntity?

    /**
     * The calibration every other reader classifies with (GH #501, PO decision 2026-12-03): the latest one unless it is
     * tagged torch-on, else the torch-off one kept beside it (row [ColorCalibrationEntity.KEPT_TORCHLESS_ID]). An
     * untagged row reads as torch-off.
     */
    @Query("SELECT * FROM color_calibration WHERE torch_on IS NOT 1 ORDER BY id LIMIT 1")
    suspend fun loadTorchless(): ColorCalibrationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(entity: ColorCalibrationEntity)

    @Query("DELETE FROM color_calibration")
    suspend fun reset()
}
