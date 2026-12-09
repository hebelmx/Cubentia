package dev.cubentia.application.session

import dev.cubentia.domain.content.AdaptiveThresholds
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.FaceTurn
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.cube.Turn
import dev.cubentia.domain.text.Text
import dev.cubentia.domain.tutor.AdaptivePolicy
import dev.cubentia.domain.tutor.AssistanceLevel
import dev.cubentia.domain.tutor.HintLadder
import dev.cubentia.domain.tutor.HintRung
import dev.cubentia.domain.tutor.MoveFeedback
import dev.cubentia.domain.tutor.TeachingMode
import dev.cubentia.domain.tutor.Tutor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Story 4.6 I/O matrix through [reduce]: adaptive assistance counts mistakes and clean steps and acts only on the Hint Ladder. */
class AdaptiveAssistanceSessionTest {
    private val f2 = FaceTurn(Face.F, Turn.HALF)
    private val r2 = FaceTurn(Face.R, Turn.HALF)

    private fun start(
        id: String = "lesson-03-01",
        mode: TeachingMode = TeachingMode.TEST_ME,
        adaptive: Boolean = true,
        thresholds: AdaptiveThresholds = TUTOR_CONFIG.adaptive,
    ): SessionState =
        SessionState.IDLE.after(
            lessonStarted(shippedLesson(id), adaptive, TUTOR_CONFIG.copy(adaptive = thresholds)),
            modeChanged(mode),
        )

    /** [times] mistakes on 03-01's only step: R disturbs the cross, Undo takes it back. */
    private fun SessionState.trippedUp(times: Int): SessionState = (1..times).fold(this) { s, _ -> s.after(commit(R), undo) }

    private val SessionState.line: Text? get() = AdaptivePolicy.line(assistance, stepMistakes[stepIndex] ?: 0)

    private fun assertModeKept(
        mode: TeachingMode,
        vararg states: SessionState,
    ) = states.forEach { assertEquals(mode, it.teachingMode, "adaptive assistance never switches the Teaching Mode") }

    @Test
    fun `a first mistake explains - the clue shows untapped and nothing is revealed or counted`() {
        val fresh = start()
        val once = fresh.trippedUp(1)
        assertEquals(mapOf(0 to 1), once.stepMistakes)
        assertEquals(AssistanceLevel.EXPLAIN, once.assistance)
        assertEquals(HintRung.NONE, once.hintRung)
        assertEquals(HintRung.CLUE, once.shownRung)
        assertFalse(checkNotNull(once.decision).reveal)
        assertEquals(0, once.hintsUsed)
        assertEquals(Text("msg.assistance.explain", mapOf("count" to 1)), once.line)
        assertModeKept(TeachingMode.TEST_ME, once)
        assertEquals(fresh.revision + 2, once.revision, "only the commit and the Undo advance the revision")
    }

    @Test
    fun `a repeated mistake demonstrates - the Moves are revealed and the line counts twice`() {
        val twice = start().trippedUp(2)
        assertEquals(AssistanceLevel.DEMONSTRATE, twice.assistance)
        assertEquals(HintRung.TARGET, twice.shownRung)
        assertTrue(checkNotNull(twice.decision).reveal)
        assertEquals(Text("msg.assistance.demonstrate", mapOf("count" to 2)), twice.line)
        assertModeKept(TeachingMode.TEST_ME, twice)
    }

    @Test
    fun `continued difficulty guides one Move at a time`() {
        val thrice = start().trippedUp(3)
        assertEquals(AssistanceLevel.GUIDE, thrice.assistance)
        assertTrue(checkNotNull(thrice.decision).reveal)
        assertEquals(FaceTurn(Face.R, Turn.COUNTERCLOCKWISE), Tutor.nextMove(checkNotNull(thrice.lesson), thrice.entry, thrice.virtual))
        assertEquals(Text("msg.assistance.guide", mapOf("count" to 3)), thrice.line)
        assertModeKept(TeachingMode.TEST_ME, thrice)
    }

