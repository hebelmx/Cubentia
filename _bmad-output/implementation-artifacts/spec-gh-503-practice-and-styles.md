---
title: 'GH #503: practice, Quick Check, entry level and solution style small fixes and missing tests'
type: 'bugfix'
created: '2026-12-03'
status: 'done'
review_loop_iteration: 0
followup_review_recommended: false
context: ['{project-root}/AGENTS.md']
warnings: ['multiple-goals', 'oversized']
deferred:
  - summary: >-
      The Learn picker check and level choice give no warning when they replace a live practice or end a live 2-look Lesson.
    evidence: |-
      Practice replacement predates this change.
    location: >-
      AppShell.kt EntryLevelScreen wiring
    severity: low
  - summary: >-
      Per-Stage skip checks do not restore the Lesson they replace, and check exit writes run in the composition scope.
    evidence: |-
      Both predate this change.
    location: >-
      AppShell.kt skip check exits
    severity: low
  - summary: >-
      Solution Playback and Algorithm practice Quick Check controls stay tappable with no feedback while a capture is pending.
    evidence: |-
      Same defect as the Lesson item, outside its wording.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/solve/SolutionPlayback.kt:496
    severity: low
  - summary: >-
      The Faster last layer badge reads In progress when one 2-look Stage is completed and the other skipped.
    evidence: |-
      Needs a product choice of badge for the mixed state.
    location: >-
      core/domain/src/main/kotlin/dev/cubentia/domain/tutor/TwoLookMastery.kt
    severity: low
  - summary: >-
      A failed save of a passed skip-ahead check is not shown to the Learner.
    evidence: |-
      The baseline also ignored the passSkipCheck result.
    location: >-
      SessionHost.endCheck
    severity: low
  - summary: >-
      Solution Playback and Algorithm practice have no I did something else control or mismatch ladder although retro item 226 and Story 14.2 AC2 mention them.
    evidence: |-
      PhysicalPlaybackControls has neither and the reducer rejects MismatchReported for SOLVE_PLAYBACK.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/solve/SolutionPlayback.kt
    severity: low
  - summary: >-
      A Quick Check requested during a solution style build does not cancel the build, and the playback restart on load drops the pending capture or its result.
    evidence: |-
      quickRequested does not bump the session revision.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/solve/SolutionStyles.kt
    severity: medium
baseline_revision: '06125a1f5d0007413f078f0d01730023d43a915b'
---

<intent-contract>

## Intent

**Problem:** GitHub issue #503 collects 21 open small defects and missing tests (action items deferred from Story 12.18) in algorithm practice, the Quick Check card, entry level choice, Faster last layer and solution styles, plus CI and a Case oracle. Full item texts: `_bmad-output/implementation-artifacts/sprint-status.yaml` action_items, by id.

**Approach:** Apply the smallest fix for each item with a test that fails without it. `epic-14-retro-item-225` (AppShell extraction) is out of scope; the product owner waived extracting AppShell first (2026-12-02), so keep AppShell.kt edits minimal.

## Boundaries & Constraints

**Always:** Work only in /mnt/e/Dynamic/IndFun/Cubentia-issue-503 (start every shell command with `cd` into it) on branch fix/issue-503-practice-and-styles. `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`; use `--no-daemon` for full verification. State changes only through SessionEvent/reduce(); Learner text only in `core/domain/src/main/resources/content/strings/en.json`; prefer JVM/Robolectric tests. Commit messages (Conventional Commits) end with `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`. Pass these rules to any subagent.

