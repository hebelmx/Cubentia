---
title: 'GH-506: Recovery plan Moves show plan progress, and a planned half turn accepts two quarter turns'
type: 'feature'
created: '2026-12-09'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_revision: '77d63571cde800b0bcc9af4b5fcd18bd878781e2'
baseline_commit: '77d63571cde800b0bcc9af4b5fcd18bd878781e2'
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Action item `issue-506-deferred-planned-recovery-harmful-feedback`. In *Test me*, a Move the Guided recovery plan asked for can still be judged Harmful, so the Learner sees the Harmful message, a Diagnosis and the recovery buttons for doing what the app told them. A planned half turn (`U2`) entered as two quarter turns (`U`, `U`) ends the plan at the first quarter.

**Approach:** PO decisions 2026-12-09 (hebelmx). (1) A plan Move shows plan progress instead of any *Test me* outcome: "Good — N moves left" while the plan lasts, and a done line when it ends. (2) A quarter turn of the planned half turn's layer keeps the plan, with the same quarter left as its next Move (`U` then `U`; `U'` then `U'`). Neither quarter is a mistake.

## Boundaries & Constraints

**Always:** Applies to virtual commits and physical confirms alike. A plan Move is never counted as a mistake (as today). Any Move that is not the plan's next Move, or the matching quarter, ends the plan exactly as today. The plan line stays inline, neutral ink, one polite live region (UX-DR11). New Learner text goes through `en.json` and passes `:app:checkLearnerText`.

**Never:** No change to `Assess.classify`, the Recovery Planner's search or Test me outcomes for non-plan Moves. No dialog, sound or new button. No snapshot format change (a Guided recovery is not persisted). No change in other Teaching Modes beyond what the shared plan line already shows.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Plan Move, Harmful | Test me, plan `[R, U]`, Learner turns `R`, Assess says Harmful | No outcome line, no Diagnosis, no recovery buttons; plan line "Good — 1 move left" with chip `U` | N/A |
| Plan Move, not Harmful | Same, Assess says Progress or Neutral | Same as above (plan progress replaces the outcome) | N/A |
| Last plan Move | Plan `[U]`, Learner turns `U` | Plan ends; done line "Good — your cross is back." | N/A |
| Next Move after done | Done line shown, Learner turns any Move | Done line gone; normal Test me outcome | N/A |
| Half turn by quarters | Plan `[U2, R]`, Learner turns `U` | Plan `[U, R]`, "Good — 2 moves left", not a mistake | N/A |
| Counter quarters | Plan `[U2]`, Learner turns `U'` | Plan `[U']` | N/A |
| Wrong second quarter | Plan `[U]` after a first `U`, Learner turns `U'` | Plan ends; normal outcome for `U'` | N/A |
| Physical confirm | Physical mode, plan Move confirmed | Same as virtual; no carried Diagnosis | N/A |

</frozen-after-approval>

## Code Map

