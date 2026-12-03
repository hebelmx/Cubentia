package dev.cubentia.domain.tutor

import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class TwoLookMasteryTest {
    private val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
    private val attempt = StageAttempt("practice-two-look", hints = 0, errors = 0, at = Instant.fromEpochMilliseconds(10))

    private fun progress(
        attempts: List<MasteryAttempt> = emptyList(),
        events: List<ProgressEvent> = emptyList(),
    ) = TwoLookMastery.evaluate(bundle.twoLookStages, attempts, events, 2)

    @Test fun `status order is mastered then completed then in progress`() {
        assertEquals(StageStatus.IN_PROGRESS, progress().status)
        val done = bundle.twoLookStages.flatMap { it.lessons }.map { ProgressEvent.LessonCompleted(it.id) }
        assertEquals(StageStatus.COMPLETED, progress(events = done).status)
        assertEquals(1, progress(listOf(attempt), done).qualifyingSolves)
        assertEquals(StageStatus.COMPLETED, progress(listOf(attempt), done).status)
        assertEquals(StageStatus.IN_PROGRESS, progress(listOf(attempt, attempt)).status)
        assertFalse(progress(listOf(attempt, attempt)).mastered)
        assertTrue(progress(listOf(attempt, attempt), done).mastered)
    }

    @Test fun `the summary reads skipped only when every two look stage is skipped`() {
        val (oll, pll) = bundle.twoLookStages.map { it.id }
        val chosen = listOf(ProgressEvent.StageSkippedByChoice(oll), ProgressEvent.StageSkippedByChoice(pll))
        assertEquals(StageStatus.SKIPPED, progress(events = chosen).status)
        assertFalse(progress(events = chosen).completed)
        val placed = listOf(ProgressEvent.StageSkippedByPlacement(oll), ProgressEvent.StageSkippedByPlacement(pll))
        assertEquals(StageStatus.SKIPPED_BY_PLACEMENT, progress(events = placed).status)
        val mixed = listOf(ProgressEvent.StageSkippedByPlacement(oll), ProgressEvent.StageSkippedByCheck(pll))
        assertEquals(StageStatus.SKIPPED, progress(events = mixed).status)
        assertEquals(StageStatus.IN_PROGRESS, progress(events = chosen.take(1)).status)
        val done = bundle.twoLookStages.flatMap { it.lessons }.map { ProgressEvent.LessonCompleted(it.id) }
        assertEquals(StageStatus.COMPLETED, progress(events = chosen + done).status)
        assertEquals(StageStatus.IN_PROGRESS, progress(events = chosen + ProgressEvent.ProgressReset(1)).status)
    }

    @Test fun `solves before completion count when the final lesson completes`() {
        val attempts = listOf(attempt, attempt)
        val done = bundle.twoLookStages.flatMap { it.lessons }.map { ProgressEvent.LessonCompleted(it.id) }
        val before = progress(attempts, done.dropLast(1))
        assertFalse(before.mastered)
        assertEquals(2, before.qualifyingSolves)
        val after = progress(attempts, done)
        assertTrue(after.completed)
        assertTrue(after.mastered)
        assertEquals(StageStatus.MASTERED, after.status)
    }

    @Test fun `only completed two look attempts with zero hints and errors qualify`() {
        assertTrue(TwoLookMastery.qualifies(attempt))
        listOf(
            attempt.copy(hints = 1),
            attempt.copy(hints = null),
            attempt.copy(errors = 1),
            attempt.copy(errors = null),
            attempt.copy(outcome = AttemptOutcome.ABANDONED),
            attempt.copy(outcome = null),
            attempt.copy(objectiveId = "practice-stage-07-independent-practice"),
        ).forEach { assertFalse(TwoLookMastery.qualifies(it)) }
    }

    @Test fun `the configured solve count sets the mastery boundary`() {
        val two = TwoLookMastery.evaluate(bundle.twoLookStages, listOf(attempt, attempt), emptyList(), 3)
        assertFalse(two.mastered)
        assertEquals(StageStatus.IN_PROGRESS, two.status)
        assertTrue(
            TwoLookMastery
                .evaluate(
                    bundle.twoLookStages,
                    listOf(attempt, attempt, attempt),
                    bundle.twoLookStages
                        .flatMap {
                            it.lessons
                        }.map { ProgressEvent.LessonCompleted(it.id) },
                    3,
                ).mastered,
        )
    }

    @Test fun `reset clears lessons and attempts including attempts at reset time`() {
        val events =
            bundle.twoLookStages.flatMap { it.lessons }.map { ProgressEvent.LessonCompleted(it.id) } +
                ProgressEvent.ProgressReset(1, attempt.at)
        val progress = progress(listOf(attempt, attempt), events)
        assertEquals(StageStatus.IN_PROGRESS, progress.status)
        assertEquals(0, progress.qualifyingSolves)
        assertFalse(progress.completed)
    }
}
