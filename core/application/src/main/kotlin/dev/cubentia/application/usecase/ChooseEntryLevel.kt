package dev.cubentia.application.usecase

import dev.cubentia.application.port.AttemptLoad
import dev.cubentia.application.port.AttemptRepository
import dev.cubentia.application.port.ProgressLoad
import dev.cubentia.application.port.ProgressRecord
import dev.cubentia.application.port.ProgressRepository
import dev.cubentia.application.port.ProgressSave
import dev.cubentia.application.port.ProgressWrite
import dev.cubentia.application.session.AttemptRecord
import dev.cubentia.domain.content.MasteryThresholds
import dev.cubentia.domain.content.Stage
import dev.cubentia.domain.content.StageId
import dev.cubentia.domain.tutor.Mastery
import dev.cubentia.domain.tutor.ProgressEvent
import dev.cubentia.domain.tutor.StageProgress
import dev.cubentia.domain.tutor.StageStatus
import kotlin.time.Instant

/** The entry level a Learner who can already solve picks on "Where do you want to start?" (FR-4). */
enum class EntryLevel {
    /** Stages before *Last-layer orientation* are skipped; that Stage unlocks. */
    FIRST_TWO_LAYERS,

    /** Every Course Stage is skipped; the first 2-look Stage (*Faster last layer*) unlocks. */
    BEGINNER_METHOD,

    /** Every Course Stage and both 2-look Stages are skipped; the Learner continues in the Library. */
    TWO_LOOK,
}

/**
 * Single writer for [ProgressEvent.StageSkippedByChoice] (FR-4, FR-19, AD-10): only adds, never
 * downgrades. It skips only planned Stages that are `LOCKED` or `IN_PROGRESS` on the loaded log (with the
 * current-epoch mastered Stages of the freshly loaded attempts, so a `MASTERED` Stage is never skipped) and
 * unlocks the target Stage only while it is `LOCKED`; it never writes [ProgressEvent.ProgressReset]
 * and never touches Lesson completions, Checkpoints, attempts or Algorithm Statuses.
 */