    @Test
    fun `a Hint climbs from the shown rung and counts once`() {
        val once = start().trippedUp(1)
        val hinted = once.after(hint)
        assertEquals(HintRung.TARGET, hinted.hintRung)
        assertEquals(1, hinted.hintsUsed)
        assertTrue(checkNotNull(hinted.decision).reveal)
    }

    @Test
    fun `repeated success reduces help - the ladder stops at the target`() {
        val fresh = start("lesson-02-05", TeachingMode.GUIDE_ME)
        val first = fresh.after(commit(f2))
        assertEquals(1, first.cleanSteps)
        val second = first.after(stepAdvanced, commit(r2))
        assertEquals(2, second.cleanSteps)
        val third = second.after(stepAdvanced)
        assertEquals(2, third.stepIndex)
        assertEquals(AssistanceLevel.REDUCED, third.assistance)
        assertEquals(HintRung.TARGET, third.assistance.top)
        assertEquals(Text("msg.assistance.reduced", mapOf("count" to 0)), third.line)
        val climbs = run(third, hint, hint, hint).map { it.state }
        assertEquals(listOf(HintRung.CLUE, HintRung.TARGET, HintRung.TARGET), climbs.map { it.shownRung })
        assertEquals(listOf(1, 2, 2), climbs.map { it.hintsUsed })
        assertFalse(HintLadder.canClimb(climbs.last().teachingMode, climbs.last().shownRung, false, climbs.last().assistance.top))
        assertModeKept(TeachingMode.GUIDE_ME, first, second, third, *climbs.toTypedArray())
    }

    @Test
    fun `completing the same step again after an Undo across its boundary is not a second clean step`() {
        val first = start("lesson-02-05", TeachingMode.GUIDE_ME).after(commit(f2))
        assertEquals(1, first.cleanSteps)
        val again = first.after(undo, commit(f2))
        assertEquals(1, again.cleanSteps, "no second step was mastered")
        assertEquals(setOf(0), again.cleanCredited)
        assertEquals(AssistanceLevel.USUAL, again.after(stepAdvanced).assistance)
        val second = again.after(stepAdvanced, commit(r2))
        assertEquals(2, second.cleanSteps, "the next step still counts")
    }

    @Test
    fun `a step completed after a Hint is not clean`() {
        val unclean = start("lesson-02-05", TeachingMode.GUIDE_ME).after(hint, commit(f2))
        assertEquals(0, unclean.cleanSteps)
        val revealed = start("lesson-02-05", TeachingMode.GUIDE_ME).after(reveal, commit(f2))
        assertEquals(0, revealed.cleanSteps, "a step whose Moves were revealed is not clean")
        val clean = start("lesson-02-05", TeachingMode.GUIDE_ME).after(commit(f2))
        assertEquals(1, clean.cleanSteps)
        val afterMistake = clean.after(stepAdvanced, commit(F), undo, commit(r2))
        assertEquals(0, afterMistake.cleanSteps, "a mistake ends the clean run, and its step does not complete cleanly")
    }

    @Test
    fun `a step that used a Hint is not clean even after a Reset, so help is not reduced`() {
        val reset = start("lesson-02-05", TeachingMode.GUIDE_ME).after(hint, resetEvent)
        assertEquals(HintRung.NONE, reset.hintRung)
        assertEquals(setOf(0), reset.stepHelped)
        val first = reset.after(commit(f2))
        assertEquals(0, first.cleanSteps, "the hinted step stays unclean after the Reset")
        val second = first.after(stepAdvanced, commit(r2))
        assertEquals(1, second.cleanSteps)
        val third = second.after(stepAdvanced)
        assertEquals(2, third.stepIndex)
        assertEquals(AssistanceLevel.USUAL, third.assistance, "help is not reduced")
        assertEquals(emptySet<Int>(), third.after(lessonStarted(shippedLesson("lesson-02-05"), true, TUTOR_CONFIG)).stepHelped)
    }

