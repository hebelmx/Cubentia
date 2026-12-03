package dev.cubentia.app.data

import android.app.Application
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import dev.cubentia.app.random.KotlinRandomSource
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.session.TickingClock
import dev.cubentia.application.port.CheckpointLoad
import dev.cubentia.application.port.CheckpointRepository
import dev.cubentia.application.port.CheckpointSave
import dev.cubentia.application.port.ProgressLoad
import dev.cubentia.application.port.ProgressRecord
import dev.cubentia.application.port.ProgressRepository
import dev.cubentia.application.port.ProgressSave
import dev.cubentia.application.session.Checkpoint
import dev.cubentia.application.session.CubeMode
import dev.cubentia.application.session.SessionEvent
import dev.cubentia.application.session.SessionKind
import dev.cubentia.application.session.SessionSnapshot
import dev.cubentia.application.session.SessionState
import dev.cubentia.application.session.SyncState
import dev.cubentia.application.session.reduce
import dev.cubentia.application.usecase.EntryLevel
import dev.cubentia.application.usecase.StagePractice
import dev.cubentia.domain.content.ContentBundle
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.content.FaceletString
import dev.cubentia.domain.content.Lesson
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.text.Text
import dev.cubentia.domain.tutor.ProgressEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.random.Random
import kotlin.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SessionHostCheckpointTest {
    @Test fun boundaryAndRestartMatrix() =
        runBlocking {
            val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
            val lesson =
                bundle.stages
                    .first()
                    .lessons
                    .first()
            val context = RuntimeEnvironment.getApplication()
            for (scenario in listOf(
                "same",
                "revision",
                "stage",
                "missing",
                "missing-stage",
                "playback",
                "kept",
                "corrupt",
                "decoded-invalid-history",
            )) {
                val name = "checkpoint-${java.util.UUID.randomUUID()}.db"

                fun database() = Room.databaseBuilder<CubentiaDatabase>(context, name).setDriver(AndroidSQLiteDriver()).build()
                var db = database()
                var writer = SerialWriter()
                try {
                    var repo = RoomCheckpointRepository(db)
                    val host =
                        SessionHost(
                            TickingClock(),
                            Dispatchers.Default.limitedParallelism(1),
                            RoomSessionSnapshotRepository(db),
                            writer,
                            checkpoints = repo,
                        )
                    host.restore(bundle)
                    host.dispatch { SessionEvent.LessonStarted(lesson, bundle.tutorConfig, it, true) }
                    for (move in (
                        Notation.parse(
                            lesson.demonstration,
                        ) as NotationResult.Parsed
                    ).moves) {
                        host.dispatch { SessionEvent.MoveCommitted(move, it) }
                    }
                    writer.flush()
                    val saved = (repo.find(SessionKind.LESSON) as CheckpointLoad.Found).checkpoint
                    assertEquals(
                        FaceletString.encode(
                            host.state.value.checkpoint!!
                                .state
                                .toFacelets(),
                        ),
                        saved.cube,
                    )
                    assertEquals(CheckpointPayload.encode(saved), db.checkpoints().find("LESSON")!!.payload)
                    if (scenario == "stage") repo.save(saved.copy(stageId = "old-stage"))
                    // Keep the old snapshot for the revision-change case; otherwise force fallback by removing it.
                    // "kept" keeps a usable snapshot; "corrupt" keeps an unreadable one, so its read fails.
                    if (scenario != "revision" && scenario != "kept") {
                        val sql =
                            if (scenario ==
                                "corrupt"
                            ) {
                                "UPDATE session_snapshot SET payload = 'broken'"
                            } else {
                                "DELETE FROM session_snapshot"
                            }
                        writer.read {
                            AndroidSQLiteDriver().open(context.getDatabasePath(name).path).use { connection ->
                                connection.prepare(sql).use { it.step() }
                            }
                        }
                    }
                    if (scenario == "decoded-invalid-history" || scenario == "playback") {
                        val snapshot = checkNotNull(SessionSnapshot.of(host.state.value, "invalid-history", bundle.contentRevision))
                        writer.read { RoomSessionSnapshotRepository(db).save(snapshot.copy(done = "invalid")) }
                    }
                    if (scenario == "playback") {
                        val playback =
                            reduce(
                                SessionState.IDLE,
                                SessionEvent.SolvePlaybackStarted(CubeState.SOLVED, emptyList(), Instant.fromEpochMilliseconds(0)),
                            ).state
                        writer.read { RoomSessionSnapshotRepository(db).save(checkNotNull(SessionSnapshot.of(playback, "playback", null))) }
                    }
                    writer.close()
                    db.close()
                    db = database()
                    writer = SerialWriter()
                    repo = RoomCheckpointRepository(db)
                    var reads = 0
                    val events = java.util.concurrent.CopyOnWriteArrayList<SessionEvent>()
                    val counting =
                        object : CheckpointRepository {
                            override suspend fun clear() = dev.cubentia.application.port.CheckpointSave.Saved

                            override suspend fun save(checkpoint: Checkpoint) = repo.save(checkpoint)

                            override suspend fun find(kind: SessionKind): CheckpointLoad {
                                reads++
                                return repo.find(kind)
                            }
                        }
                    val restored =
                        SessionHost(
                            TickingClock(),
                            Dispatchers.Default.limitedParallelism(1),
                            RoomSessionSnapshotRepository(db),
                            writer,
                            checkpoints = counting,
                            reduced = { events.add(it) },
                        )
                    val content =
                        when (scenario) {
                            "revision" -> {
                                bundle.copy(contentRevision = "updated")
                            }

                            "missing" -> {
                                val stage = bundle.stages.first()
                                check(stage.lessons.size > 1) { "the first Stage needs a second Lesson to replace the removed one" }
                                bundle.copy(stages = listOf(stage.copy(lessons = stage.lessons.drop(1))) + bundle.stages.drop(1))
                            }

                            "missing-stage" -> {
                                bundle.copy(stages = emptyList())
                            }

                            else -> {
                                bundle
                            }
                        }
                    restored.restore(content)
                    restored.awaitRestored()
                    val state = restored.state.value
                    if (scenario == "missing-stage") {
                        assertSame(SessionState.IDLE, state)
                    } else {
                        assertEquals(saved.cube, FaceletString.encode(state.virtual.toFacelets()))
                        assertEquals(saved.teachingMode, state.teachingMode)
                        assertTrue(state.adaptiveAssistance)
                        assertFalse(state.history.canRedo)
                        if (scenario == "same" || scenario == "kept" || scenario == "corrupt" || scenario == "decoded-invalid-history" ||
                            scenario == "playback"
                        ) {
                            assertEquals(Text("msg.lesson.resumed"), state.restoreNote)
                            assertEquals(saved.history, Notation.format(state.history.done))
                        } else {
                            assertEquals(Text("msg.lesson.updated"), state.restoreNote)
                            assertTrue(state.history.done.isEmpty())
                            assertEquals(state.virtual, state.entry)
                            val expected =
                                if (scenario == "missing") {
                                    content.stages
                                        .first()
                                        .lessons
                                        .first()
                                        .id
                                } else {
                                    lesson.id
                                }
                            assertEquals(expected, state.lesson!!.id)
                            writer.flush()
                            assertEquals(
                                content.contentRevision,
                                (repo.find(SessionKind.LESSON) as CheckpointLoad.Found).checkpoint.contentRevision,
                            )
                        }
                    }
                    assertEquals(if (scenario == "kept") 0 else 1, reads)
                    assertEquals(
                        scenario == "kept" || scenario == "decoded-invalid-history",
                        events.any { it is SessionEvent.SessionRestored },
                    )
                    assertEquals(scenario == "corrupt", events.any { it is SessionEvent.SnapshotLoadFailed })
                } finally {
                    writer.close()
                    db.close()
                    context.deleteDatabase(name)
                }
            }
        }

    @Test fun endingSolveReadsQueuedCheckpointAndDropsLaterMoves() =
        runBlocking {
            val bundle =
                dev.cubentia.app.session
                    .testBundle(
                        dev.cubentia.app.session
                            .twoStepLesson(),
                    )
            val lesson =
                bundle.stages
                    .first()
                    .lessons
                    .first()
            val context = RuntimeEnvironment.getApplication()
            val db = Room.inMemoryDatabaseBuilder<CubentiaDatabase>(context).setDriver(AndroidSQLiteDriver()).build()
            val writer = SerialWriter()
            try {
                val host =
                    SessionHost(
                        TickingClock(),
                        Dispatchers.Default.limitedParallelism(1),
                        RoomSessionSnapshotRepository(db),
                        writer,
                        checkpoints = RoomCheckpointRepository(db),
                    )
                host.restore(bundle)
                host.dispatch { SessionEvent.LessonStarted(lesson, bundle.tutorConfig, it) }
                val moves = (Notation.parse(lesson.demonstration) as NotationResult.Parsed).moves
                host.dispatch { SessionEvent.MoveCommitted(moves.first(), it) }
                val checkpoint = host.state.value.checkpoint!!
                host.dispatch { SessionEvent.MoveCommitted((Notation.parse("R") as NotationResult.Parsed).moves.single(), it) }
                host.dispatch { SessionEvent.SolvePlaybackStarted(CubeState.SOLVED, emptyList(), it) }
                host.endSolve(bundle)
                val resumed = host.state.value
                assertEquals(SessionKind.LESSON, resumed.kind)
                assertEquals(checkpoint, resumed.history)
                assertEquals(checkpoint.state, resumed.virtual)
                assertEquals(Text("msg.lesson.resumed"), resumed.restoreNote)
                assertTrue(resumed.attemptOpen)
                writer.flush()
                val rows = db.attempts().all()
                assertEquals(listOf("STARTED", "ENDED", "STARTED"), rows.map { it.event })
                assertEquals("ABANDONED", rows[1].outcome)
                assertEquals(rows[0].sessionId, rows[1].sessionId)
                assertFalse(rows[1].sessionId == rows[2].sessionId)
            } finally {
                writer.close()
                db.close()
            }
        }

    @Test fun suspendWithSolvePlaybackAndResumePhysicalLesson() =
        runBlocking {
            val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
            val lesson =
                bundle.stages
                    .first()
                    .lessons
                    .first()
            val context = RuntimeEnvironment.getApplication()
            val db = Room.inMemoryDatabaseBuilder<CubentiaDatabase>(context).setDriver(AndroidSQLiteDriver()).build()
            val writer = SerialWriter()
            try {
                val host =
                    SessionHost(
                        TickingClock(),
                        Dispatchers.Default.limitedParallelism(1),
                        RoomSessionSnapshotRepository(db),
                        writer,
                        checkpoints = RoomCheckpointRepository(db),
                    )
                host.restore(bundle)
                host.dispatch { SessionEvent.LessonStarted(lesson, bundle.tutorConfig, it) }
                host.dispatch { SessionEvent.ModeSwitched(CubeMode.PHYSICAL, it) }
                host.dispatch { SessionEvent.PhysicalConfirmed(null, it) }
                val moves = (Notation.parse(lesson.demonstration) as NotationResult.Parsed).moves
                host.dispatch { SessionEvent.PhysicalConfirmed(moves.first(), it) }
                writer.flush()

                val saved = db.checkpoints().find("LESSON")
                org.junit.Assert.assertNotNull(saved)
                val decoded = CheckpointPayload.decode(saved!!.payload)
                assertEquals(CubeMode.PHYSICAL, decoded.mode)

                val checkpoint = host.state.value.checkpoint!!
                host.dispatch { SessionEvent.SolvePlaybackStarted(CubeState.SOLVED, emptyList(), it) }
                host.endSolve(bundle)

                val resumed = host.state.value
                assertEquals(SessionKind.LESSON, resumed.kind)
                assertEquals(CubeMode.PHYSICAL, resumed.mode)
                assertEquals(SyncState.PHYSICAL_AWAITING_CONFIRM, resumed.syncState)
                assertEquals(checkpoint.state, resumed.expected)
                assertEquals(checkpoint.state, resumed.virtual)
                org.junit.Assert.assertNull(resumed.observed)
                assertEquals(Text("msg.lesson.resumed"), resumed.restoreNote)
                assertFalse(resumed.history.canRedo)
            } finally {
                writer.close()
                db.close()
            }
        }

    @Test fun modeSwitchPersistsPhysicalCheckpointWithoutMovingTheBoundary() =
        runBlocking {
            val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
            val lesson =
                bundle.stages
                    .first()
                    .lessons
                    .first()
            val context = RuntimeEnvironment.getApplication()
            val db = Room.inMemoryDatabaseBuilder<CubentiaDatabase>(context).setDriver(AndroidSQLiteDriver()).build()
            val writer = SerialWriter()
            try {
                val host =
                    SessionHost(
                        TickingClock(),
                        Dispatchers.Default.limitedParallelism(1),
                        RoomSessionSnapshotRepository(db),
                        writer,
                        checkpoints = RoomCheckpointRepository(db),
                    )
                host.restore(bundle)
                host.dispatch { SessionEvent.LessonStarted(lesson, bundle.tutorConfig, it) }
                val boundary = host.state.value.checkpoint!!
                host.dispatch { SessionEvent.ModeSwitched(CubeMode.PHYSICAL, it) }
                assertEquals(boundary, host.state.value.checkpoint)
                writer.flush()
                assertEquals(CubeMode.PHYSICAL, CheckpointPayload.decode(db.checkpoints().find("LESSON")!!.payload).mode)

                // No Objective boundary between the switch and the Solve: the stored mode alone resumes physical.
                host.dispatch { SessionEvent.SolvePlaybackStarted(CubeState.SOLVED, emptyList(), it) }
                host.endSolve(bundle)

                val resumed = host.state.value
                assertEquals(SessionKind.LESSON, resumed.kind)
                assertEquals(SyncState.PHYSICAL_AWAITING_CONFIRM, resumed.syncState)
                assertEquals(boundary.state, resumed.expected)
            } finally {
                writer.close()
                db.close()
            }
        }

    @Test fun restorePhysicalSnapshotAfterProcessDeath() =
        runBlocking {
            val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
            val lesson =
                bundle.stages
                    .first()
                    .lessons
                    .first()
            val context = RuntimeEnvironment.getApplication()
            val name = "snapshot-physical-${java.util.UUID.randomUUID()}.db"

            fun database() = Room.databaseBuilder<CubentiaDatabase>(context, name).setDriver(AndroidSQLiteDriver()).build()
            var db = database()
            var writer = SerialWriter()
            try {
                val host =
                    SessionHost(
                        TickingClock(),
                        Dispatchers.Default.limitedParallelism(1),
                        RoomSessionSnapshotRepository(db),
                        writer,
                        checkpoints = RoomCheckpointRepository(db),
                    )
                host.restore(bundle)
                host.dispatch { SessionEvent.LessonStarted(lesson, bundle.tutorConfig, it) }
                host.dispatch { SessionEvent.ModeSwitched(CubeMode.PHYSICAL, it) }
                host.dispatch { SessionEvent.PhysicalConfirmed(null, it) }
                val moves = (Notation.parse(lesson.demonstration) as NotationResult.Parsed).moves
                host.dispatch { SessionEvent.PhysicalConfirmed(moves.first(), it) }
                writer.flush()

                val snapshotRow = db.snapshots().find("LESSON")
                org.junit.Assert.assertNotNull(snapshotRow)
                val snapshot = SnapshotPayload.decode(snapshotRow!!.payload)
                assertEquals(CubeMode.PHYSICAL, snapshot.mode)

                writer.close()
                db.close()

                db = database()
                writer = SerialWriter()
                val restoredHost =
                    SessionHost(
                        TickingClock(),
                        Dispatchers.Default.limitedParallelism(1),
                        RoomSessionSnapshotRepository(db),
                        writer,
                        checkpoints = RoomCheckpointRepository(db),
                    )
                restoredHost.restore(bundle)
                restoredHost.awaitRestored()

                val state = restoredHost.state.value
                assertEquals(SessionKind.LESSON, state.kind)
                assertEquals(CubeMode.PHYSICAL, state.mode)
                assertEquals(SyncState.PHYSICAL_AWAITING_CONFIRM, state.syncState)
                org.junit.Assert.assertNull(state.observed)
                assertEquals(Text("msg.lesson.resumed"), state.restoreNote)
            } finally {
                writer.close()
                db.close()
            }
        }

    @Test fun endingSolveWithoutCheckpointStaysIdle() =
        runBlocking {
            val bundle =
                dev.cubentia.app.session
                    .testBundle()
            val host = SessionHost(TickingClock(), Dispatchers.Default.limitedParallelism(1))
            host.dispatch { SessionEvent.SolvePlaybackStarted(CubeState.SOLVED, emptyList(), it) }
            host.endSolve(bundle)
            assertFalse(host.state.value.isActive)
        }

    @Test fun failedAndThrowingRepositoriesDispatchFailureEvents() =
        runBlocking {
            val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
            for (throws in listOf(false, true)) {
                val events = java.util.concurrent.CopyOnWriteArrayList<SessionEvent>()
                val repo =
                    object : CheckpointRepository {
                        override suspend fun clear() = dev.cubentia.application.port.CheckpointSave.Saved

                        override suspend fun save(checkpoint: Checkpoint): CheckpointSave {
                            if (throws) error("save")
                            return CheckpointSave.Failed
                        }

                        override suspend fun find(kind: SessionKind): CheckpointLoad {
                            if (throws) error("load")
                            return CheckpointLoad.Failed
                        }
                    }
                val writer = SerialWriter()
                try {
                    val host =
                        SessionHost(
                            TickingClock(),
                            Dispatchers.Default.limitedParallelism(1),
                            writer = writer,
                            reduced = { events.add(it) },
                            checkpoints = repo,
                        )
                    host.restore(bundle)
                    host.awaitRestored()
                    host.dispatch { SessionEvent.SolvePlaybackStarted(CubeState.SOLVED, emptyList(), it) }
                    events.clear()
                    host.endSolve(bundle)
                    assertFalse(host.state.value.isActive)
                    assertTrue(events.any { it is SessionEvent.CheckpointLoadFailed })
                    host.dispatch {
                        SessionEvent.LessonStarted(
                            bundle.stages
                                .first()
                                .lessons
                                .first(),
                            bundle.tutorConfig,
                            it,
                        )
                    }
                    writer.flush()
                    assertTrue(events.any { it is SessionEvent.CheckpointSaveFailed })
                    assertTrue(host.state.value.isActive)
                } finally {
                    writer.close()
                }
            }
        }

    // GH #503: the whole-Course check and choosing a level, over a Lesson that is live.

    /** One app process's Checkpoint row and progress log; [newHost] reads them as a process start does. */
    private class Store {
        var checkpoint: Checkpoint? = null
        val records = mutableListOf<ProgressRecord>()
        var failAppend = false
        val clock = TickingClock()
        val writers = mutableListOf<SerialWriter>()
        val checkpoints =
            object : CheckpointRepository {
                override suspend fun clear(): CheckpointSave {
                    checkpoint = null
                    return CheckpointSave.Saved
                }

                override suspend fun save(checkpoint: Checkpoint): CheckpointSave {
                    this@Store.checkpoint = checkpoint
                    return CheckpointSave.Saved
                }

                override suspend fun find(kind: SessionKind): CheckpointLoad =
                    checkpoint?.let { CheckpointLoad.Found(it) } ?: CheckpointLoad.None
            }
        private val progress =
            object : ProgressRepository {
                override suspend fun all(): ProgressLoad = ProgressLoad.Found(records.map { it.event }, records.toList())

                override suspend fun append(records: List<ProgressRecord>): ProgressSave {
                    if (failAppend) return ProgressSave.Failed
                    this@Store.records += records
                    return ProgressSave.Saved
                }
            }

        suspend fun newHost(bundle: ContentBundle): SessionHost {
            val writer = SerialWriter().also { writers += it }
            val host =
                SessionHost(
                    clock,
                    Dispatchers.Default.limitedParallelism(1),
                    writer = writer,
                    checkpoints = checkpoints,
                    progress = progress,
                )
            host.restore(bundle)
            return host
        }
    }

    private fun withStore(block: suspend (Store, ContentBundle) -> Unit) =
        runBlocking {
            val store = Store()
            try {
                block(store, (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle)
            } finally {
                store.writers.forEach { it.close() }
            }
        }

    private suspend fun SessionHost.openPhysical(
        lesson: Lesson,
        bundle: ContentBundle,
        kind: SessionKind = SessionKind.LESSON,
    ) {
        dispatch { SessionEvent.LessonStarted(lesson, bundle.tutorConfig, it, kind = kind) }
        dispatch { SessionEvent.ModeSwitched(CubeMode.PHYSICAL, it) }
        dispatch { SessionEvent.PhysicalConfirmed(null, it) }
    }

    private suspend fun SessionHost.openCheck(bundle: ContentBundle) {
        val check = StagePractice(KotlinRandomSource(Random(1))).courseSkipCheckLesson()
        dispatch { SessionEvent.PracticeStarted(check, bundle.tutorConfig, it) }
    }

    private suspend fun SessionHost.choose(
        level: EntryLevel,
        bundle: ContentBundle,
    ) = chooseEntryLevel(level, bundle.stages, bundle.twoLookStages, bundle.tutorConfig.mastery)

    private fun assertResumed(
        host: SessionHost,
        lesson: Lesson,
    ) {
        val state = host.state.value
        assertEquals(SessionKind.LESSON, state.kind)
        assertEquals(lesson.id, state.lesson?.id)
        assertEquals(SyncState.PHYSICAL_AWAITING_CONFIRM, state.syncState)
    }

    @Test fun givingUpTheCourseCheckResumesTheLessonItReplaced() =
        withStore { store, bundle ->
            val lesson = bundle.stages[0].lessons.first()
            val host = store.newHost(bundle)
            host.openPhysical(lesson, bundle)
            host.openCheck(bundle)

            host.endCheck(bundle)

            assertResumed(host, lesson)
        }

    @Test fun passingTheCourseCheckDoesNotResumeALessonWhoseStageThePassSkipped() =
        withStore { store, bundle ->
            val host = store.newHost(bundle)
            host.openPhysical(bundle.stages[0].lessons.first(), bundle)
            host.openCheck(bundle)

            host.endCheck(bundle, bundle.stages.map { it.id })

            assertNull(host.state.value.kind)
            assertEquals(bundle.stages.size, store.records.count { it.event is ProgressEvent.StageSkippedByCheck })
            // Nor does a later process or a later end of a Solution Playback offer it.
            val next = store.newHost(bundle)
            next.endSolve(bundle)
            assertNull(next.state.value.kind)
        }

    @Test fun choosingAHigherLevelEndsALiveLessonInANewlySkippedStageForGood() =
        withStore { store, bundle ->
            val host = store.newHost(bundle)
            host.openPhysical(bundle.stages[0].lessons.first(), bundle)

            assertTrue(host.choose(EntryLevel.FIRST_TWO_LAYERS, bundle))

            assertNull(host.state.value.kind)
            host.endCheck(bundle)
            assertNull(host.state.value.kind)
            val next = store.newHost(bundle)
            next.endSolve(bundle)
            assertNull(next.state.value.kind)
        }

    @Test fun choosingALevelThatSkipsA2LookStageEndsItsLiveLesson() =
        withStore { store, bundle ->
            val host = store.newHost(bundle)
            host.openPhysical(
                bundle.twoLookStages
                    .first()
                    .lessons
                    .first(),
                bundle,
                SessionKind.TWO_LOOK,
            )

            assertTrue(host.choose(EntryLevel.TWO_LOOK, bundle))

            assertNull(host.state.value.kind)
        }

    @Test fun aLessonOutsideTheSkippedStagesSurvivesAndAFailedWriteLeavesTheSessionAlone() =
        withStore { store, bundle ->
            val later = bundle.stages[4].lessons.first()
            val host = store.newHost(bundle)
            host.openPhysical(later, bundle)
            assertTrue(host.choose(EntryLevel.FIRST_TWO_LAYERS, bundle))
            assertEquals(
                later.id,
                host.state.value.lesson
                    ?.id,
            )

            store.failAppend = true
            val before = host.state.value
            assertFalse(host.choose(EntryLevel.BEGINNER_METHOD, bundle))
            assertSame(before, host.state.value)
        }

    @Test fun aLessonPlacedPastIsNotResumed() =
        withStore { store, bundle ->
            val host = store.newHost(bundle)
            host.openPhysical(bundle.stages[0].lessons.first(), bundle)

            assertTrue(host.placeFromScan(bundle.stages[2].id, bundle.stages))

            assertTrue(store.records.any { (it.event as? ProgressEvent.StageSkippedByPlacement)?.stageId == bundle.stages[0].id })
            assertEquals(bundle.stages[0].id.value, store.checkpoint?.stageId)
            val next = store.newHost(bundle)
            next.endSolve(bundle)
            assertNull(next.state.value.kind)
        }

    @Test fun aLessonRevisitedAfterItsStageWasSkippedIsResumedAgain() =
        withStore { store, bundle ->
            val lesson = bundle.stages[0].lessons.first()
            val host = store.newHost(bundle)
            assertTrue(host.choose(EntryLevel.FIRST_TWO_LAYERS, bundle))
            host.openPhysical(lesson, bundle)
            host.openCheck(bundle)

            host.endCheck(bundle)

            assertResumed(host, lesson)
        }
}
