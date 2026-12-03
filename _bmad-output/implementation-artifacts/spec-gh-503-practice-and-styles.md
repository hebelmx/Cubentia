---
title: 'GH #503: practice, Quick Check, entry level and solution style small fixes and missing tests'
type: 'bugfix'
created: '2026-12-03'
status: 'in-progress'
review_loop_iteration: 0
followup_review_recommended: false
context: ['{project-root}/AGENTS.md']
warnings: ['multiple-goals', 'oversized']
deferred: []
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

## Review Triage Log

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL
- `./gradlew --no-daemon -p build-logic test` -- expected: BUILD SUCCESSFUL

**Manual checks (if no CLI):**
- Emulator (port 5580, e.g. `emulator -avd GalaxyS24FE_API36 -port 5580`, see docs/emulators.md; shut it down after; target only emulator-5580 with adb -s): enter via Solve > Enter colors the cube U=WWWWWWWWW R=RRRRRRYYY F=GGGGGGYYR D=ORGBYGOOB L=OOOOOOBYG B=BBBBBBRYY, Accept, follow on my cube, choose 2-look then Full OLL+PLL, tap Done to the end; save screenshots and a short README under docs/evidence/gh-503/. Real-cube check stays an open gap.
