package dev.cubentia.app.data

import android.app.Application
import androidx.room3.Room
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import dev.cubentia.application.port.CalibrationLoad
import dev.cubentia.application.port.CalibrationWrite
import dev.cubentia.application.preference.Preferences
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.Lab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RoomCalibrationRepositoryTest {
    @Test fun roundTripReplaceRestartResetAndFailures() =
        runBlocking {
            val app = RuntimeEnvironment.getApplication()
            val name = "calibration-restart.db"
            app.deleteDatabase(name)

            fun open() = Room.databaseBuilder<CubentiaDatabase>(app, name).setDriver(AndroidSQLiteDriver()).build()
            val initial = CalibrationCenters(Color.entries.associateWith { Lab(60.0, it.ordinal.toDouble(), 12.0) })
            val replacement = CalibrationCenters(Color.entries.associateWith { Lab(70.0, it.ordinal.toDouble(), 15.0) })
            val first = open()
            try {
                val repo = RoomCalibrationRepository(first)
                assertEquals(CalibrationLoad.Loaded(null), repo.load())
                assertEquals(CalibrationWrite.Saved, repo.save(initial))
                assertEquals(CalibrationLoad.Loaded(initial), repo.load())
                assertEquals(CalibrationWrite.Saved, repo.save(replacement))
                first.preferences().save(PreferencesEntity.of(Preferences.DEFAULT))
                first.checkpoints().replace(CheckpointEntity("LESSON", "kept"))
                first.progress().insert(
                    listOf(ProgressEventEntity(sessionId = "kept", revision = 1, type = "LESSON_COMPLETED", lessonId = "lesson", atMs = 0)),
                )
            } finally {
                first.close()
            }
            val second = open()
            val repo = RoomCalibrationRepository(second)
            try {
                assertEquals(CalibrationLoad.Loaded(replacement), repo.load())
                assertEquals(CalibrationWrite.Saved, repo.reset())
                assertEquals(CalibrationLoad.Loaded(null), repo.load())
                assertEquals(PreferencesEntity.of(Preferences.DEFAULT), second.preferences().load())
                assertEquals("kept", second.checkpoints().find("LESSON")?.payload)
                assertEquals(
                    "kept",
                    second
                        .progress()
                        .all()
                        .single()
                        .sessionId,
                )
            } finally {
                second.close()
                app.deleteDatabase(name)
            }
            assertEquals(CalibrationLoad.Failed, repo.load())
            assertEquals(CalibrationLoad.Failed, repo.loadTorchless())
            assertEquals(CalibrationWrite.Failed, repo.save(initial))
            assertEquals(CalibrationWrite.Failed, repo.reset())
        }

    @Test fun aTorchOnSaveKeepsTheTorchOffCalibrationItReplaces() =
        withRepository("calibration-kept.db") { _, repo ->
            // GH #501: both torch-off and untagged count as torch-less.
            listOf(false, null).forEach { tag ->
                val torchless = centers(60.0).copy(torchOn = tag)
                val lit = centers(70.0).copy(torchOn = true)
                val relit = centers(80.0).copy(torchOn = true)
                assertEquals(CalibrationWrite.Saved, repo.save(torchless))
                assertEquals(CalibrationLoad.Loaded(torchless), repo.loadTorchless())
                assertEquals(CalibrationWrite.Saved, repo.save(lit))
                assertEquals(CalibrationLoad.Loaded(lit), repo.load())
                assertEquals(CalibrationLoad.Loaded(torchless), repo.loadTorchless())
                // A torch-on save over a torch-on one keeps the torch-off one.
                assertEquals(CalibrationWrite.Saved, repo.save(relit))
                assertEquals(CalibrationLoad.Loaded(relit), repo.load())
                assertEquals(CalibrationLoad.Loaded(torchless), repo.loadTorchless())
            }
            // A torch-less save is both: the older kept one is never read behind it, and the next torch-on save over it
            // overwrites that one.
            listOf(false to 90.0, null to 95.0).forEach { (tag, lightness) ->
                val newer = centers(lightness).copy(torchOn = tag)
                assertEquals(CalibrationWrite.Saved, repo.save(newer))
                assertEquals(CalibrationLoad.Loaded(newer), repo.load())
                assertEquals(CalibrationLoad.Loaded(newer), repo.loadTorchless())
                val lit = centers(70.0).copy(torchOn = true)
                assertEquals(CalibrationWrite.Saved, repo.save(lit))
                assertEquals(CalibrationLoad.Loaded(lit), repo.load())
                assertEquals(CalibrationLoad.Loaded(newer), repo.loadTorchless())
            }
        }

    @Test fun onlyTorchOnSavesReadAsNoTorchlessCalibrationAndResetErasesBoth() =
        withRepository("calibration-torch-only.db") { _, repo ->
            assertEquals(CalibrationLoad.Loaded(null), repo.loadTorchless())
            assertEquals(CalibrationWrite.Saved, repo.save(centers(70.0).copy(torchOn = true)))
            assertEquals(CalibrationWrite.Saved, repo.save(centers(80.0).copy(torchOn = true)))
            assertEquals(CalibrationLoad.Loaded(null), repo.loadTorchless())
            assertEquals(CalibrationWrite.Saved, repo.save(centers(60.0)))
            assertEquals(CalibrationWrite.Saved, repo.save(centers(70.0).copy(torchOn = true)))
            assertEquals(CalibrationWrite.Saved, repo.reset())
            assertEquals(CalibrationLoad.Loaded(null), repo.load())
            assertEquals(CalibrationLoad.Loaded(null), repo.loadTorchless())
        }

    @Test fun aFailedSaveChangesNeitherRow() =
        withRepository("calibration-atomic.db") { database, repo ->
            val torchless = centers(60.0)
            val lit = centers(70.0).copy(torchOn = true)
            assertEquals(CalibrationWrite.Saved, repo.save(torchless))
            assertEquals(CalibrationWrite.Saved, repo.save(lit))
            val newer = centers(80.0)
            assertEquals(CalibrationWrite.Saved, repo.save(newer))
            // The write of the latest row fails, after the kept row has already been overwritten in the same save.
            database.execute(
                "CREATE TRIGGER refuse BEFORE INSERT ON color_calibration WHEN NEW.id = 1 BEGIN SELECT RAISE(ABORT, 'refused'); END",
            )
            assertEquals(CalibrationWrite.Failed, repo.save(centers(90.0).copy(torchOn = true)))
            assertEquals(CalibrationLoad.Loaded(newer), repo.load())
            assertEquals(60.0, database.keptLightness(), 0.0)
        }

    /** The kept row's white lightness, read directly: no repository read reaches it while the latest one is torch-less. */
    private suspend fun CubentiaDatabase.keptLightness(): Double =
        useWriterConnection {
            it.usePrepared("SELECT white_l FROM color_calibration WHERE id = 2") { row ->
                check(row.step())
                row.getDouble(0)
            }
        }

    private suspend fun CubentiaDatabase.execute(sql: String) = useWriterConnection { it.usePrepared(sql) { row -> row.step() } }

    private fun centers(lightness: Double) = CalibrationCenters(Color.entries.associateWith { Lab(lightness, it.ordinal.toDouble(), 12.0) })

    private fun withRepository(
        name: String,
        test: suspend (CubentiaDatabase, RoomCalibrationRepository) -> Unit,
    ) = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        app.deleteDatabase(name)
        val database = Room.databaseBuilder<CubentiaDatabase>(app, name).setDriver(AndroidSQLiteDriver()).build()
        try {
            test(database, RoomCalibrationRepository(database))
        } finally {
            database.close()
            app.deleteDatabase(name)
        }
    }

    @Test fun theTorchTagRoundTripsAndAnUntaggedCalibrationStaysUntagged() =
        runBlocking {
            // Story 10.21: the torch state lit when the calibration was saved persists; untagged reads back null (torch-off).
            val app = RuntimeEnvironment.getApplication()
            val name = "calibration-torch.db"
            app.deleteDatabase(name)
            val database = Room.databaseBuilder<CubentiaDatabase>(app, name).setDriver(AndroidSQLiteDriver()).build()
            try {
                val repo = RoomCalibrationRepository(database)
                val centers = CalibrationCenters(Color.entries.associateWith { Lab(60.0, it.ordinal.toDouble(), 12.0) })
                listOf(centers.copy(torchOn = true), centers.copy(torchOn = false), centers).forEach { saved ->
                    assertEquals(CalibrationWrite.Saved, repo.save(saved))
                    assertEquals(CalibrationLoad.Loaded(saved), repo.load())
                }
            } finally {
                database.close()
                app.deleteDatabase(name)
            }
        }
}