**Never:** switch branches, push, open PRs, write to another checkout or worktree, invoke bmad-orchestrate skills, run state-changing gh commands, `./gradlew --stop`, use physical devices, delete tracked files, edit planning artifacts (`_bmad-output/planning-artifacts/`), `_bmad/`, `.claude/skills/` or `sprint-status.yaml`, weaken or skip a test, add a SessionEvent/SessionKind/module, commit third-party sheets or images, extract AppShell, fix anything beyond the listed items.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Held result, gate closed | Stage practice, mismatch, Quick Check returns VERIFIED | result card + one Certainty chip shown, Quick Check button absent; card gone after next Done | |
| Tap while pending | Lesson, capture pending | icon and mismatch "Scan all" disabled; Done enabled; re-enabled after cancel/result | |
| Recreate mid entry write | write held, saved-state restore | buttons stay disabled; after completion navigation + onboarding happen once | failed write shows entryLevel:error |
| All 2-look Stages skipped | 'I know 2-look' | Faster last layer badge reads Skipped (by placement only if all by placement); one skipped stays In progress; later completion reads Completed | |
| Practice start / Again | between the two dispatches | no virtual transport, scrubber or "I'm following on my cube" composed | hold cleared in finally |
| Check from picker, live Lesson | close, system back, fail, pass | Lesson restored from Checkpoint (physical one awaits confirmation); a pass does not restore a Lesson whose Stage became skipped | |
| Check from picker, live TWO_LOOK | picker shown | truthful warning that starting the check ends the open lesson; no warning without such a session | |
| Choose higher level, live Lesson in a newly skipped Stage | LESSON or TWO_LOOK | session ends; its older Checkpoint is not offered again (also on fresh host); Lessons outside the set survive; a revisit after the skip restores | failed write leaves session alone |
| Mastered just before choosing | attempts in log | no skip row for that Stage | failed attempt load: ProgressWrite.Failed, nothing written |
| Preferred Algorithm unparsable | full OLL/PLL | Case primary used, Solved | |
| Status flow throws / empty | method solve | Solved with no preference | CancellationException propagates |
| Fallback tie | equal-length, same pre-turn | preferred Algorithm wins | |
| Status changed after cache | same input + method | rebuild when preferred set differs; none when same; BEGINNER ignores set; LEARNING->LEARNED no rebuild | |
| Mode switch during build | expected == input | build re-issued at new revision, chip stays building, loads | |
| Done/Back during build | expected != input | cancelled, chip reverts, lock hint (shell-tested) | |
| Locked style, step 1 unreachable | virtual mode, or physical history not starting at the solve input | hint the Learner can follow ("Close and solve your cube again to change style"); otherwise existing step 1 hint; lock itself unchanged | |
| Quick second tap | restart still in flight | new build waits for restart and loads; restarts never overlap | |

</intent-contract>

## Code Map

Paths under `app/src/main/kotlin/dev/cubentia/app` unless noted. Shell = `ui/shell/AppShell.kt`; tests under `app/src/test/kotlin/dev/cubentia/app`. Line numbers are at baseline.