    @Test
    fun `the configured thresholds decide each level change`() {
        val config = AdaptiveThresholds(2, 4, 6, 3)
        val expected =
            listOf(
                AssistanceLevel.USUAL,
                AssistanceLevel.USUAL,
                AssistanceLevel.EXPLAIN,
                AssistanceLevel.EXPLAIN,
                AssistanceLevel.DEMONSTRATE,
                AssistanceLevel.DEMONSTRATE,
                AssistanceLevel.GUIDE,
            )
        val levels = (0..6).map { start(thresholds = config).trippedUp(it).assistance }
        assertEquals(expected, levels)

        val twoClean = AdaptiveThresholds(2, 4, 6, 3)
        val s =
            start(
                "lesson-02-05",
                TeachingMode.GUIDE_ME,
                thresholds = twoClean,
            ).after(commit(f2), stepAdvanced, commit(r2), stepAdvanced)
        assertEquals(AssistanceLevel.USUAL, s.assistance, "two clean steps are below a threshold of 3")
        val three = s.after(commit(FaceTurn(Face.B, Turn.HALF)))
        assertEquals(3, three.cleanSteps)
        assertEquals(AssistanceLevel.REDUCED, three.assistance)
    }

    @Test
    fun `back to my usual help dismisses the level for the step until it rises again`() {
        val twice = start().trippedUp(2)
        val usual = twice.after(usualHelp)
        assertEquals(AssistanceLevel.USUAL, usual.assistance)
        assertEquals(usual.hintRung, usual.shownRung)
        assertFalse(checkNotNull(usual.decision).reveal)
        assertNull(usual.line)
        assertEquals(twice.revision, usual.revision)
        val again = usual.trippedUp(1)
        assertEquals(AssistanceLevel.GUIDE, again.assistance)
        assertEquals(Text("msg.assistance.guide", mapOf("count" to 3)), again.line)
        assertModeKept(TeachingMode.TEST_ME, usual, again)
    }

    @Test
    fun `back to my usual help at the usual level changes nothing but the generic clear`() {
        val usualAlready = start()
        assertEquals(usualAlready, usualAlready.after(usualHelp))
        val withFeedback = start(adaptive = false).after(commit(R))
        val cleared = withFeedback.after(usualHelp)
        assertEquals(withFeedback.copy(lastMoveFeedback = null, lastDiagnosis = null, guidedRecovery = GuidedRecovery.None), cleared)
    }

    @Test
    fun `with the flag off the Hint Ladder stays fixed`() {
        val off = start(adaptive = false)
        listOf(off.trippedUp(1), off.trippedUp(2), off.trippedUp(3)).forEach { s ->
            assertEquals(AssistanceLevel.USUAL, s.assistance)
            assertEquals(s.hintRung, s.shownRung)
            assertFalse(checkNotNull(s.decision).reveal)
            assertNull(s.line)
            assertModeKept(TeachingMode.TEST_ME, s)
        }
        val success =
            start(
                "lesson-02-05",
                TeachingMode.GUIDE_ME,
                adaptive = false,
            ).after(commit(f2), stepAdvanced, commit(r2), stepAdvanced)
        assertEquals(AssistanceLevel.USUAL, success.assistance)
        assertEquals(
            listOf(HintRung.CLUE, HintRung.TARGET, HintRung.DEMONSTRATION),
            run(success, hint, hint, hint).map { it.state.shownRung },
        )
        assertEquals(
            mapOf(0 to 0).filterValues {
                it > 0
            },
            start("lesson-03-01", TeachingMode.GUIDE_ME, adaptive = false).after(commit(R)).stepMistakes,
        )
    }

