---
title: 'PO decisions 2026-12-03: camera readers ignore torch-on calibrations; net-hidden exception'
type: 'bugfix'
created: '2026-12-03'
status: 'done'
baseline_revision: '8d9f6b929167469a09ec6b7339512ba900fb660b'
review_loop_iteration: 0
followup_review_recommended: false
context:
  - '{project-root}/AGENTS.md'
warnings: [multiple-goals, oversized]
deferred: []
---

<intent-contract>

## Intent

**Problem:** Quick Scan's review and retakes (when the scan's own six centres are not valid), its face-by-face hand-over and Case capture still classify with the latest saved calibration, even one saved with the torch on, which the product owner decided on 2026-12-03 they must never do. AD-9/AD-10 and EXPERIENCE.md describe the old rule, and EXPERIENCE.md does not record the accepted net-hidden exception.

**Approach:** Those readers use the torch-less read (`CalibrationRepository.loadTorchless()`); the continuous Quick Scan live fallback and the calibration screen keep reading the latest (`load()`). Planning documents are brought up to date through the `bmad-correct-course` skill, which also records the net-hidden exception and closes its action item.

## Boundaries & Constraints

**Always:** Work only in this worktree (`/mnt/e/Dynamic/IndFun/Cubentia-torch`, branch `fix/po-torch-readers`); start every shell command with `cd /mnt/e/Dynamic/IndFun/Cubentia-torch &&`; `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`; every Gradle command uses `--no-daemon`. ARCHITECTURE-SPINE.md, EXPERIENCE.md, epics.md and sprint-status.yaml change only through Skill `bmad-correct-course`, run headless/unattended: the product owner's approval for this planning-document change is already given (2026-12-03). UX `.memlog.md` only via `uv run _bmad/scripts/memlog.py append`. Tests for each changed reader. The continuous Quick Scan live fallback keeps its tag-equals-lit-torch rule (`SavedCalibrationAnchor`, unchanged) on the latest calibration, and the calibration screen keeps reading the latest.

**Never:** No branch switch, push, PR or state-changing `gh` command; no `bmad-orchestrate` skill; never `./gradlew --stop`; never kill a process you did not start; no emulator or device; no write to any other checkout; no edit to `_bmad/` or `.claude/skills/`; no deleted tracked file; no weakened test (a test that pins the superseded rule is changed to pin the new one). No Room schema, repository selection, manifest, flag-level or dependency change. No new Learner text. No PRD edit. Never fill a scan from an expected state.

## I/O & Edge-Case Matrix

"Latest" = row `load()` returns; "kept" = what `loadTorchless()` returns.

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Quick Scan review, own centres not valid | Latest torch-on, torch-off kept; completed or early review | Review calibration is the kept torch-off one; a retake from it reads with that one | — |
| Quick Scan review, only torch-on saved | Same, nothing kept | Review calibration is null (as with none saved) | Retake reads as uncalibrated |
| Own six centres valid | Any saved state | Hand-off's own calibration, as today | — |
| Face-by-face hand-over | Latest torch-on, torch-off kept | Hand-over review, its retakes and *Enter colors instead* read with the kept one; none kept: none | — |
| Live continuous fallback | Latest torch-on | Camera still receives the latest (torch-on) one; tag rule unchanged | — |
| Calibration saved torch-on from a Quick Scan review | Torch-off one loaded | Live fallback receives the new one; classifying readers keep the torch-off one | Failed write: as today |
| Calibration saved torch-off from a Quick Scan review | Any | Both live and classifying readers use the new one | — |
| Case capture, torch-off kept | Latest torch-on | Corner capture classifies with the kept one | — |
| Case capture, only torch-on saved | Nothing kept | Calibration runs first (as without one), torch toggle starting off | — |
| Case capture calibration saved torch-on | Learner turned the torch on; no usable torch-off one | Stored; never classifies; calibration starts again, torch off | Failed write: as today |
| Case capture calibration saved torch-off | Default | Corner capture starts with the new one | — |
| Calibration screen from Settings | Latest torch-on | Reads the latest; torch off by default (PO decision 2026-12-05) | — |
| Calibration opened from a Quick Scan review (hand-over included) | Flash unit | Torch off by default (PO decision 2026-12-05); saved so, the next classifying reader uses it | — |