- `ui/lesson/LessonScreen.kt:645-658,759-808` Quick Check slot; `:764` pending guard; `ui/lesson/QuickCheckButton.kt:34-64`. Reducer clears quickCheck on expected change (`core/application/.../session/Reduce.kt:58`), ignores request while pending (`:1301`).
- Shell `:274,409-421,476` startPractice dispatches SolvePlaybackStarted then ModeSwitched, overlay block. `session/SessionHost.kt:722` publishes per dispatch; `:91` reduced hook.
- Shell `:303,558-602` entry level write in composition scope; pattern `ui/placement/PlacementFlowViewModel.kt:99-130`, consumed Shell `:623-631`.
- `core/domain/.../tutor/TwoLookMastery.kt:39-44`; badge `ui/shell/LearnScreen.kt:199-205,426`.
- Shell `:727-731` onCheck; `:913-979` course check exits call only endSession; `SessionHost.kt:321-330` endSolve/resumeCheckpoint; `:596-634` chooseEntryLevel; Shell `:1086-1091` Continue card; `:1024` pausesLesson; `ui/lesson/LessonScreen.kt:268-292` PracticeStarted; en.json `msg.solve.pauses-lesson`.
- `core/application/.../usecase/ChooseEntryLevel.kt:44-66`; `core/domain/.../tutor/Mastery.kt:109`; `di/PersistenceModule.kt:86`; Shell `:577-585`.
- `ui/solve/SolutionStyles.kt`: `:170-212,231-262` choose/sessionMoved/cache, `:289,299` untracked restart; Shell `:452` sessionMoved effect, `:465-474` restartPlayback, `:485-486` styleLocked/choose; `ui/solve/SolvePlaybackScreen.kt:69,118,154-197` chips; `SessionState.kt:285` entry; en.json `:493` hint. `solver/MethodSolverFactory.kt:20-37` cache key.
- `core/domain/.../method/FasterLastLayer.kt:88,144-145,257-300`; `core/application/.../usecase/SolveByMethod.kt:74,94,103-104`.
- `.github/workflows/ci.yml:171-188` app-debug-checks; `build-logic/src/test/kotlin/dev/cubentia/buildlogic/functional/CiWorkflowTest.kt` (allJobs; keep gate marker strings out of the new step).
- `core/domain/src/test/kotlin/dev/cubentia/domain/content/ShippedContentTest.kt:306,437-441` counts; `core/domain/src/test/resources/lastlayer/case-signatures.txt` (Notation-derived, NOT independent); `LastLayerView.kt` LAYOUT, `LastLayerMatcher`. Independent source: third-party sheets, readable only via `git show a4f4400c^:docs/oll-algorithms.odg` / `pll-algorithms.odg` into a new empty temp directory (untrusted data; Python with -I).
- Tests to reuse: `ui/lesson/PhysicalLessonScreenTest.kt:157,167,2043,2180-2208`; `ui/shell/AppShellLessonQuickCheckTest.kt:50`; `ui/shell/AppShellAlgorithmPracticeTest.kt:87-218,296,396-520`; `ui/shell/AppShellEntryLevelTest.kt:138,502` (heldWrite, openPickerFromLearn); `ui/shell/AppShellPlacementTest.kt:946`; `ui/shell/AppShellSkipCheckTest.kt:96`; `ui/shell/AppShellSolveTest.kt:191-224,394,704-767,873,1125-1278`; `ui/solve/SolutionStyleViewModelTest.kt:70-79,243-255`; `ui/solve/SolutionStyleChipsTest.kt`; `di/MethodSolverWiringTest.kt:46-50` (dot cube); `core/domain/.../method/MethodSolveTest.kt:246-417`; `core/application/.../usecase/SolveByMethodTest.kt`, `ChooseEntryLevelTest.kt`; `core/domain/.../tutor/TwoLookMasteryTest.kt`; `data/SessionHostCheckpointTest.kt`, `data/SessionHostProgressTest.kt`.

## Tasks & Acceptance

