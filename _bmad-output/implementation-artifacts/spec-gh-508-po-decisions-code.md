---
title: 'GH #508 approved product decisions that need code'
type: 'bugfix'
created: '2026-12-03'
status: 'in-review'
baseline_revision: 'd794ff77051329b8ddc5d512acb368376eec499b'
review_loop_iteration: 0
followup_review_recommended: false
context:
  - '{project-root}/AGENTS.md'
warnings: [multiple-goals, oversized]
deferred: []
---

<intent-contract>

## Intent

**Problem:** Six product-owner decisions of 2026-12-03 on GitHub #508 are not yet met or not yet proven: (1) `epic-10-deferred-10.29-unknown-after-mismatch-actions`, an Unknown Quick Check that follows a mismatch must hide the adopt and re-solve actions; (2) `epic-15-retro-item-212`, a style change on a physical cube must keep the earlier Quick Check result; (3) `issue-252-deferred-stage1-already-reached-copy`, a suggestion for an already-passed first Stage says "already reached"; (4) `issue-261-deferred-secondary-button-hairline-3to1`, the secondary button border must meet 3:1 in every theme; (5) `issue-321-deferred-partial-scan-note-over-empty-net`, no "Your scan is here" note when no sticker was read; (6) `epic-15-deferred-15.3-method-result-discard-unrecorded`, a discarded solver result on the style screen is recorded in the session record.

**Approach:** Change the reducer, the two shared UI pieces and the Solve flow only where a decision is unmet, pin each decision with tests, and bring DESIGN.md and EXPERIENCE.md up to date through the `bmad-ux` skill.

## Boundaries & Constraints

**Always:** All session changes go through `SessionEvent` -> `reduce()` (AD-3); a new event or event field gets its `TRANSITIONS.md` entry. Learner text only from content strings; no new copy. DESIGN.md/EXPERIENCE.md change only through Skill `bmad-ux`; its `.memlog.md` only via `uv run _bmad/scripts/memlog.py append`. Gradle always with `--no-daemon`; emulator-5582 only. Before/after evidence for visible changes under `docs/evidence/gh-508/` with a short README.

**Never:** No other #508 item. No edit to PRD, architecture spine, epics, `_bmad/`, `.claude/skills/`. No flag-level, manifest, dependency or source-set change. No deleted tracked file, no weakened test. No change to Welcome or Recognize Placement.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Unreadable Unknown after mismatch | Full mismatch, then empty or inconsistent Partial check | Card says "I can't tell what changed."; no *Use my cube as it is now* (Lesson adopt, playback re-solve); `AdoptObserved` ignored; no re-solve progress/error line | A re-solve in flight is dropped |
| Unexplained Unknown after mismatch | Sync State mismatch, then a readable check no candidate explains (some or all faces) | Same hiding; *Scan all 6 faces* and playback *Undo* keep their rules | — |
| Unknown not following a mismatch | Predicted/verified, then unexplained Full check | Adopt / re-solve offered as today (this check is the first mismatch) | — |
| Known result later | After a hidden state, a non-Unknown Full mismatch check | Adopt / re-solve offered again | — |
| Style change, physical | Playback at step 1 on the real cube holding a Quick Check result (verified, or mismatch) | New Moves at step 1, still physical, same Sync State, result card, observation and touched layers | A pending capture is dropped as today |
| Style change, virtual or other start | Virtual playback, or a restart whose input is not the Expected State | As today | — |
| Passed first Stage | Learn re-placement suggests *Cube fundamentals* (Stage 1 completed or skipped) or a finished *First cross* | "You've already reached *Stage*." + *Open Stage*, no write | — |
| Never-passed Cube fundamentals | Learn re-placement, no progress on it | Same "already reached" line (existing open-or-finished rule: Stage 1 is never locked); Welcome still "Start at Cube fundamentals?" | — |
| Secondary button | Any enabled outlined button, light or dark | 1dp `ink-secondary` border, >= 3:1 on every surface; disabled keeps the faint `hairline` | — |
| Scan fell back, nothing read | Payload with 54 nulls, or centers only | Blank unseeded Editor with "No scan this time. Enter your cube's colors here." (closes without discard prompt) | — |
| Scan fell back, one sticker read | One non-center sticker | Seeded Editor with "Your scan is here. ..." as today | — |
| Stale style build | `MethodSolve` completes at an older session revision | Session `lastDiscarded` = `EffectResultDiscarded(effectId, issued, current)`; nothing else changes; rebuild/revert as today | Idle session: ignored |

</intent-contract>

## Code Map

All paths from the repo root; line numbers at baseline.