- Work tree: `/mnt/e/Dynamic/IndFun/Cubentia-wt-506-plan` (git worktree on branch `fix/506-plan-move-feedback`); every path below is relative to it. Run Gradle there. Do not touch the main checkout `/mnt/e/Dynamic/IndFun/Cubentia`; do not commit or push.
- `core/application/src/main/kotlin/dev/cubentia/application/session/Reduce.kt` -- `committed` (~:519), `isPlanMove` (~:556), `isMistake` (~:566), `followingPlan` (~:575), `move` (~:655, sets `lastMoveFeedback`/`lastDiagnosis`), physical commit (~:780-820: `shown`, `own`, `carried` Diagnosis). Generic clearing ~:190-202 keeps `guidedRecovery` on MoveCommitted/PhysicalConfirmed.
- `core/application/src/main/kotlin/dev/cubentia/application/session/GuidedRecovery.kt` -- sealed states None, Planning, Planned(moves, pieces, text), NotFound.
- `core/application/src/main/kotlin/dev/cubentia/application/session/SessionState.kt` -- `canGuideBack` (~:258) requires `guidedRecovery == None`; `decision` maps GuidedRecovery to `Recovery` (~:231).
- `core/domain/src/main/kotlin/dev/cubentia/domain/tutor/RecoveryPlanner.kt` -- `describe(moves, pieces)` builds `msg.recovery.plan` (count, layer); `layerOf` private.
- `core/domain/src/main/resources/content/strings/en.json` -- `msg.recovery.*` (~:159-169), ICU plural/select.
- `app/src/main/kotlin/dev/cubentia/app/ui/lesson/GuidedRecoveryLine.kt` -- `guidedRecoveryContent` maps states to kinds/tags; `GuidedRecoveryLine` draws text + chips.
- `core/domain/src/main/kotlin/dev/cubentia/domain/cube/Move.kt` -- FaceTurn/WideTurn/SliceTurn/CubeRotation, each `(layer, Turn)`.
- Tests to extend: `core/application/src/test/.../session/GuidedRecoverySessionTest.kt`, `RecoverySessionTest.kt`; `app/src/test/.../content/DiagnosisCopyTest.kt`; `core/domain/src/test/.../tutor/RecoveryPlannerTest.kt`.

## Tasks & Acceptance

**Execution:**
- [x] `Reduce.kt` -- replace `isPlanMove` with a plan step that returns the plan left after `move` (head dropped on equal; head replaced by `move` when the head is a HALF of the same variant and layer and `move` is a quarter); use it in `isMistake`, `followingPlan`, and to clear `lastMoveFeedback`/`lastDiagnosis` (and the physical `carried` Diagnosis) for plan Moves; an empty plan becomes `Done`; a `Done` before any commit becomes None.
- [x] `GuidedRecovery.kt` -- add `Done(pieces)` with text `msg.recovery.done`; `SessionState` maps it to `Recovery.Unavailable`, and `canGuideBack` treats it like None.
- [x] `RecoveryPlanner.kt` -- add `progress(moves)` (`msg.recovery.plan-progress`, count) and `done(pieces)` (`msg.recovery.done`, layer).
- [x] `en.json` -- add `msg.recovery.plan-progress` "Good — {count, plural, one {# move left} other {# moves left}}" and `msg.recovery.done` "Good — {layer, select, cross {your cross is back} first_layer {your first layer is back} other {your solved pieces are back}}."
- [x] `GuidedRecoveryLine.kt` -- kind DONE (`lesson:guidedRecovery:done`), text only.
- [x] Tests -- one session test per matrix row (virtual and physical), copy tests for both strings, Robolectric check of the DONE line tag.
- [x] `_bmad-output/planning-artifacts/ux-designs/ux-RubikXplorer-2026-10-29/EXPERIENCE.md` -- dated note on the *Test me outcomes* row and the Guided recovery behaviour (via the memlog), citing this PO decision.

**Acceptance Criteria:**
- Given a planned Guided recovery in *Test me*, when the Learner makes every plan Move (any mix of half turns and matching quarter pairs), then no Harmful message, Diagnosis or recovery button appears at any point, stepMistakes is unchanged, and the done line shows at the end.
- Given a plan in progress, when the Learner makes any other Move, then the plan ends and the Move is judged and counted exactly as before this change.

## Design Notes

Decided here (not PO-visible choices beyond the wording above): non-Harmful outcomes are also replaced by plan progress, so a plan Move never reads "That didn't change much"; the first plan Move switches the plan text from `msg.recovery.plan` to `msg.recovery.plan-progress` (chips stay). Quarter matching applies to FaceTurn, WideTurn and SliceTurn; CubeRotation plans are matched only exactly.

## Verification

**Commands:**
- `./gradlew spotlessCheck :core:domain:build :core:application:build :app:testDebugUnitTest :app:checkLearnerText` -- expected: BUILD SUCCESSFUL