</intent-contract>

## Code Map

- `app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanActivity.kt`
  - `onCreate` load block ~182-207: `readsLatest` sends Quick Scan, calibration mode and Case capture to `load()`. Only calibration mode may keep `load()` for `scan.saved`; Quick Scan additionally needs the latest for the live fallback; Case capture and everything else use `loadTorchless()`. Case capture needs `scan.torchOn = false` set here (once, not on every recreation), since `torchOn` defaults to true and Case capture's calibration opens from this load.
  - `bindContinuous` ~679: `frameSource.savedCalibration { scan.saved }` is the live fallback; it must read a separate `@Volatile` latest field (e.g. `liveSaved`) in `GuidedScanViewModel` (~948, next to `saved`).
  - Classifying readers of `scan.saved`, correct once `saved` is torch-less: `reviewCalibration` ~1081, `switchToFaceByFace` ~1097, `fallBackToEditor` ~606-611, `handle` ~835-854 (`handoverReview`). Retakes read `from.calibration` (`GuidedScanFlow.reviewAfterRetake`), so they follow.
  - `saveCalibration` ~1215-1263: today `saved = if (isGuidedRun) guidedCalibration(centers) ?: saved else centers`. Every run except calibration mode must keep the torch-less one after a torch-on save; the live field takes `centers`. Case capture: build `CaseCaptureController` only from a torch-less `saved` that passes `StickerClassifier.isValid`; otherwise a fresh `GuidedScanPhase.Calibration()` with `torchOn = false`, `captureCalibration = false`, `calibrationMeterColor = null` (as `onCalibrate` ~412 resets them).