class ChooseEntryLevel(
    private val repository: ProgressRepository,
    private val attempts: AttemptRepository,
) {
    suspend operator fun invoke(
        level: EntryLevel,
        courseStages: List<Stage>,
        twoLookStages: List<Stage>,
        thresholds: MasteryThresholds,
        at: Instant = Instant.fromEpochMilliseconds(0),
        sessionId: String = "",
        revision: Long = -1L,
    ): ProgressWrite {
        val plan =
            when (val planned = plan(level, courseStages, twoLookStages)) {
                is Plan.Ready -> planned
                is Plan.Missing -> return ProgressWrite.UnknownStage(planned.stageId)
            }
        val loaded =
            when (val result = repository.all()) {
                is ProgressLoad.Found -> result
                ProgressLoad.Failed -> return ProgressWrite.Failed
            }
        val existing = loaded.events
        val records =
            when (val result = attempts.all()) {
                is AttemptLoad.Found -> result.records
                AttemptLoad.Failed -> return ProgressWrite.Failed
            }
        val mastered = Mastery.masteredStages(courseStages + twoLookStages, records, existing, thresholds)
        val skippedEvents = newlySkipped(plan, existing, mastered).map { stage -> ProgressEvent.StageSkippedByChoice(stage.id, at) }
        val unlockedEvents =
            plan.target
                ?.takeIf { target -> StageProgress.status(target, plan.stages, existing, mastered) == StageStatus.LOCKED }
                ?.let { target -> listOf(ProgressEvent.StageUnlocked(target.id, at)) }
                .orEmpty()
        val newEvents = skippedEvents + unlockedEvents
        if (newEvents.isEmpty()) return ProgressWrite.Written(emptyList())
        val epoch = StageProgress.currentEpoch(existing)
        val actualSessionId = sessionId.ifEmpty { "entry-level:${level.name}:epoch-$epoch" }
        val actualRevision = if (revision >= 0L) revision else 0L
        val rows = newEvents.map { event -> ProgressRecord(actualSessionId, actualRevision, event) }
        return when (repository.append(rows)) {
            ProgressSave.Saved -> ProgressWrite.Written(newEvents)
            ProgressSave.Failed -> ProgressWrite.Failed
        }
    }

    private sealed interface Plan {
        data class Ready(
            val stages: List<Stage>,
            val skipped: List<Stage>,
            val target: Stage?,
        ) : Plan

        data class Missing(
            val stageId: StageId,
        ) : Plan
    }

    companion object {
        /**
         * The Stages choosing [level] would newly skip on [events] and [records]: the picker warns before it ends a live
         * Lesson in one of them (GH #556). Empty when a Stage the level needs is missing.
         */
        fun wouldSkip(
            level: EntryLevel,
            courseStages: List<Stage>,
            twoLookStages: List<Stage>,
            events: List<ProgressEvent>,
            records: List<AttemptRecord>,
            thresholds: MasteryThresholds,
        ): Set<StageId> {
            val plan = plan(level, courseStages, twoLookStages) as? Plan.Ready ?: return emptySet()
            val mastered = Mastery.masteredStages(courseStages + twoLookStages, records, events, thresholds)
            return newlySkipped(plan, events, mastered).mapTo(mutableSetOf()) { it.id }
        }

        private fun newlySkipped(
            plan: Plan.Ready,
            events: List<ProgressEvent>,
            mastered: Set<StageId>,
        ): List<Stage> =
            plan.skipped.filter { stage ->
                val status = StageProgress.status(stage, plan.stages, events, mastered)
                status == StageStatus.LOCKED || status == StageStatus.IN_PROGRESS
            }

        private fun plan(
            level: EntryLevel,
            course: List<Stage>,
            twoLook: List<Stage>,
        ): Plan =
            when (level) {
                EntryLevel.FIRST_TWO_LAYERS -> {
                    val targetIndex = course.indexOfFirst { it.id == LAST_LAYER_ORIENTATION }
                    if (targetIndex < 0) {
                        Plan.Missing(LAST_LAYER_ORIENTATION)
                    } else {
                        Plan.Ready(course, course.subList(0, targetIndex), course[targetIndex])
                    }
                }

                EntryLevel.BEGINNER_METHOD -> {
                    val target = twoLook.firstOrNull()
                    if (target == null) {
                        Plan.Missing(TWO_LOOK_PLACEHOLDER)
                    } else {
                        Plan.Ready(course + target, course, target)
                    }
                }

                EntryLevel.TWO_LOOK -> {
                    if (twoLook.isEmpty()) {
                        Plan.Missing(TWO_LOOK_PLACEHOLDER)
                    } else {
                        Plan.Ready(course + twoLook, course + twoLook, null)
                    }
                }
            }

        /** The Stage *I can solve the first two layers* unlocks. */
        val LAST_LAYER_ORIENTATION = StageId("stage-05-last-layer-orientation")

        /** Reported when no 2-look Stage is supplied. */
        private val TWO_LOOK_PLACEHOLDER = StageId("stage-08-two-look-oll")

        /** Uses a caller's in-memory progress when no persistent repository is configured. */
        fun inMemory(
            events: () -> List<ProgressEvent>,
            onWritten: (List<ProgressEvent>) -> Unit,
            attempts: () -> List<AttemptRecord> = { emptyList() },
        ): ChooseEntryLevel =
            ChooseEntryLevel(
                object : ProgressRepository {
                    override suspend fun all(): ProgressLoad = ProgressLoad.Found(events())

                    override suspend fun append(records: List<ProgressRecord>): ProgressSave {
                        onWritten(records.map { it.event })
                        return ProgressSave.Saved
                    }
                },
                object : AttemptRepository {
                    override suspend fun all(): AttemptLoad = AttemptLoad.Found(attempts())
                },
            )
    }
}
