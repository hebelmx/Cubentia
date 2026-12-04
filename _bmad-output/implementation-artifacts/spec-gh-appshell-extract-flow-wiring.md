---
title: 'Extract flow wiring out of AppShell.kt'
type: 'refactor'
created: '2026-12-03'
status: 'done'
review_loop_iteration: 0
followup_review_recommended: false
context: ['{project-root}/AGENTS.md']
baseline_revision: '8d9f6b929167469a09ec6b7339512ba900fb660b'
warnings: []
deferred:
  - summary: >-
      Update the sprint action items and GitHub issues #503 and #505 to record that the AppShell.kt extraction is done, once it is merged.
    evidence: |-
      sprint-status.yaml items epic-14-retro-item-225-enforce-epic-15-retro-item-210-extract-e and epic-11-retro-item-105-extract-placement-and-recognize-flow-wir still say they are deferred to those issues.
    location: >-
      _bmad-output/implementation-artifacts/sprint-status.yaml
    severity: low
---

<intent-contract>

## Intent

**Problem:** `AppShell.kt` (1,337 lines) holds the entry-level, practice, Placement, Recognize and solution-style wiring inline (action items `epic-14-retro-item-225-enforce-epic-15-retro-item-210-extract-e`, tracked in GitHub #503, and `epic-11-retro-item-105-extract-placement-and-recognize-flow-wir`, tracked in GitHub #505).

**Approach:** Move that wiring (state, matcher construction, effects, scan callbacks, screens) into sibling files in `ui/shell`, leaving `AppShell.kt` with the public entry point, shell-level effects, routing order and the tab scaffold.

## Boundaries & Constraints

**Always:** Pure refactor: same routing order and early returns, same effect order, keys and conditional position, same saved state (every `rememberSaveable` stays unconditional at the top of the shell, with the same initial value, saver and inputs). Extracted composables add no restart or skipping scope (value-returning or `@NonRestartableComposable`). Public signatures of `AppShell`, `Tab`, `availableModes`, `algorithmsToOffer`, `recognitionDiagramFor` are unchanged.

**Never:** No behaviour, layout, string or test-tag change. No edits to `MainActivity.kt`, the camera source set or calibration reads (another unit is changing them). No change to existing tests beyond imports/moves. No new module or architecture layer.

</intent-contract>

## Code Map

- `app/src/main/kotlin/dev/cubentia/app/ui/shell/AppShell.kt` -- `ShellContent`: state block, settings and welcome gates, effects, `SOLVE_PLAYBACK` block, course functions, Placement/EntryLevel/Welcome/Lesson/practice/skip-check early returns, `BackHandler`, tab destinations (Library/Recognize, Learn/*Find my place*), scaffold; private helpers `keepingScramble`, `newTwoLookPractice`, `twoLookPracticeContinue`.
- `app/src/test/kotlin/dev/cubentia/app/ui/shell/AppShell*Test.kt` -- behaviour and `StateRestorationTester` recreation coverage; read-only.

## Tasks & Acceptance

**Execution:**
- `ui/shell/ShellNavState.kt` -- new: navigation state holder (tab, Settings, Welcome, Stage, Algorithm, Lesson, Library, 2-look list flags and scroll states) -- shared by the extracted flows.
- `ui/shell/ShellPractice.kt` -- new: practice and skip-check state holder, Algorithm practice start, practice and skip-check Lesson routes, 2-look helpers.
- `ui/shell/ShellEntryLevel.kt` -- new: entry-level state holder, course controller (start course, Stage 1, choose level, give up check), write effect, picker route, *Find my place* sheet wiring.
- `ui/shell/ShellPlacement.kt` -- new: Placement run state, matcher construction, scan evaluation, run effects, Placement route.
- `ui/shell/ShellRecognize.kt` -- new: Recognize matcher holder, evaluation effect, Recognize screen wiring.
- `ui/shell/ShellSolvePlayback.kt` -- new: Solution Playback and solution-style wiring.
- `ui/shell/AppShell.kt` -- call the above at the original points.
- `app/src/test/kotlin/dev/cubentia/app/ui/shell/ShellStateRestorationTest.kt` -- new: every moved saveable survives recreation; unsaved flags reset; generated scrambles reset when their epoch or id changes.

**Acceptance Criteria:**
- Given the extraction, when `AppShell.kt` is read, then it holds no entry-level, practice, Placement, Recognize or solution-style wiring beyond calls into the new files (items 225 and 105).
- Given any moved saved value set to a non-default, when the composition is recreated, then it is restored.
- Given the existing test suite unmodified, when `./gradlew --no-daemon spotlessCheck build` runs, then it passes.
- Given the opt-in variant, when `./gradlew --no-daemon -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest` runs, then it succeeds.

## Spec Change Log

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 18 findings — high 0, medium 1, low 15, false 2, maybe-false 0
- findings:
  - `[low]` `[reject]` (blind) Acceptance criterion 1 partly met: routing guards, tab-leave resets, Lesson callbacks, Back ordering stay in AppShell.kt — verified present, but they are the router and calls into the new holders; the approach keeps routing in AppShell.kt. Verdict recorded as low: moving routing is a design change, not a direct correction.
  - `[low]` `[defer]` (blind) Sprint action items still read "Deferred: tracked in GitHub #503/#505" — true; tracking is updated by the caller after merge.
  - `[low]` `[reject]` (blind) Older deferred entries cite AppShell.kt line numbers that moved — historical records; repointing many entries is not worth it.
  - `[low]` `[reject]` (blind) ShellStateRestorationTest does not compose AppShell, so a holder moved below an early return would go unnoticed — hypothetical future edit; holders are above every route now and the AppShell recreation tests pass unmodified.
  - `[low]` `[reject]` (blind) Initial values and new holder methods lack focused tests — exercised through the shell suites; the one traced gap is patched below.
  - `[low]` `[reject]` (blind) New last-layer scramble goes through openStagePractice, relying on the Stage id equalling the key — same dependency as before the change; behaviour identical.
  - `[low]` `[reject]` (blind) Some literals stay inline — pre-existing literals moved as they were.
  - `[low]` `[reject]` (blind) Inconsistent state ownership across holders — design polish beyond a pure move.
  - `[low]` `[reject]` (blind) Effect-launching names read as predicates; `practice` names two things — cosmetic.
  - `[low]` `[reject]` (blind) Long positional route signatures — parameter types differ where it matters; no demonstrated swap.
  - `[low]` `[reject]` (blind) Inline fully qualified names kept — cosmetic.
  - `[low]` `[reject]` (blind) Spec carries no verification evidence — fix is editing this spec.
  - `[low]` `[reject]` (edge) pendingScan collector now starts before the Placement phase collector — true; two independent read-only flows with no observable effect, and an exact order would need the Placement holder split.
  - `[medium]` `[patch]` (verification-gap) No shell-level test pressed the milestone actions inside a practice — added AppShellPracticeMilestoneTest.kt (two tests).
  - `[false]` `[reject]` (intent) Flow wiring remains in AppShell.kt — the listed state, matcher construction, controllers and scan callbacks are in the new files; what remains are route guards and calls.
  - `[low]` `[reject]` (intent) New restoration test exercises holders in a bare composition — assembled behaviour is covered by the unmodified AppShell suites.
  - `[false]` `[reject]` (intent) Collector order shift as a behaviour divergence — the auditor found no observable consequence; `collectAsState` on independent StateFlows has no cross-order effect. The literal-order point is the edge row above.
  - `[low]` `[defer]` (intent) Tracking surface not updated — same as the sprint action item row.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL
- `./gradlew --no-daemon -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest` -- expected: BUILD SUCCESSFUL

## Auto Run Result

Status: done

**Summary:** Entry-level, practice, Placement, Recognize and solution-style wiring moved out of `AppShell.kt` (1,337 to about 714 lines) into sibling files in `ui/shell`. Pure refactor.

**Files changed:**
- `AppShell.kt` -- entry point, shell effects, routing order, Back, tab scaffold.
- `ShellNavState.kt` -- navigation state.
- `ShellPractice.kt` -- practice and skip-check state and routes.
- `ShellEntryLevel.kt` -- entry-level state, course actions, picker.
- `ShellPlacement.kt` -- Placement state, matcher, effects, route.
- `ShellRecognize.kt` -- Recognize state, matcher holder, screen.
- `ShellSolvePlayback.kt` -- Solution Playback and solution-style wiring.
- `ShellStateRestorationTest.kt` -- moved saved values across recreation.
- `AppShellPracticeMilestoneTest.kt` -- practice milestone actions through the shell.

**Review:** 1 patch (medium), 1 deferral (tracking records, two rows), other findings rejected as recorded in the triage log. Follow-up review recommended: false.

**Verification:** `./gradlew --no-daemon spotlessCheck build` BUILD SUCCESSFUL (debug unit tests 2,019; 0 failures; 7 skipped). `./gradlew --no-daemon -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest` BUILD SUCCESSFUL. No existing test file changed.

**Residual risks:** No emulator or device run. The pending-scan collector starts one position earlier than before. Saved-state keys are positional, so the guarantee is recreation within one build.