    @Test
    fun `guide me and let me try count mistakes only with the flag on, and keep no feedback`() {
        listOf(TeachingMode.GUIDE_ME, TeachingMode.LET_ME_TRY).forEach { mode ->
            val on = start(mode = mode).after(commit(R))
            assertEquals(mapOf(0 to 1), on.stepMistakes, "$mode")
            assertNull(on.lastMoveFeedback)
            assertNull(on.lastDiagnosis)
            assertEquals(AssistanceLevel.EXPLAIN, on.assistance)
        }
        assertEquals(AssistanceLevel.USUAL, start(mode = TeachingMode.SHOW_ME).after(commit(R)).assistance, "Show me shows everything")
    }

    @Test
    fun `reset, retry, undo and redo never count, and only a new Lesson resets the counts`() {
        val once = start().trippedUp(1)
        listOf(once.after(resetEvent), once.after(redo, retry), once.after(redo), once.after(redo, undo)).forEach {
            assertEquals(once.stepMistakes, it.stepMistakes)
            assertEquals(once.cleanSteps, it.cleanSteps)
        }
        val dismissed = once.after(usualHelp)
        val restarted = dismissed.after(lessonStarted(shippedLesson("lesson-03-01"), adaptiveAssistance = true))
        assertEquals(emptyMap<Int, Int>(), restarted.stepMistakes)
        assertEquals(0, restarted.cleanSteps)
        assertEquals(emptyMap<Int, AssistanceLevel>(), restarted.assistanceDismissed)
        val playback = SessionState.IDLE.after(playbackStarted())
        assertEquals(AssistanceLevel.USUAL, playback.assistance)
        assertFalse(playback.adaptiveAssistance)
        assertEquals(emptyMap<Int, Int>(), SessionState.IDLE.stepMistakes)
    }

    /** 03-01 harmed by four turns; the planner's correction U' L' B' U opens with a Move [Assess] judges Harmful. */
    private fun planned(physical: Boolean): SessionState {
        val harm = notation("U' B L U")
        val harmed =
            if (physical) {
                harm.fold(
                    start().after(SessionEvent.ModeSwitched(CubeMode.PHYSICAL, T0), SessionEvent.PhysicalConfirmed(null, T0)),
                ) { s, m ->
                    s.after(SessionEvent.PhysicalConfirmed(m, T0))
                }
            } else {
                harm.fold(start()) { s, m -> s.after(commit(m)) }
            }
        val pending = harmed.after(guideBack)
        val effect = (pending.guidedRecovery as GuidedRecovery.Planning).effect
        // A clean run to lose: 03-01 has one step, so it is set rather than earned.
        return pending.after(effect.planned(notation("U' L' B' U"))).copy(cleanSteps = 2)
    }

    private fun notation(text: String): List<Move> = (Notation.parse(text) as NotationResult.Parsed).moves

    private fun followsThePlanWithoutMistakes(physical: Boolean) {
        val planned = planned(physical)
        val plan = (planned.guidedRecovery as GuidedRecovery.Planned).moves
        val mistakes = planned.stepMistakes
        assertTrue(mistakes.values.sum() > 0, "the harm itself counted")

        fun SessionState.turn(move: Move) = after(if (physical) SessionEvent.PhysicalConfirmed(move, T0) else commit(move))

        // The first planned Move, judged Harmful, keeps the counts, shows no outcome or Diagnosis and advances the plan (GH-506).
        val first = planned.turn(plan[0])
        assertEquals(
            MoveFeedback.HARMFUL,
            planned.copy(guidedRecovery = GuidedRecovery.None).turn(plan[0]).lastMoveFeedback,
            "the fixture's planned Move is judged Harmful",
        )
        assertNull(first.lastMoveFeedback)
        assertNull(first.lastDiagnosis)
        assertEquals(mistakes, first.stepMistakes)
        assertEquals(2, first.cleanSteps)
        assertEquals(plan.drop(1), (first.guidedRecovery as GuidedRecovery.Planned).moves)

        val home = plan.drop(1).fold(first) { s, m -> s.turn(m) }
        assertInstanceOf(GuidedRecovery.Done::class.java, home.guidedRecovery)
        assertEquals(planned.entry, home.virtual)
        assertEquals(mistakes, home.stepMistakes)

        // The same Move off the plan, and a different Harmful Move during it, count as before.
        val other = TUTOR_CONFIG.moves.first { it != plan[0] && planned.turn(it).lastMoveFeedback == MoveFeedback.HARMFUL }
        listOf(planned.copy(guidedRecovery = GuidedRecovery.None).turn(plan[0]), planned.turn(other)).forEach {
            assertEquals(MoveFeedback.HARMFUL, it.lastMoveFeedback)
            assertEquals(mistakes.values.sum() + 1, it.stepMistakes.values.sum())
            assertEquals(0, it.cleanSteps)
            assertEquals(GuidedRecovery.None, it.guidedRecovery)
        }
    }

