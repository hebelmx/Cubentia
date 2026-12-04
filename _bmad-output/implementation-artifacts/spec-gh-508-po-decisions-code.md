---
title: 'GH #508 approved product decisions that need code'
type: 'bugfix'
created: '2026-12-03'
status: 'done'
baseline_revision: 'd794ff77051329b8ddc5d512acb368376eec499b'
review_loop_iteration: 0
followup_review_recommended: false
context:
  - '{project-root}/AGENTS.md'
warnings: [multiple-goals, oversized]
deferred:
  - summary: >-
      Outlined secondary buttons do not all take DESIGN.md's button-secondary text colour (ink-primary) and md radius.
    evidence: |-
      SecondaryButton keeps ButtonDefaults.outlinedButtonColors() and outlinedShape; only ReviewButton, the FirstSolveMilestone buttons and a few call sites override them, as before this change.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/theme/SecondaryButton.kt
    severity: low
  - summary: >-
      Hand-drawn interactive outlines still use hairline, about 1.3:1: Solution style chips, Move keys, Teaching Mode switcher and Library filter chips.
    evidence: |-
      SolvePlaybackScreen.kt style chip border, MoveKeyBar.kt, TeachingModeSwitcher.kt use tokens.hairline; FilterChip inherits colorScheme.outline = hairline. The decision covers the secondary button only.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/solve/SolvePlaybackScreen.kt
    severity: low
  - summary: >-
      After an Unknown check that follows a mismatch, a later matching but unverified Partial offers adopt or re-solve from the older Full observation again.
    evidence: |-
      quickObserved keeps syncState and observed for such a Partial and clears unknownAfterMismatch; the same offer follows a mismatch without any Unknown check.
    location: >-
      core/application/src/main/kotlin/dev/cubentia/application/session/Reduce.kt quickObserved
    severity: low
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

### 2026-12-03 — Review pass
- verdicts: 26 findings — high 0, medium 0, low 15, false 11, maybe-false 0
- findings:
  - `[false]` `[reject]` (blind) A Partial mismatch followed by an unexplained full scan leaves no adopt or re-solve — it happens, and it is the decision read as written: an Unknown check that follows a mismatch hides both, whatever it saw (matrix row "Unexplained Unknown after mismatch"). Raised for the product owner under Residual risks.
  - `[low]` `[patch]` (blind) The `unknownAfterMismatch` KDoc reason fits only the unreadable kind — reworded for both. The `SEEN` strip is left as it is: the decision covers the two actions only.
  - `[low]` `[reject]` (blind) A restyle drops a Learner-started capture silently while the old card stays — needs a capture started inside a style build of about a second; today's drop is just as silent, and a re-offer adds a branch.
  - `[false]` `[reject]` (blind) A build cancelled by `sessionMoved` records nothing — a cancelled build returns no result, so none is discarded; every completed result the screen drops is recorded.
  - `[low]` `[reject]` (blind) The record is cleared by the next start, uses the ViewModel's effect ids and could land in a later session — `lastDiscarded` is a last-record field that every start clears and no production code reads; separate ids or session identity would add plumbing.
  - `[low]` `[patch]` (blind) EXPERIENCE.md row *Adopt observed* did not state the new exception — corrected through `bmad-ux`.
  - `[low]` `[defer]` (blind) The shared button does not set DESIGN.md's `button-secondary` text colour and radius everywhere — every outlined button used these defaults before; deferred. Its drawn disabled border is patched in the verification-gap row.
  - `[low]` `[defer]` (blind) Hand-drawn interactive outlines (style chips, Move keys, Teaching Mode switcher, Library filter chips) still use `hairline` — pre-existing, not the secondary button; deferred.
  - `[low]` `[patch]` (blind) The rewritten partial-capture route test lost its instruction and Accept assertions — restored with the blank Editor's values.
  - `[false]` `[reject]` (blind) The never-passed *Cube fundamentals* line is pinned without a decision — the intent directs the existing open-or-finished rule unless the decision requires otherwise, and it does not.
  - `[low]` `[patch]` (blind) Two reducer tests accepted either adopt or re-solve — each flag is now asserted against the session kind.
  - `[low]` `[defer]` (edge) A later matching but unverified Partial ends the hiding while the older Full observation is still held — the same offer follows a mismatch without any Unknown check; the decision speaks of the Unknown check only.
  - `[false]` `[reject]` (edge) A fresh unexplained Full scan cannot be adopted — same as the first blind row: intended by the decision as written.
  - `[low]` `[reject]` (edge) A re-solve in flight survives an Unknown check followed by a new full mismatch before it completes — the guard predates this change and the window needs two camera checks within one solve; a fix adds a guard.
  - `[low]` `[reject]` (edge) A Learner-started capture pending during a restyle is dropped with no re-offer — same as the third blind row.
  - `[low]` `[patch]` (edge) The `SecondaryButton` KDoc claims every outlined button while debug tools keep raw ones — now says shipped main and camera sources.
  - `[low]` `[patch]` (verification-gap) The disabled `hairline` border was checked only on the helper — a disabled retake *Cancel* is now sampled in both themes.
  - `[low]` `[reject]` (verification-gap, other) The re-solve guard compares revision and `canResolveObserved` only — same as the third edge row.
  - `[false]` `[reject]` (intent) The literal rule hides actions backed by a fresh full scan — same as the first blind row.
  - `[low]` `[patch]` (intent) EXPERIENCE.md said a later known result offers the actions again, broader than the code — corrected through `bmad-ux`.
  - `[false]` `[reject]` (intent) The shell test covers only the Verified restyle — the card derives from `SessionState` alone, and the reducer test covers mismatch, hidden and touched-layer states.
  - `[false]` `[reject]` (intent) Recognize and the solved outcome do not say "already reached" — the item named by the intent is the Learn re-placement suggestion; the solved outcome makes no Stage suggestion.
  - `[false]` `[reject]` (intent) Contrast is proven on the token and a source scan, with hand-drawn outlines and debug buttons outside — the secondary button is the shared component, whose drawn border is sampled; the rest are the deferred and patched rows above.
  - `[false]` `[reject]` (intent) A nothing-read fallback changes more than the note — the action item itself names the blank Editor with the old note; the dropped assertions are the patched blind row.
  - `[false]` `[reject]` (intent) The discard record is reached through a race and its shell test may be timing sensitive — Main is an unconfined test dispatcher and composition does not run without a rule call, so the order is fixed; the cancel path is the fourth blind row.
  - `[false]` `[reject]` (intent) Screens came from an uncommitted test and `sprint-status.yaml` is unchanged — the intent asks for recorded evidence, which is committed with its method; tracking updates belong to the caller.