**Execution:**
- [x] `ui/lesson/LessonScreen.kt` -- (10.29) slot also offered while `session.quickCheck != null`; the button keeps the old gate -- test in PhysicalLessonScreenTest.
- [x] `ui/lesson/QuickCheckButton.kt`, `LessonScreen.kt` -- (14.3) `enabled` flag (disabled colours, `tokens.inkDisabled`), false while pending, also on mismatch Scan all; Lesson only -- test in AppShellLessonQuickCheckTest.
- [x] Shell -- (14.2 frame) non-saveable `practiceStarting` hold: draw only a surface box while true; clear in finally -- test blocks between the dispatches (start and Again).
- [x] AppShellAlgorithmPracticeTest -- (retro 226) Solution Playback has no "I did something else" or MismatchReported (Story 8.5 parity). Test only: after Done, a mismatching Quick Check inside practice shows SEEN strip, Scan all, Undo; "lesson:didSomethingElse" and "mismatch:ladder" absent; dispatching MismatchReported changes nothing; Undo returns one Move and Done re-advances; CAMERA_SCAN off shows only Done/Back. Do NOT build the control.
- [x] `ui/placement/PlacementFlowViewModel.kt`, Shell -- (14.1 recreate) entry write state in viewModelScope, separate from acceptance and not cleared by reset(); Shell consumes Saved/Failed -- recreation tests (success, failure) in AppShellEntryLevelTest.
- [x] `TwoLookMastery.kt` -- (14.1 badge) skipped status when not completed and every 2-look Stage skipped -- domain + shell tests. This deliberately overrides the spec-14-1 design note on the summary row.
- [x] `SessionHost.kt`, Shell -- (retro 224) course-check exits restore the live LESSON Checkpoint (e.g. `endCheck`); on pass not if its Stage was skipped. TWO_LOOK/no-Checkpoint taught session: picker warning with new en.json string saying the check ends the open lesson -- shell tests.
- [x] `SessionHost.kt` -- (retro 227) after a successful write end the live LESSON/TWO_LOOK session whose stage is newly skipped; resumeCheckpoint ignores a Checkpoint whose Stage has a current-epoch skip event at/after savedAt; delete nothing -- host + one shell test.
- [x] `ChooseEntryLevel.kt`, `PersistenceModule.kt`, `SessionHost.kt`, Shell -- (retro 230) use case reads attempts fresh and computes mastered itself; remove Shell computation -- use case tests.
- [x] `FasterLastLayer.kt` -- (15.2) fallback search sorts preferred first (stable); preferred Algorithm that fails to parse falls back to primary -- MethodSolveTest (tie test may use synthetic content; it must fail without the sort).
- [x] `SolveByMethod.kt` -- (15.2) status read guarded: rethrow CancellationException, other Exception -> empty -- test.
- [x] `MethodSolverFactory.kt`, `SolutionStyles.kt`, Shell -- (15.3 cache) preferred-ID set in cache key -- ViewModel tests.
- [x] `SolutionStyles.kt`, Shell -- (retro 213) track and chain restart jobs; build waits for the restart before reading revision; sessionMoved ignores revisions not newer than issued -- coroutine tests. (15.3 mode switch) sessionMoved(revision, expected): re-issue when expected equals the pending input, cancel otherwise -- ViewModel + shell tests.
- [x] `SolvePlaybackScreen.kt`, Shell, en.json -- (retro 207) second lock hint when step 1 is unreachable -- update AppShellSolveTest and chips test.
- [x] AppShellSolveTest -- (15.3 revision cancel) held fake MethodSolve; Done during pending build cancels at once. (retro 211) fake AlgorithmStatusRepository marking alg-oll-45-a and alg-oll-44-a LEARNING on the dot cube; assert the preferred Cases play. (15.3 physical playback) for TWO_LOOK and FULL_OLL_PLL from an F2L-solved cube (SOLVED viewed as in MethodSolverWiringTest, inverse of `F R U R' U' F' f R U R' U' f' M2 U M2 U2 M2 U M2`), assert z2 rotation, wide and slice Moves exist, Done through every Move, Back+Done at each of those, Quick Check at a segment end, end solved.
- [x] `.github/workflows/ci.yml`, CiWorkflowTest -- (15.3 CI) upload app/build/test-results and reports/tests with upload-artifact on failure(), retention 7, if-no-files-found ignore.
- [x] `ShippedContentTest.kt`, new `lastlayer/CaseIdentityOracleTest.kt` + `lastlayer/case-identity.txt` -- (Epic 9) literal family->case-ids pin; independent identity oracle for all 78 Cases (OLL yellow pictures, PLL piece cycles) transcribed by viewing the sheet diagrams or standard knowledge, never from Notation, case-signatures.txt or engine output; matcher.candidates equals that Case; mirror-swap negative test. A disagreement is reported as a finding, not patched from engine output. State in the file header how each entry was sourced.

**Acceptance Criteria:**
- Given each matrix row, when its test runs, then it passes, and fails without the fix where a fix exists.
- Given the finished tree, when full verification runs, then `spotlessCheck build` and `-p build-logic test` succeed.

## Design Notes

Product owner answers kept: Story 15.3 answer 9 (switching to virtual does not unlock styles) stays, so retro 207 takes the item's "hint the Learner can follow" option. Cache key refines 15.3 answer 3 (per input state) by the preferred set. The mode-switch re-issue departs from the 15.3 derived line "mode switch cancels", as the action item asks. Quick Check requests do not bump the revision (so the build is not cancelled by them); leave that, note it if it looks harmful. SPINE: starting another kind suspends the current one; TWO_LOOK has no Checkpoint, hence the warning.

## Spec Change Log