- `core/application/src/main/kotlin/dev/cubentia/application/session/SessionState.kt` (~185-205) -- `offersFullScan`, `canResolveObserved`, `canAdoptObserved`; `quickCheck` field ~173.
- `.../session/Reduce.kt` -- `reduce()` ~30-62 (clears quickCheck when leaving physical or Expected changes); `applied` ~140-190 (stale `QuickCheckObserved` early return ~146 is the model for a record-only event; playback gate ~158); `startPlayback` ~435-475; `discarded()` ~951; `quickObserved` ~1360-1405 (keeps Sync State and observation for unreadable checks; empty Partial early return ~1378).
- `.../session/SessionEvent.kt` (~99 `SolvePlaybackStarted`), `TRANSITIONS.md` (table + Quick Check prose ~280-330), `TransitionsTableTest.kt` (one row per event, sample builder), `QuickCheckSessionTest.kt`, `SolvePlaybackSessionTest.kt`, `StaleEffectTest.kt`.
- `app/src/main/kotlin/dev/cubentia/app/ui/lesson/LessonScreen.kt` (~790-812) and `ui/solve/SolutionPlayback.kt` (~495-560) -- card actions already follow `canAdoptObserved` / `canResolveObserved`; no change expected.
- `app/src/main/kotlin/dev/cubentia/app/ui/shell/AppShell.kt` -- `restartPlayback` ~477-486, `onChooseStyle` ~497, `onUseMyCube` ~520 (already re-checks `canResolveObserved`); `reachedFromLearn` ~685-702 (read only: already meets decision 3).
- `app/src/main/kotlin/dev/cubentia/app/session/RunScanColors.kt` -- which events set/keep run-scan colors; the style restart must keep passing them.
- `app/src/main/kotlin/dev/cubentia/app/ui/solve/SolutionStyles.kt` -- `choose` ~190, `start` ~215-235 (stale completion dropped, no record), `BuildRequest`; test `app/src/test/.../ui/solve/SolutionStyleViewModelTest.kt` (`revision` var, `tap` helper).
- `app/src/main/kotlin/dev/cubentia/app/ui/solve/SolveFlowViewModel.kt` (~195-207) -- `seededEditing`, `fellBackEditing`; test `SolveFlowViewModelTest.kt` ~163.
- Outlined buttons (border today = M3 default = `hairline`, ~1.3:1): every `OutlinedButton` in `app/src/main` and `app/src/camera/kotlin` (not `app/src/camera/debug`), plus `ui/scan/ScanReviewScreen.kt` `SecondaryButton` ~522-540. `ui/theme/{Tokens,Theme}.kt`; `app/src/test/.../ui/theme/ThemeTokensTest.kt` (contrast helpers).
- `app/src/test/kotlin/dev/cubentia/app/ui/shell/AppShellEntryLevelTest.kt` (~385-445, `seedCompleted`, `scanFromSheet`, `SCRAMBLE`) and `AppShellSolveTest.kt` (playback/style harness).
- `_bmad-output/planning-artifacts/ux-designs/ux-RubikXplorer-2026-10-29/` -- DESIGN.md `button-secondary` ~113 and Contrast ~166; EXPERIENCE.md Quick Check card row ~101 ("to be built"), Re-placement row ~137, Flow 3 ~268, Solution style text.

## Tasks & Acceptance

**Execution:**
- `SessionState.kt`, `Reduce.kt` -- remember whether the applied Quick Check was Unknown while the Sync State already was mismatch; `canAdoptObserved` and `canResolveObserved` are false while that result is held -- decision 1, enforced in the reducer so both hosts follow.
- `SessionEvent.kt`, `Reduce.kt`, `AppShell.kt` -- `SolvePlaybackStarted` gains an opt-in restyle flag set only by `restartPlayback`; for a physical `SOLVE_PLAYBACK` whose Expected State equals the new start, keep Sync State, `observed`, `quickCheck` (and decision 1's marker) and `touchedSinceVerified`, drop the pending capture -- decision 2 (main clears them today).
- `SessionEvent.kt`, `Reduce.kt`, `SolutionStyles.kt`, `AppShell.kt` -- a record-only event for a discarded `MethodSolve` result that sets `lastDiscarded` and nothing else; the ViewModel reports every completed result it drops as stale -- decision 6. A build cancelled before it completes yields no result and records nothing.
- `SolveFlowViewModel.kt` -- no read non-center sticker -> `fellBackEditing()` -- decision 5.
- `ui/theme` -- one shared secondary (outlined) button with the `ink-secondary` 1dp border; use it for every outlined button in main and camera sources; a test fails on a raw `OutlinedButton` there; contrast test for both themes -- decision 4.
- `TRANSITIONS.md` and tests -- every matrix row has a test, including the two first-Stage rows in `AppShellEntryLevelTest.kt` -- decisions 1-6.
- DESIGN.md, EXPERIENCE.md (+ UX memlog) via `bmad-ux` -- secondary border token; card hiding built; style change keeps the result; first-Stage rule stated without "to be built"; nothing-read fallback note.
- `docs/evidence/gh-508/` -- before/after images of the visible changes and a README mapping the six decisions to proof.

**Acceptance Criteria:**
- Given a physical Solution Playback showing a Verified Quick Check result at step 1, when the Learner picks another Solution style, then the card and Verified frame still show over the new Moves.
- Given a physical Lesson or playback offering *Use my cube as it is now*, when a following check is Unknown, then the button is gone from the screen.
- Given light or dark theme, when any enabled secondary button is drawn, then its border contrasts at least 3:1 with the surface.
- Given this change, when `spotlessCheck build` runs, then it passes.

## Spec Change Log

## Review Triage Log

## Design Notes

- Decision 1 is read literally: both kinds of Unknown (unreadable and unexplained) count when the check was applied with the Sync State already in mismatch. The first check that creates a mismatch does not "follow" one.
- Decision 3: `StageProgress` never locks the first Stage, so main already shows "already reached" for a passed one; the decision does not ask for anything else for a never-passed one, so the open-or-finished rule stays. Tests and the EXPERIENCE.md wording only.
- Decision 4 uses the existing `ink-secondary` token (as *Beta* label and *Expected* badge borders do) instead of a new color; `hairline` stays for dividers and surfaces.

## Verification

**Commands:**
- `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk; ./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL.

**Manual checks:**
- Before/after images in `docs/evidence/gh-508/` show the visible changes (decisions 1, 2, 4, 5).