## Design Notes

- Decision 1 is read literally: both kinds of Unknown (unreadable and unexplained) count when the check was applied with the Sync State already in mismatch. The first check that creates a mismatch does not "follow" one.
- Decision 3: `StageProgress` never locks the first Stage, so main already shows "already reached" for a passed one; the decision does not ask for anything else for a never-passed one, so the open-or-finished rule stays. Tests and the EXPERIENCE.md wording only.
- Decision 4 uses the existing `ink-secondary` token (as *Beta* label and *Expected* badge borders do) instead of a new color; `hairline` stays for dividers and surfaces.

## Verification

**Commands:**
- `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk; ./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL.

**Manual checks:**
- Before/after images in `docs/evidence/gh-508/` show the visible changes (decisions 1, 2, 4, 5).

## Auto Run Result

**Summary:** Five of the six decisions needed code; the first-Stage one was already met and is now pinned. An Unknown Quick Check applied while already in mismatch hides adopt and re-solve (reducer flag `unknownAfterMismatch`). A style change on the real cube keeps the Sync State and Quick Check evidence (`SolvePlaybackStarted.restyle`). A passed first Stage reads "already reached"; a never-passed *Cube fundamentals* reads the same, because the first Stage is never locked. Every shipped secondary button has an `ink-secondary` border. A scan fallback that read no non-center sticker opens the blank Editor. A stale method solve is recorded by `MethodSolveDiscarded`.

**Files changed:**
- `core/application/.../session/{Reduce,SessionState,SessionEvent}.kt`, `TRANSITIONS.md` -- decisions 1, 2 and 6.
- `app/.../ui/solve/SolutionStyles.kt`, `ui/shell/AppShell.kt` -- restyle flag and discard report.
- `app/.../ui/solve/SolveFlowViewModel.kt` -- nothing-read fallback.
- `app/.../ui/theme/SecondaryButton.kt` and the outlined-button call sites in main and camera sources -- decision 4.
- Tests in `core/application`, `app/src/test`, `app/src/testDebug`.
- DESIGN.md, EXPERIENCE.md, UX memlog (through `bmad-ux`); `docs/evidence/gh-508/`.
- Specs 10.29, gh-261 and gh-252: closed deferral and residual-risk text pruned.

**Review findings:** 26 findings. Patched: 7 rows, all low (KDoc of the new flag and of the shared button, two EXPERIENCE.md wordings, restored route-test assertions, per-kind flag assertions, drawn disabled border). Deferred: 3, all low (frontmatter). Rejected: 11 false and 5 low, reasons in the Review Triage Log.

**Follow-up review recommended:** false (patched: high 0, medium 0, low 7).

**Verification:** `./gradlew --no-daemon spotlessCheck build` -- BUILD SUCCESSFUL after implementation and again after the review patches. Before/after screens from a headless `emulator-5582` are in `docs/evidence/gh-508/`. CI's cornerR8 and release011 commands were not run: no source set was added or moved. No physical device.

**Residual risks:**
- Decision 1 as written also covers a fresh unexplained full scan that follows a mismatch (for example after *Scan all 6 faces*): it cannot be adopted or re-solved. The product owner may want only the unreadable kind hidden.
- A build cancelled before it completes records nothing, so the discard record covers only a result that arrives stale.
- Welcome, Recognize and Placement outlined buttons got the darker border with all others; their behaviour and wording are unchanged.