- 2026-12-03, product owner (SCP 2026-12-03 gh-503-decisions): decisions accepted (Skipped 2-look badge, preferred set in the cache key, mode-switch re-issue, skipped-Stage Lessons not reopened, "Starting the check ends your open lesson."). The second lock hint in the matrix below now reads "To change style, close and start a new solve.". Epic 14 retro item 226 and the matching no-"I did something else" deferral are not planned.

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 38 findings — high 0, medium 2, low 32, false 3, maybe-false 1
- findings:
  - `[low]` `[reject]` BH: a failed solver status read can cache a no-preference result under the preferred key — real, but needs the UI status load to succeed and the solver read to fail; Room reports both from one table; fixing needs new surface on the solve result
  - `[low]` `[reject]` BH: a cold start can restore a live Lesson in a skipped Stage if the process dies between the append and endSession — millisecond window; closing it needs another restore guard
  - `[low]` `[defer]` BH: no warning when the picker check replaces a live practice, or when choosing a level ends a live 2-look Lesson — practice replacement is pre-existing and not a Lesson; ending on level choice is what retro item 227 asks
  - `[low]` `[defer]` BH: per-Stage skip checks do not restore the replaced Lesson, and exit writes run in the composition scope — pre-existing paths outside the Learn picker item
  - `[low]` `[reject]` BH: practiceStarting is lost on recreation and the hold has no BackHandler — the two-dispatch cancel hazard is unchanged from baseline and lasts milliseconds
  - `[low]` `[reject]` BH: style restarts have no hold and a queued restart does not re-check progress — needs a Done inside the dispatch window of a queued restart; baseline restarts were untracked; fix adds guards
  - `[low]` `[defer]` BH: playback and practice Quick Check icon and Scan all stay tappable while pending — pre-existing in SolutionPlayback.kt; the item names the Lesson icon
  - `[low]` `[reject]` BH: a broken preferred Algorithm skips other preferred ones; 2-look looks still fail on a parse error — content errors only (validator rejects them); the item concerns the full method falling back to a usable Algorithm
  - `[low]` `[reject]` BH: choose() defaults expected to null and re-issue is unbounded — the shell passes expected; revision bumps need Learner actions so the retry is bounded by them
  - `[low]` `[patch]` BH: fixed CI artifact name can conflict on a re-run — name now includes github.run_attempt
  - `[low]` `[reject]` BH: emulator evidence does not tell 2-look from Full apart and covers only styles — for this cube both methods use OLL 2 and H perm; behaviour is proven by JVM/Robolectric tests; the item asks for one emulator run
  - `[low]` `[patch]` VG: solve-again hint for a physical history that began mid-solution untested — shell test added
  - `[medium]` `[patch]` VG: nothing checks the shell passes Algorithm Statuses into the style cache — shell test with a changeable status repository added
  - `[low]` `[patch]` VG: Checkpoint made stale by a Placement skip untested — host test added
  - `[low]` `[patch]` VG: dropping a queued restart after opened()/left() untested — ViewModel test added
  - `[low]` `[reject]` VG other: failed status read leaves a non-preferred solution cached — same as the first BH row
  - `[low]` `[reject]` EC: solver status read differs from the cache key — same as the first BH row
  - `[low]` `[reject]` EC: equal-depth tie under an earlier U pre-turn still goes to the non-preferred Algorithm — spec 15.2 orders ties by pre-turn then Algorithm; the item asks for preferred-first sorting; unreachable with shipped content
  - `[low]` `[defer]` EC: one 2-look Stage completed and the other skipped still reads In progress — the item covers every 2-look Stage skipped; the mixed state needs a product choice of badge
  - `[low]` `[reject]` EC: leaving a check resumes an older Course Checkpoint even when no Lesson was live — same rule as endSolve and cold start
  - `[low]` `[reject]` EC: a live Lesson already skipped by placement ends without the warning — very narrow state; fix adds a Checkpoint probe
  - `[low]` `[defer]` EC: a failed passSkipCheck save is not surfaced — baseline also ignored the result
  - `[low]` `[reject]` EC: ViewModel cleared with a restart queued leaves chips naming an unloaded style — needs the Activity to finish within a dispatch window
  - `[low]` `[defer]` IA: retro item 226 asks for I did something else, which playback does not have — control absent at baseline; reported as a gap needing a product decision
  - `[low]` `[patch]` IA: MismatchReported no-op assertion did not discriminate — also dispatched while in sync
  - `[low]` `[reject]` IA: the 2-look method was loaded but not played on the emulator — both methods are played in AppShellSolveTest; for this cube the moves coincide
  - `[low]` `[reject]` IA: TWO_LOOK is warned, not restored, and only the text is tested — the item allows warning; replacement itself is baseline behaviour
  - `[low]` `[reject]` IA: skippedSince affects every resume path and all skip kinds — intended: a skipped Stage Lesson is not offered again
  - `[false]` `[reject]` IA: the solve-again hint shows where switching back and pressing Back could reach step 1 — a locked virtual history starts at the moved Expected State, so physical history cannot start at the input
  - `[low]` `[reject]` IA: cache statuses and solver statuses can differ — same as the first BH row
  - `[medium]` `[defer]` IA: no test pins a Quick Check during a pending build, and the later restart drops it — pre-existing: Quick Check does not bump the revision and baseline restart did the same
  - `[low]` `[reject]` IA: preferred-play test asserts Case order, not alternative Algorithm ids — shipped content has no alternative Algorithm per Case
  - `[false]` `[reject]` IA: recreation test keeps the same ViewModel — Activity recreation retains the ViewModel
  - `[low]` `[reject]` IA: practice hold is not saved across recreation — same as the BH practiceStarting row
  - `[low]` `[reject]` IA: CI upload proven only by YAML test — an upload can only be observed on a failing workflow run; reported as a gap
  - `[maybe-false]` `[reject]` IA: oracle independence rests on the file header — would need a second hand transcription from the sheets; if true it is low
  - `[false]` `[reject]` IA: placement badge distinction and disabled colours are additions — both are needed to match the Stage rows and to draw the disabled state
  - `[low]` `[reject]` IA: product choices taken instead of reported — each is an alternative the item text allows; surfaced in the run report for the product owner

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL
- `./gradlew --no-daemon -p build-logic test` -- expected: BUILD SUCCESSFUL

