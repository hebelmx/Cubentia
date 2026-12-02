package dev.cubentia.app.data

import android.app.Application
import androidx.room3.Room
import androidx.room3.withReadTransaction
import androidx.room3.withWriteTransaction
import androidx.sqlite.driver.AndroidSQLiteDriver
import dev.cubentia.application.port.AlgorithmStatusLoad
import dev.cubentia.application.port.AlgorithmStatusRecord
import dev.cubentia.application.port.AlgorithmStatusSave
import dev.cubentia.application.port.AlgorithmStatusWrite
import dev.cubentia.application.usecase.ResetProgress
import dev.cubentia.application.usecase.SetAlgorithmStatus
import dev.cubentia.domain.content.AlgorithmId
import dev.cubentia.domain.content.AlgorithmStatus
import dev.cubentia.domain.content.AlgorithmStatusEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RoomAlgorithmStatusRepositoryTest {
    private val id = AlgorithmId("a")
    private val at = Instant.fromEpochMilliseconds(0)

    private suspend fun scalar(
        db: CubentiaDatabase,
        sql: String,
    ): Long =
        db.withReadTransaction {
            usePrepared(sql) {
                it.step()
                it.getLong(0)
            }
        }

    @Test fun `events survive restart reset preserves rows and new writes use new epoch`() =
        runBlocking {
            val app = RuntimeEnvironment.getApplication()
            val name = "algorithm-status-restart.db"
            app.deleteDatabase(name)

            fun open() = Room.databaseBuilder<CubentiaDatabase>(app, name).setDriver(AndroidSQLiteDriver()).build()
            val first = open()
            try {
                val set = SetAlgorithmStatus(RoomAlgorithmStatusRepository(first))
                assertEquals(
                    AlgorithmStatusWrite.Written(AlgorithmStatusEvent(id, AlgorithmStatus.LEARNING, at)),
                    set(id, AlgorithmStatus.LEARNING, at, "run-1", 0L),
                )
                set(id, AlgorithmStatus.LEARNED, at, "run-1", 1L)
                first.algorithmStatuses().insert("run-1", 2L, "unknown", "FUTURE_STATUS", 0)
                assertEquals(3L, scalar(first, "SELECT COUNT(*) FROM algorithm_status_event"))
            } finally {
                first.close()
            }
            val db = open()
            try {
                val repo = RoomAlgorithmStatusRepository(db)
                assertEquals(mapOf(id to AlgorithmStatus.LEARNED), (repo.statuses().first() as AlgorithmStatusLoad.Loaded).statuses)
                ResetProgress(RoomProgressRepository(db))(at)
                assertEquals(emptyMap<AlgorithmId, AlgorithmStatus>(), (repo.statuses().first() as AlgorithmStatusLoad.Loaded).statuses)
                assertEquals(3L, scalar(db, "SELECT COUNT(*) FROM algorithm_status_event"))
                SetAlgorithmStatus(repo)(id, AlgorithmStatus.NOT_STARTED, at, "run-2", 0L)
                assertEquals(mapOf(id to AlgorithmStatus.NOT_STARTED), (repo.statuses().first() as AlgorithmStatusLoad.Loaded).statuses)
                assertEquals(1L, scalar(db, "SELECT epoch FROM algorithm_status_event ORDER BY seq DESC LIMIT 1"))
                db.withWriteTransaction {
                    usePrepared("DROP TABLE algorithm_status_event") {
                        it.step()
                        Unit
                    }
                }
                assertEquals(
                    AlgorithmStatusSave.Failed,
                    repo.append(AlgorithmStatusRecord("run-2", 1L, AlgorithmStatusEvent(id, AlgorithmStatus.LEARNING, at))),
                )
                assertEquals(AlgorithmStatusLoad.Failed, repo.statuses().first())
            } finally {
                db.close()
                app.deleteDatabase(name)
            }
        }

    @Test fun `replaying a command leaves one row while new commands still append`() =
        runBlocking {
            val db =
                Room
                    .inMemoryDatabaseBuilder<CubentiaDatabase>(RuntimeEnvironment.getApplication())
                    .setDriver(AndroidSQLiteDriver())
                    .build()
            try {
                val repo = RoomAlgorithmStatusRepository(db)
                val set = SetAlgorithmStatus(repo)
                val written = AlgorithmStatusWrite.Written(AlgorithmStatusEvent(id, AlgorithmStatus.LEARNING, at))
                assertEquals(written, set(id, AlgorithmStatus.LEARNING, at, "run", 0L))
                assertEquals(written, set(id, AlgorithmStatus.LEARNING, at, "run", 0L))
                assertEquals(1L, scalar(db, "SELECT COUNT(*) FROM algorithm_status_event"))

                ResetProgress(RoomProgressRepository(db))(at)
                set(id, AlgorithmStatus.LEARNING, at, "run", 0L)
                assertEquals(1L, scalar(db, "SELECT COUNT(*) FROM algorithm_status_event"))
                assertEquals(emptyMap<AlgorithmId, AlgorithmStatus>(), (repo.statuses().first() as AlgorithmStatusLoad.Loaded).statuses)

                set(id, AlgorithmStatus.LEARNED, at, "run", 1L)
                set(id, AlgorithmStatus.LEARNED, at, "next-run", 0L)
                assertEquals(3L, scalar(db, "SELECT COUNT(*) FROM algorithm_status_event"))
            } finally {
                db.close()
            }
        }

    @Test fun `failed status stream retries without completing and recovers after table returns`() =
        runBlocking {
            val db =
                Room
                    .inMemoryDatabaseBuilder<CubentiaDatabase>(RuntimeEnvironment.getApplication())
                    .setDriver(AndroidSQLiteDriver())
                    .build()
            try {
                val sql =
                    db.withReadTransaction {
                        usePrepared("SELECT sql FROM sqlite_master WHERE name = 'algorithm_status_event'") {
                            check(it.step())
                            it.getText(0)
                        }
                    }
                db.withWriteTransaction {
                    usePrepared("DROP TABLE algorithm_status_event") {
                        it.step()
                        Unit
                    }
                }
                val failed = CompletableDeferred<Unit>()
                val recovered = CompletableDeferred<Unit>()
                val job =
                    launch {
                        RoomAlgorithmStatusRepository(db).statuses().collect { load ->
                            when (load) {
                                AlgorithmStatusLoad.Failed -> failed.complete(Unit)
                                is AlgorithmStatusLoad.Loaded -> recovered.complete(Unit)
                            }
                        }
                    }
                try {
                    withTimeout(10000) {
                        failed.await()
                        org.junit.Assert.assertTrue(job.isActive)
                        db.withWriteTransaction {
                            usePrepared(sql) {
                                it.step()
                                Unit
                            }
                        }
                        recovered.await()
                        org.junit.Assert.assertTrue(job.isActive)
                    }
                } finally {
                    job.cancel()
                    job.join()
                }
            } finally {
                db.close()
            }
        }

    @Test fun `flow observes both status writes and progress resets`() =
        runBlocking {
            val db =
                Room
                    .inMemoryDatabaseBuilder<CubentiaDatabase>(RuntimeEnvironment.getApplication())
                    .setDriver(AndroidSQLiteDriver())
                    .build()
            try {
                val repo = RoomAlgorithmStatusRepository(db)
                val initial = CompletableDeferred<Unit>()
                val changed = CompletableDeferred<Unit>()
                val reset = CompletableDeferred<Unit>()
                val job =
                    launch {
                        var index = 0
                        repo.statuses().take(3).collect { load ->
                            val map = (load as AlgorithmStatusLoad.Loaded).statuses
                            when (index++) {
                                0 -> {
                                    assertEquals(emptyMap<AlgorithmId, AlgorithmStatus>(), map)
                                    initial.complete(Unit)
                                }

                                1 -> {
                                    assertEquals(mapOf(id to AlgorithmStatus.LEARNING), map)
                                    changed.complete(Unit)
                                }

                                2 -> {
                                    assertEquals(emptyMap<AlgorithmId, AlgorithmStatus>(), map)
                                    reset.complete(Unit)
                                }
                            }
                        }
                    }
                withTimeout(10000) {
                    initial.await()
                    SetAlgorithmStatus(repo)(id, AlgorithmStatus.LEARNING, at, "run", 0L)
                    changed.await()
                    ResetProgress(RoomProgressRepository(db))(at)
                    reset.await()
                    job.join()
                }
            } finally {
                db.close()
            }
        }
}
