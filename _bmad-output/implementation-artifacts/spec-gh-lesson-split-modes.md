---
title: 'Extract milestone, practice and skip-check modes out of LessonScreen.kt'
type: 'refactor'
created: '2026-12-04'
status: 'done'
review_loop_iteration: 0
followup_review_recommended: false
context: ['{project-root}/AGENTS.md']
warnings: []
baseline_revision: '7fa71a0e390c4537d18ca9df53e4b90fd72be19b'
deferred:
  - summary: >-
      Update sprint-status.yaml item epic-7-retro-item-69 and the matching box in GitHub #506 to record the LessonScreen.kt mode extraction, once it is merged.
    evidence: |-
      sprint-status.yaml item epic-7-retro-item-69-re-scope-epic-4-retro-item-15-to-lessons still says it is deferred to GitHub #506.
    location: >-
      _bmad-output/implementation-artifacts/sprint-status.yaml
    severity: low
---

<intent-contract>

## Intent

**Problem:** `LessonScreen.kt` (1,654 lines) holds the milestone, practice and skip-check modes inline (action item `epic-7-retro-item-69-re-scope-epic-4-retro-item-15-to-lessons`, GitHub #506). The `AppShell.kt` half of that item was done by PR #542.

**Approach:** Move the milestone, practice and skip-check code into sibling files in `ui/lesson`, leaving `LessonScreen.kt` to call them at the original points.

## Boundaries & Constraints

**Always:** Pure refactor: same effect order, effect keys and conditional position; same `rememberSaveable` inputs and initial values; same `remember` keys; the four milestone saveables stay unconditional in `LessonScreen`'s composition. Extracted composables add no restart or skipping scope (value-returning or `@NonRestartableComposable`). The public signature of `LessonScreen` is unchanged. Moved code keeps its comments.

**Never:** No behaviour, layout, string, test-tag or saved-state change. No change to existing tests beyond imports/moves. No edits to `ui/shell`, no new module or architecture layer.

</intent-contract>

## Code Map

All paths under `app/src/main/kotlin/dev/cubentia/app/ui/lesson/`.

- `LessonScreen.kt` `LessonScreen` -- milestone: the saveables `initialCompleted`, `initialMastered`, `initialTwoLookMastered` (inputs differ: the third also takes `lesson.entryState`), `milestoneDismissed`; `twoLookProgress`, `currentEpochAttempts`, `masteryProgress`, the three milestone flags and `showMilestone`; the baseline capture inside `LaunchedEffect(lesson.id, lesson.entryState)` (after `awaitRestored`/`awaitLoaded`, before the session start); the `if (showMilestone)` overlay between the content `Column` and `GuidedRecoveryRunner`. `BackHandler` and `onYesItsSolved` read the milestone state.
- `LessonScreen.kt` `LessonScreen` -- practice: `practicing` / practice `shouldStart` / `PracticeStarted` dispatch in the same effect; the `twoLookResult` argument of `LessonBody` (2-look practice result line, with its conditional `remember`).
- `LessonScreen.kt` `LessonScreen` -- skip check: the `skipCheckInstruction` text under the restore note.
- `LessonScreen.kt` `LessonBody` -- the `isEndOfStage6` term for a 2-look practice awaiting confirmation.
- `LessonScreen.kt` `stepCard` -- the practice branch (`isPractice || session.kind == SessionKind.PRACTICE`) builds its own `StepCardContent`; it uses the private `physicalObjectiveMetCopy` and `Lesson.isCourseFinale`.
- `FirstSolveMilestone.kt` -- existing overlay composable, reused unchanged.
- `app/src/test/kotlin/dev/cubentia/app/ui/lesson/`, `.../ui/shell/` -- behaviour coverage, read-only. No test recreates the composition around the milestone saveables. `ui/shell/ShellStateRestorationTest.kt` is the holder-restoration pattern to follow.

## Tasks & Acceptance

**Execution:**
- `ui/lesson/LessonMilestone.kt` -- new: saved milestone state holder (identity stable while its saved states are), baseline capture, milestone flags, milestone overlay -- the milestone mode.
- `ui/lesson/LessonPractice.kt` -- new: practice-run predicate and session start, practice step card, 2-look practice result line and awaiting-confirmation term, skip-check instruction line -- the practice and skip-check modes. One-line mode flags that only configure the shared panel or top bar may stay at their call sites.
- `ui/lesson/LessonScreen.kt` -- call the above at the original points; the taught Lesson / 2-look Lesson start stays.
- `app/src/test/kotlin/dev/cubentia/app/ui/lesson/LessonMilestoneRestorationTest.kt` -- new: each of the four moved saveables survives recreation (`StateRestorationTester`), and resets when its inputs change (Lesson id; Lesson entry state only for the two that take it).

**Acceptance Criteria:**
- Given the extraction, when `LessonScreen.kt` is read, then it holds no milestone, practice-start, practice step-card, 2-look practice result or skip-check instruction logic beyond calls into the new files and one-line mode flags.
- Given a moved saved value set to a non-default, when the composition is recreated, then it is restored.
- Given the existing test suite unmodified, when `./gradlew --no-daemon spotlessCheck build` runs, then it passes.
- Given the opt-in variant, when `./gradlew --no-daemon -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest` runs, then it succeeds.

## Spec Change Log

## Review Triage Log

### 2026-12-04 — Review pass
- verdicts: 23 findings — high 0, medium 1, low 21, false 1, maybe-false 0
- findings:
  - `[low]` `[reject]` (blind) Skip-check pass branch stays in `LessonBody` `onNext` — true; it is a one-condition routing of the shell's callback inside the shared *Next* decision, and moving it would add indirection without removing the branch.
  - `[low]` `[reject]` (blind) `BackHandler` and `onYesItsSolved` still read or write milestone state — true; they are screen exits that consult the holder, and named wrappers would add surface only.
  - `[low]` `[reject]` (blind) Practice Quick Check gate stays in `LessonBody` — true; it is the shared Quick Check rule interleaved with the taught-Lesson one (Stories 10.7 and 14.3), and splitting it is more than a direct move.
  - `[low]` `[defer]` (blind) `LessonScreen.kt` is still 1,476 lines and the tracking records are not updated — the criterion asks for the three modes, not a size; tracking is updated by the caller after merge.
  - `[low]` `[reject]` (blind) Spec not in the reviewed commit — fix is this build's spec; it is committed at finalize.
  - `[low]` `[patch]` (blind) Recreation test could not detect two swapped saved values — it now restores two patterns so every pair differs in one.
  - `[low]` `[patch]` (blind) No test showed a restored baseline is kept — covered by the new `LessonMilestoneScreenRestorationTest.kt`, which recreates after the completion is recorded.
  - `[low]` `[reject]` (blind) The "solve counts" condition appears in two places — pre-existing duplication moved as it was.
  - `[low]` `[reject]` (blind) New files and `LessonScreen.kt` use each other's internal helpers — same package, no named harm beyond layout; a third file is not warranted.
  - `[low]` `[reject]` (blind) Some names could say more — cosmetic; KDoc states what each does.
  - `[low]` `[reject]` (blind) Differing saveable inputs are unexplained — pre-existing and now pinned by a test.
  - `[false]` `[reject]` (edge) A practice run could open on a held non-practice session with the same id and entry state — practice and skip-check Lesson ids are prefixed `practice-` / `skip-check-` (`StagePractice.kt` lines 54, 94, 129), distinct from course ids; the condition is also unchanged.
  - `[low]` `[reject]` (edge) Milestone logic remains in `BackHandler` and `onYesItsSolved` — same as the blind row.
  - `[low]` `[reject]` (edge) Skip-check pass branch remains in `onNext` — same as the blind row.
  - `[medium]` `[patch]` (verification-gap) Nothing failed if the overlay's *Continue* stopped closing the Lesson — added `LessonMilestoneScreenRestorationTest.kt`.
  - `[low]` `[reject]` (intent) Skip-check mode mostly in place — what remains are the flag checks and the callback routing; see the blind row.
  - `[low]` `[reject]` (intent) Practice gate and `stepCard` practice condition remain — shared-panel wiring; see the blind row.
  - `[low]` `[reject]` (intent) Generated saved-state keys change for the moved saveables — they are position-derived, so any move changes them; recreation within a build is preserved and tested.
  - `[low]` `[patch]` (intent) New test exercised only the holder — the screen-level test above covers the assembled path.
  - `[low]` `[reject]` (intent) The Code Map's "no test recreates around the milestone saveables" is loose (screen tests recreate without asserting them) — fix is editing this spec.
  - `[low]` `[reject]` (intent) AppShell check result not recorded — fix is editing this spec; recorded under Auto Run Result.
  - `[low]` `[reject]` (intent) Spec untracked with empty logs and no build record at review time — fix is this spec.
  - `[low]` `[defer]` (intent) Sprint tracking not updated — same as the tracking row above.

## Verification

Environment: `cd /mnt/e/Dynamic/IndFun/Cubentia-lesson && export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`. Another worktree may be running Gradle: always `--no-daemon`, never `./gradlew --stop`. No emulator or device.

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL
- `./gradlew --no-daemon -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest` -- expected: BUILD SUCCESSFUL

## Auto Run Result

Status: done

**Summary:** The milestone, practice and skip-check modes moved out of `LessonScreen.kt` (1,654 to 1,476 lines) into sibling files. Pure refactor.

**Files changed:**
- `ui/lesson/LessonScreen.kt` -- calls the new files at the original points.
- `ui/lesson/LessonMilestone.kt` -- saved milestone state, baseline capture, flags, overlay.
- `ui/lesson/LessonPractice.kt` -- practice start and step card, 2-look practice result and confirm term, skip-check instruction.
- `LessonMilestoneRestorationTest.kt` -- moved saveables across recreation and input changes.
- `LessonMilestoneScreenRestorationTest.kt` -- milestone through `LessonScreen` across recreation.

**AppShell check:** `AppShell.kt` (714 lines) reaches practice and skip check only through the `ShellPractice.kt` holder and routes; its milestone lines are the callbacks it passes to `LessonScreen`. Nothing of the item remains there.

**Review:** 2 patched entries (1 medium, 1 low; tests only), 1 deferral (tracking records), other findings rejected as recorded in the triage log. Follow-up review recommended: false.

**Verification:** `./gradlew --no-daemon spotlessCheck build` BUILD SUCCESSFUL (debug unit tests 2,033; 0 failures; 7 skipped). `./gradlew --no-daemon -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest` BUILD SUCCESSFUL. No existing test file changed.

**Residual risks:** No emulator or device run. Saved-state keys are position-derived, so the guarantee is recreation within one build. One-line mode flags, the skip-check branch of *Next* and the practice Quick Check gate stay in `LessonScreen.kt`.