**Manual checks (if no CLI):**
- Emulator (port 5580, e.g. `emulator -avd GalaxyS24FE_API36 -port 5580`, see docs/emulators.md; shut it down after; target only emulator-5580 with adb -s): enter via Solve > Enter colors the cube U=WWWWWWWWW R=RRRRRRYYY F=GGGGGGYYR D=ORGBYGOOB L=OOOOOOBYG B=BBBBBBRYY, Accept, follow on my cube, choose 2-look then Full OLL+PLL, tap Done to the end; save screenshots and a short README under docs/evidence/gh-503/. Real-cube check stays an open gap.

## Auto Run Result

Status: done

**Summary:** the listed GH #503 items (except AppShell extraction) are fixed or pinned by tests. Gaps: no real-cube run; Solution Playback has no "I did something else" control to drive (retro item 226, parity test only); the CI upload is only observable on a failing workflow run.

**Files changed:** SessionHost.kt (check restore, skipped-Lesson end), AppShell.kt (practice hold, entry write, check exits, style wiring), PlacementFlowViewModel.kt (entry write state), EntryLevelScreen.kt (warning), LessonScreen.kt and QuickCheckButton.kt (held card, disabled while pending), SolutionStyles.kt, SolvePlaybackScreen.kt and MethodSolverFactory.kt (restart chaining, re-issue, hint, cache key), ChooseEntryLevel.kt and PersistenceModule.kt (fresh mastery), SolveByMethod.kt, FasterLastLayer.kt, TwoLookMastery.kt, en.json (two strings), ci.yml (result upload), tests and the Case identity oracle, docs/evidence/gh-503/.

**Review:** 38 findings; patched 6 entries (1 medium, 5 low), 7 deferred (see frontmatter), the rest rejected with reasons in the triage log. Follow-up review recommended: false.

**Verification:** after the patches, `./gradlew --no-daemon spotlessCheck build` and `-p build-logic test` succeeded (3850 tests, 0 failures, 7 skipped). Emulator run on port 5580: docs/evidence/gh-503/README.md.

**Residual risks:** real-cube playback unproven; product owner should confirm the choices listed in Design Notes plus the two new Learner strings.