- `app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanFlow.kt` ~28-36 -- `guidedCalibration` (torch-less filter) now serves every classifying reader: rename/re-document (KDoc says Quick Scan and Case capture do not come here).
- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanFlow.kt` ~395-426 -- `handoverReview`/`handoverCenters` take `saved` as a parameter; read only. `kept.calibration` is built from the scan's own centres (`ContinuousFaceletMapper.exportHandoff`), not from a saved one.
- `core/application/src/main/kotlin/dev/cubentia/application/port/CalibrationRepository.kt` KDoc ~8-12; `app/src/main/kotlin/dev/cubentia/app/data/CalibrationDao.kt` KDoc -- name the readers of each read. `RoomCalibrationRepository` unchanged.
- Tests: `app/src/testDebug/kotlin/dev/cubentia/app/ContinuousQuickScanRouteTest.kt` (`quickScanAndItsHandOverStillReadATorchOnCalibration` ~1006 pins the old hand-over rule; `camera.savedCalibration()`, `showThreeFullyReadFaces`, calibration-from-review tests ~640-720 and ~1195-1265), `CaseRecognitionRouteTest.kt` (~222-250 pins the old Case capture rule; `saveCalibration`, `saveUnusableCalibration` helpers), `ScanRouteTest.kt` ~625-830 (Guided and Settings patterns, `keptSession`), `camera/CalibrationViewModelTest.kt` ~140-170 (comment names Guided only).
- Planning: spine `_bmad-output/planning-artifacts/architecture/architecture-RubikXplorer-2026-10-29/ARCHITECTURE-SPINE.md` AD-9 *Saved-calibration torch rule* ~272 (last sentence is the old rule), *Run-scan colors* ~273, AD-10 *Color Calibration rows* ~302-304. `ux-designs/ux-RubikXplorer-2026-10-29/EXPERIENCE.md` Color Calibration row ~45 ("Quick Scan (its hand-over included) and Recognize use calibrations as before", "Quick Scan and Recognize read the latest saved calibration"), Quick Scan capture row ~107, Recognize capture row ~108; sibling `.memlog.md`. `epics.md` ~2067 (Story 10.4 rescan AC). `_bmad-output/implementation-artifacts/sprint-status.yaml` ~4280 `issue-499-deferred-net-hidden-short-landscape`. `spec-gh-499-quickscan-screen.md` ~164 *Residual risks* names the net-hidden clause.

## Tasks & Acceptance

**Execution:**
- `GuidedScanActivity.kt`, `GuidedScanFlow.kt` -- split the latest (live fallback, calibration screen) from the torch-less classifying calibration; Case capture torch-on handling as in the matrix -- the PO decision.
- `CalibrationRepository.kt`, `CalibrationDao.kt`, `MainActivity.kt` (comments only where now wrong) -- document the readers.
- `ContinuousQuickScanRouteTest.kt`, `CaseRecognitionRouteTest.kt`, `ScanRouteTest.kt`/`CalibrationViewModelTest.kt` as needed -- one or more tests per matrix row and per changed reader (Quick Scan review, retake, hand-over, *Enter colors instead* from the hand-over, Case capture, saves).
- Planning documents via Skill `bmad-correct-course` (headless; write `_bmad-output/planning-artifacts/sprint-change-proposal-2026-12-03-po-torch-readers.md`, status approved by the PO 2026-12-03):
  - AD-9/AD-10: `load()` is read only by the continuous Quick Scan live fallback (tag must equal lit torch) and the calibration screen; Quick Scan's review and retakes when the scan's own six centres are not valid, the face-by-face hand-over and Case capture (and the Guided 6-face Scan and partial Quick Check, as before) use `loadTorchless()` and never classify with a torch-on calibration. Adjust the run-scan bullet only if now wrong.
  - EXPERIENCE.md: Color Calibration and Recognize capture rows state the same, superseding the old sentences in place, including Case capture's calibration starting with the torch off and running again after a torch-on save with no torch-off one (record these two as implementation choices carrying out the decision, not as PO wording). Quick Scan capture row records: at 640x312 and 767x332 dp, 200% font, the mapped net is not drawn under the longest cues (PO accepted 2026-12-03). Append the `.memlog.md` entry with `memlog.py append`.
  - epics.md Story 10.4 AC: a short dated annotation naming this SCP.
  - sprint-status.yaml: `issue-499-deferred-net-hidden-short-landscape` to `status: done` with a `resolution` naming the PO acceptance and the SCP; validate with the sprint planning script the skills use (`sprint_plan.py validate`).
- `spec-gh-499-quickscan-screen.md` -- remove only the net-hidden clause from *Residual risks* and record the pruning with this change.
- Evidence: no screenshots (no emulator or device).

**Acceptance Criteria:**
- Given the latest saved calibration is torch-on, when any of Quick Scan's review, its retakes, the face-by-face hand-over or Case capture classifies stickers, then it never uses that calibration.
- Given the same state, when the continuous Quick Scan analyses live frames or the calibration screen opens from Settings, then the latest calibration is read as before.
- Given the merged documents, when AD-9, AD-10 and EXPERIENCE.md are read, then no sentence still says those readers read the latest saved calibration, the net-hidden exception is in the Quick Scan capture row, and the action item is done.
- Given the finished change, when `./gradlew --no-daemon spotlessCheck build` runs, then it passes.

## Spec Change Log

### 2026-12-05 — PO decision after the acceptance gate failed
- **Trigger:** the gate failed commit 578b76d7: calibration opened from a Quick Scan review or from Settings started with the torch on, so a default save was silently unused.
- **Decision (product owner, 2026-12-05):** both start with the torch off (SCP 2026-12-05 po-calibration-torch-off). With the Guided review already off, every calibration opens with the torch off. This supersedes the "torch on by default" cell of the matrix and the first paragraph of *Design Notes*, and resolves the one deferred item (now action item `po-torch-readers-deferred-calibration-torch-default`, done).
- **Merge:** origin/main (PRs #547-#554) merged. Recognize case now runs the Guided 6-face Scan (Story 11.4), so the corner Case capture of this spec has no app entry point; its code and tests stay until `story-11.4-deferred-remove-corner-capture`. The Recognize capture row of EXPERIENCE.md is main's. The silent restart of Case capture's calibration is therefore not reachable and gets no action item.
- **Also fixed:** the EXPERIENCE.md Color Calibration clause saying a torch mismatch offers to calibrate again; as built it brings no offer.
- **Verification (2026-12-05):** `./gradlew --no-daemon spotlessCheck build` -- BUILD SUCCESSFUL after the merge; `:app:testDebugUnitTest` 2122 tests, 7 skipped, 0 failed. `sprint_plan.py validate` passes. No emulator or device use. Tests that pinned the torch-on default were changed to pin the new one; torch-on saves are still covered by turning the torch on.
- **Code and tests:** `torchOn` defaults to off and opening calibration from any review sets it off. New route tests in `ContinuousQuickScanRouteTest` save with the defaults from Settings, from a retake's review and from the hand-over's review and assert the next review reads that calibration.

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 25 findings — high 0, medium 6, low 14, false 5, maybe-false 0
- findings:
  - `[low]` `[reject]` Blind: in-memory calibration can differ from the repository after a failed opening read and a torch-on save — needs a database read failure followed by a successful write; it errs towards not using a torch-on calibration, and the fix hands the save path a repository read.
  - `[medium]` `[defer]` Blind: calibration from a Quick Scan review or Settings starts torch on and may then classify nothing — real; the default is a standing product-owner decision this intent does not change; recorded in `deferred`.
  - `[low]` `[reject]` Blind: Case capture restarts calibration silently after a torch-on save — happens only when the Learner turns the torch on there; a fix needs new Learner copy.
  - `[false]` `[reject]` Blind: an older kept calibration can now drive classification and the impact analysis omits it — this is the decision itself ("use the torch-less read"), and AD-10 already says row 2 may hold an older calibration.
  - `[low]` `[patch]` Blind: Stories 10.21 and 11.3 in epics.md still imply the old rule — dated annotations added through bmad-correct-course, SCP updated.
  - `[medium]` `[patch]` Blind: *Enter colors instead* on the hand-over viewfinder after Guided captures, and the only-torch-on capturing hand-over, were untested — tests added.
  - `[low]` `[patch]` Blind: assertReadsUncalibrated did not check what the retake reads — retaken stickers now asserted.
  - `[low]` `[patch]` Blind: Case capture save cases are thin and the rewritten shutter test dropped its held-calibration assertion — assertion restored; the unusable-kept save and the failed write share newCaseCapture and the failure branch already tested, so no further test.
  - `[low]` `[reject]` Blind: save/load split is muddier than documented — liveSaved is indeed read only by the live fallback; a split result of the two opening reads needs a database failure and degrades to "no calibration".
  - `[low]` `[reject]` Blind: net-hidden exception does not name the cues or cross-reference — "the longest cues" is the product owner's wording and the evidence README is a dated record.
  - `[low]` `[reject]` Edge: failed opening read then torch-on save leaves saved null — same as the first blind row.
  - `[low]` `[reject]` Edge: Case capture calibration restarts silently and can repeat — same as the silent-restart blind row.
  - `[medium]` `[defer]` Edge: review-opened calibration keeps the torch-on default and is then ignored by reviews — same deferred entry.
  - `[medium]` `[patch]` Gap: no test with a saved calibration on the viewfinder's *Enter colors instead* — two tests added that tap during the last capture's freeze; they fail if liveSaved is passed.
  - `[low]` `[patch]` Gap: the captureCalibration reset assertion was vacuous — both fields are now seeded before the torch-on save.
  - `[low]` `[reject]` Gap (other): docs/evidence/gh-po-2026-12-03/README.md names the old function and removed tests — a dated evidence record of an earlier change.
  - `[false]` `[reject]` Intent: Case capture behaviour beyond the criteria — without it the default save could never be read by Case capture; recorded as implementation choices.
  - `[medium]` `[defer]` Intent: Quick Scan review calibration still starts torch on — same deferred entry.
  - `[false]` `[reject]` Intent: the calibration-screen test asserts view-model state — that screen shows nothing derived from the loaded value, so the field is its only observable.
  - `[false]` `[reject]` Intent: the live fallback's tag rule is not exercised at route level — the rule is unchanged and covered by ContinuousSavedCalibrationTest in :core:domain.
  - `[low]` `[patch]` Intent: only-torch-on tests did not assert retake colours — fixed with the assertReadsUncalibrated patch.
  - `[medium]` `[patch]` Intent: no new viewfinder *Enter colors instead* test — fixed with the freeze-window tests.
  - `[low]` `[patch]` Intent: no only-torch-on variant of the capturing hand-over — test added.
  - `[low]` `[reject]` Intent: in-memory filter and repository read can differ after a failed read — same as the first blind row.
  - `[false]` `[reject]` Intent: spec-gh-499 pruning is not asked for — the build workflow's spec-deferral pruning fact requires it.

## Design Notes

Case capture never lights the torch, but its calibration screen defaults to torch on. Left so, a Learner with no torch-off calibration would save one Case capture may not read and be sent to calibrate again with the torch on again. Starting that calibration with the torch off (as GH #501 did for a calibration from a Guided review) avoids the loop; a Learner who turns the torch on anyway is asked to calibrate again, like the GH #505 unusable-calibration rule.

## Verification

**Commands:**
- `./gradlew --no-daemon :app:testDebugUnitTest` -- expected: pass
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL

## Auto Run Result

Status: done

**Summary:** Quick Scan's review and retakes (own six centres not valid), its face-by-face hand-over and Case capture now classify only with the torch-less calibration (`loadTorchless()`, and the same filter after a save). The continuous live fallback and the calibration screen keep reading the latest. AD-9, AD-10, EXPERIENCE.md and epics.md were updated through `bmad-correct-course`; the net-hidden exception is recorded and its action item is done.

**Implementation choices (not product-owner wording):** calibration opened by Case capture starts with the torch off; saved with the torch on and with no usable torch-off calibration, it is stored and calibration starts again.

**Files changed:**
- `app/src/camera/.../GuidedScanActivity.kt` -- `saved` (classifying) split from `liveSaved` (live fallback); Case capture torch and restart handling.
- `app/src/camera/.../GuidedScanFlow.kt` -- `guidedCalibration` renamed `torchlessCalibration`.
- `CalibrationRepository.kt`, `CalibrationDao.kt` -- KDoc names the readers.
- `ContinuousQuickScanRouteTest.kt`, `CaseRecognitionRouteTest.kt`, `ScanRouteTest.kt`, `CalibrationViewModelTest.kt`, `GuidedScanFlowTest.kt` -- tests per changed reader.
- `ARCHITECTURE-SPINE.md`, `EXPERIENCE.md`, `.memlog.md`, `epics.md`, `sprint-change-proposal-2026-12-03-po-torch-readers.md`, `sprint-status.yaml`, `spec-gh-499-quickscan-screen.md` -- planning records.

**Review:** 25 findings. Patched entries: 1 medium (viewfinder *Enter colors instead* tests), 4 low (reset assertion, uncalibrated retake assertion, restored Case capture assertion, epics annotations). Deferred: 1 medium (torch default on review/Settings calibration). Rejected, with reasons in the triage log: failed-read divergence, silent Case capture restart, older kept calibration, save/load split, net-hidden record detail, stale dated evidence README, Case capture extra behaviour, view-model-level Settings test, tag-rule route coverage, spec-gh-499 pruning.

**Follow-up review recommended:** false (one medium patch, tests only).

**Verification:** `./gradlew --no-daemon spotlessCheck build` -- BUILD SUCCESSFUL on the final code; `:app:testDebugUnitTest` 2031 tests, 7 skipped, 0 failed. `sprint_plan.py validate` run on sprint-status.yaml. No emulator or device use.

**Residual risks:** behaviour is proven on the JVM (Robolectric) only. A torch-on save from Case capture's calibration restarts calibration with no message.