    @Test
    fun `a planned recovery Move judged Harmful is not a mistake`() = followsThePlanWithoutMistakes(physical = false)

    @Test
    fun `a physically confirmed recovery Move judged Harmful is not a mistake`() = followsThePlanWithoutMistakes(physical = true)

    @Test
    fun `a demonstrated step is recorded and nothing else changes`() {
        val twice = start().trippedUp(2)
        val demonstrated = SessionEvent.StepDemonstrated(0, T0)
        val result = reduce(twice, demonstrated)
        assertEquals(setOf(0), result.state.demonstratedSteps)
        assertEquals(twice, result.state.copy(demonstratedSteps = emptySet()))
        assertEquals(emptyList<Effect>(), result.effects)
        assertEquals(emptyList<Presentation>(), result.presentation)
        assertEquals(Transition(result.state), reduce(result.state, demonstrated), "recorded once")
        listOf(-1, 99).forEach { assertEquals(Transition(twice), reduce(twice, SessionEvent.StepDemonstrated(it, T0))) }
        assertEquals(Transition(SessionState.IDLE), reduce(SessionState.IDLE, demonstrated))
    }

    @Test
    fun `recording a demonstration keeps the feedback, Diagnosis, Guided recovery and restore note`() {
        val planned = planned(physical = false).copy(restoreNote = Text("msg.lesson.resumed"))
        assertNotNull(planned.lastDiagnosis)
        val recorded = planned.after(SessionEvent.StepDemonstrated(0, T0))
        assertEquals(planned, recorded.copy(demonstratedSteps = emptySet()))
    }

    @Test
    fun `demonstrated steps survive the snapshot, Reset and Try again, and only a new Lesson clears them`() {
        val recorded = start().trippedUp(2).after(SessionEvent.StepDemonstrated(0, T0))
        listOf(recorded.after(resetEvent), recorded.after(redo, retry)).forEach { assertEquals(setOf(0), it.demonstratedSteps) }
        val snapshot = checkNotNull(SessionSnapshot.of(recorded, "s", "v1"))
        assertEquals(setOf(0), snapshot.demonstratedSteps)
        val restored =
            SessionState.IDLE.after(
                SessionEvent.SessionRestored(snapshot, checkNotNull(recorded.lesson), checkNotNull(recorded.tutorConfig), T0),
            )
        assertEquals(setOf(0), restored.demonstratedSteps)
        val lesson = shippedLesson("lesson-03-01")
        assertEquals(emptySet<Int>(), restored.after(lessonStarted(lesson, adaptiveAssistance = true)).demonstratedSteps)
        assertEquals(emptySet<Int>(), restored.after(SessionEvent.PracticeStarted(lesson, TUTOR_CONFIG, T0)).demonstratedSteps)
        assertEquals(emptySet<Int>(), restored.after(playbackStarted()).demonstratedSteps)
    }
}
