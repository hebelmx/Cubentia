---
title: 'GH #496/#501/#505: product-owner follow-up decisions of 2026-12-03 (round two)'
type: 'bugfix'
created: '2026-12-03'
status: 'done'
review_loop_iteration: 0
followup_review_recommended: true
context: []
baseline_revision: 'c5768af4d6326ddbd7c6b4d167bd58eb57d29b37'
warnings: ['multiple-goals', 'oversized']
deferred:
  - summary: >-
      Resolved 2026-12-03 (see Spec Change Log): the architecture spine did not describe the second calibration row;
      AD-10 names only Learner resets as deletes and the ER diagram showed at most one Color Calibration.
    evidence: |-
      CalibrationDao.dropKeptTorchless deletes the kept row on a torch-off save. The spine changes only through
      bmad-architecture.
    location: >-
      _bmad-output/planning-artifacts/architecture/architecture-RubikXplorer-2026-10-29/ARCHITECTURE-SPINE.md
    severity: low
---

<intent-contract>

## Intent

**Problem:** Round one (`spec-gh-496-501-505-po-decisions.md`) made the Guided 6-face Scan ignore torch-on calibrations, but calibration starts with the torch on, so a calibrate-from-review result is ignored and replaces the torch-off one. Three related behaviours also needed a product-owner decision.

**Approach:** Apply the five product-owner decisions of 2026-12-03: (1) calibration opened from a Guided Scan review starts with the torch off; (2) calibration opened from Settings keeps torch on by default but must not lose an existing torch-off calibration the Guided Scan needs; keeping both is a small change (a second row in the same table, no schema migration), so both are kept; (3) a partial Quick Check ignores torch-on calibrations, same rule as the Guided Scan; (4) after 30 consecutive failed frames the detector is unavailable only for that scan session and is tried again when the scan screen next opens; (5) in Recognize, after a rejected shutter tap, the glare, blur and low-light lines take priority over "Try a plain, light surface.". Record the changed planning decisions with minimal dated edits.

## Boundaries & Constraints

**Always:** "Latest saved calibration" stays what Quick Scan (hand-over included) and Case capture read. Calibration is written only through `UpdateCalibration`/`ResetCalibration`; reset erases everything. Load, tensor-contract and inference failures stay latched until the process restarts. Camera code stays in `app/src/camera*`.

**Never:** No Room schema change, new entity, new copy, new UI element or feature release level change. Do not change which calibration Quick Scan or Case capture reads. Calibration opened from a Quick Scan review (or its hand-over) and from Settings keeps starting with the torch on. Never edit `_bmad/`, `.claude/skills/`, `prd.md`, `ARCHITECTURE-SPINE.md`, or a `.memlog.md` by hand; never delete tracked files.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| Calibrate from Guided review (full Quick Check included) | device with flash | torch starts off; toggle still works | none |
| Calibrate from Quick Scan review or Settings | device with flash | torch starts on, as before | none |
| Torch-on save over torch-off or untagged | any entry point | latest = torch-on; the torch-off one is kept and read by torch-less scans | failed save changes nothing |
| Torch-on save over torch-on with a kept torch-off | repeat | kept torch-off survives | none |
| Torch-off save | any | it is both latest and torch-less; an older kept one is not read and the next torch-on save over a torch-less latest overwrites it; nothing is deleted | none |
| Only torch-on ever saved | torch-less scan | as uncalibrated | none |
| Reset calibration | both stored | both erased | none |
| Torch-on saved from a Guided review while a torch-off one exists | restarted scan | reads the torch-off one | none |
| Partial Quick Check, only torch-on stored | run-scan colours present / absent | run-scan colours used / full 6-face scan | none |
| Partial Quick Check, torch-on latest + kept torch-off | tutor effect | partial capture reading the kept one | none |
| Quick Scan, Recognize, torch-on latest + kept | any | read the torch-on (latest), as before | none |
| 30 failed frames in a row | live Quick Scan | card; session closed; stays through rotation and within that screen | none |
| Next Quick Scan screen after that | new engine | detector available, new session, new run of 30 | load failure then latches |
| Load, contract, inference failure then next screen | latched | card at once, as before | none |
| Shutter tap rejected, glare / blur / low light in view | corner view | that quality line | nothing captured |
| Shutter tap rejected, no quality problem | corner view | plain-surface line at once, until a complete view | nothing captured |

</intent-contract>

## Code Map

- `app/src/main/kotlin/dev/cubentia/app/data/CalibrationDao.kt` -- single row id 1 (`load`, `save` REPLACE, `reset` deletes all). Add the kept torch-off row (id 2) and a transactional replace.
- `.../data/RoomCalibrationRepository.kt`, `ColorCalibrationEntity.kt` (`of` sets id 1; `torchOn` null = torch-off) -- repository side.
- `core/application/src/main/kotlin/dev/cubentia/application/port/CalibrationRepository.kt` -- add a torch-less read. Fakes: `CalibrationViewModelTest`, `CalibrationTest`.
- `app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanActivity.kt` -- load (~line 180: torch-less for every flow that is not Quick Scan, calibration or Case capture, before `runScan`/`quickFaces`); review `onCalibrate` (~line 400, `torchOn = true`; use `isGuidedRun`); `saveCalibration` (~line 1190: a Guided run keeps its torch-less `saved` after a torch-on save).
- `.../GuidedScanFlow.kt` -- `guidedCalibration` (round one).
- `app/src/main/kotlin/dev/cubentia/app/MainActivity.kt` (~line 265) -- partial Quick Check: `hasCalibration` and run-scan colours from the torch-less read.
- `app/src/camera/continuous/.../LiteRtStickerCenterDetector.kt` -- `recordFailedFrame` uses `latchDisabled` (permanent); `retain` resets only after `close`. Seam KDocs in `StickerCenterDetector.kt`, `GuidedScanActivity` (QuickScanUnavailable in `GuidedScanScreen.kt`).
- `core/domain/.../recognition/CaseCapture.kt` -- `coaching` getter; `CornerHold.coaching` is only LOW_LIGHT, GLARE, BLURRED, PLAIN_LIGHT_SURFACE or null.
- Tests: `app/src/test/.../data/RoomCalibrationRepositoryTest.kt`, `app/src/testDebug/.../ScanRouteTest.kt`, `QuickCheckRouteTest.kt`, `ContinuousQuickScanRouteTest.kt`, `camera/continuous/DetectorFailedRunAndCloseTest.kt`, `CaseCaptureControllerTest.kt`.
- Planning: `EXPERIENCE.md` (Color Calibration, Quick Scan capture, Recognize capture, "Quick Scan unavailable"), `epics.md` (Stories 10.4, 10.5, 10.21, 10.32 round-one amendments), `sprint-change-proposal-2026-12-03-po-decisions-496-501-505.md`.

## Tasks & Acceptance

**Execution:**
- `CalibrationDao.kt`, `RoomCalibrationRepository.kt`, `CalibrationRepository.kt` -- keep the torch-off calibration beside a torch-on one; torch-less read -- decisions 2, 3.
- `GuidedScanActivity.kt`, `GuidedScanFlow.kt`, `MainActivity.kt` -- torch-less read for the Guided 6-face Scan and partial Quick Check; torch off from a Guided review -- decisions 1, 3.
- `LiteRtStickerCenterDetector.kt`, seam KDocs -- the failed-run state is cleared by the next `retain` -- decision 4.
- `CaseCapture.kt` -- quality lines first after a rejected tap -- decision 5.
- Tests for every matrix row.
- Planning documents -- minimal dated amendments via `bmad-correct-course`, unattended.
- `docs/evidence/gh-po-2026-12-03/` -- update proof and test output.

**Acceptance Criteria:**
- Given a stored torch-off calibration, when the Learner saves a torch-on one from Settings with the default torch, then the next Guided 6-face Scan reads the torch-off one and Quick Scan reads the torch-on one.
- Given a Guided review offering calibration on a device with a flash, when it is opened, then the torch toggle is off.
- Given only a torch-on calibration, when the tutor asks for a partial Quick Check, then it behaves as with no saved calibration.
- Given a Quick Scan that showed the card after 30 failed frames, when Quick Scan is opened again, then the live scan runs.

## Spec Change Log

- 2026-12-03, after the acceptance review (coordinator instruction): the delete of the kept row on a torch-off save departed from AD-10, so it is removed and the "Torch-off save" matrix row amended. AD-10 and the ER diagram now record the second row (`bmad-architecture`, unattended; PO decision 2026-12-03 to keep both calibrations), which resolves the deferred item. KEEP: the transactional copy, the torch-less read and the no-migration design.

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 23 findings — high 0, medium 8, low 14, false 1, maybe-false 0
- findings:
  - `[medium]` `[patch]` edge: after a capture a stale hold line outranks the latest faces after a rejected tap — `CornerHold.frameQualityCoaching` is now taken from every frame before any early return; the rejected-tap line reads it, else the plain-surface line; tests added.
  - `[low]` `[patch]` edge: a scan opened before the old engine closes inherits 1-29 failures — every `retain()` starts a new run; test added.
  - `[medium]` `[patch]` edge: a stale plain-surface line survives the early return and hides glare — same fix as the first row.
  - `[medium]` `[patch]` gap: a stale hold line overrides the new priority — same fix as the first row.
  - `[medium]` `[patch]` blind: stale hold line defeats decision 5, tests miss both sequences — same fix; both sequences tested.
  - `[low]` `[defer]` blind: AD-10 wording and the ER diagram no longer match two calibration rows — real; the spine changes only through `bmad-architecture`. Noted in the follow-ups proposal and deferred.
  - `[low]` `[reject]` blind: a torch-on save from a Guided review with nothing kept is ignored silently — needs the learner to turn the torch on; the owner asked for a line only where keeping both is not small, and a line adds copy.
  - `[low]` `[patch]` blind: decision 3's effect on torch-on-only learners not recorded — added to the proposal's impact analysis.
  - `[low]` `[patch]` blind: evidence cites a wrong test name — corrected, names checked.
  - `[low]` `[patch]` blind: no screen-level test of reopening after 30 failed frames — route test with the real detector and a fake session added.
  - `[low]` `[reject]` blind: no test of torch on from a Quick Scan hand-over review — the same `quickScanMode` branch as the tested Quick Scan review; `isGuidedRun` is false throughout.
  - `[medium]` `[patch]` blind: planning text states old and new rules side by side — superseded clauses marked or corrected, Recognize sentence reworded.
  - `[low]` `[patch]` blind: a new scan does not always start a new run — same fix as the second row.
  - `[low]` `[patch]` blind: the failed-run log reads like a permanent latch — reworded to "unavailable until the next scan"; a retry log line was not added.
  - `[low]` `[patch]` blind: DAO queries repeat the row ids as literals — built from the constants.
  - `[medium]` `[patch]` intent: round-one sprint-change proposal not amended although the intent asks — dated superseded markers added.
  - `[medium]` `[patch]` intent: superseded round-one clauses stand in EXPERIENCE.md and epics.md — same fix as the planning row above.
  - `[medium]` `[patch]` intent: stale coaching misses "quality lines first" — same fix as the first row.
  - `[low]` `[patch]` intent: no test runs offer, default torch, Save, restarted scan — route test added.
  - `[false]` `[reject]` intent: the Quick Scan hand-over review still starts torch-on — it belongs to Quick Scan (round one), which reads the latest calibration, so its result is not ignored.
  - `[low]` `[reject]` intent: no message when nothing torch-off is kept, or it was overwritten earlier — as the seventh row; lost values cannot be recovered and are recorded.
  - `[low]` `[reject]` intent: the Settings test skips the Settings screen — the Settings button only launches the same `CALIBRATION_MODE` intent the test uses.
  - `[low]` `[patch]` intent: reopening after a failed run tested only at the factory — same route test as above.

## Design Notes

Keeping both is small: the table already has an integer key, so row 1 stays "latest" and row 2 holds only the torch-off calibration a torch-on save would have replaced. No column, no migration, and every existing reader of `load()` is unaffected. So the decision's fallback (a warning line) is not used.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessApply spotlessCheck build :app:assembleDebugAndroidTest` (JDK 25, ANDROID_HOME) -- expected: BUILD SUCCESSFUL

## Auto Run Result

Status: done

**Summary:** The five product-owner follow-up decisions of 2026-12-03 are implemented. Both calibrations are kept (a second row, no schema migration), so the warning-line fallback of decision 2 is not used. Planning documents are amended through `bmad-correct-course` (unattended).

**Files changed:**
- `CalibrationDao.kt`, `ColorCalibrationEntity.kt`, `RoomCalibrationRepository.kt`, `CalibrationRepository.kt` -- keep the torch-off calibration beside a torch-on one; torch-less read.
- `GuidedScanActivity.kt`, `GuidedScanFlow.kt`, `MainActivity.kt` -- torch-less read for the Guided 6-face Scan and Quick Check; torch off from a Guided review.
- `LiteRtStickerCenterDetector.kt`, `StickerCenterDetector.kt` -- the failed-frame state lasts until the next scan; every scan starts its own run.
- `CaseCapture.kt`, `CornerHold.kt` -- the latest frame's quality line first after a rejected tap.
- `ContinuousScanEngine.kt`, `GuidedScanScreen.kt`, `QuickCheckCapture.kt`, `ScanOutcome.kt` -- comments.
- Unit and route tests.
- `EXPERIENCE.md` and its `.memlog.md`, `epics.md`, both sprint-change proposals of 2026-12-03; `docs/evidence/gh-po-2026-12-03/`.

**Review:** patched entries by verdict: medium 2, low 7; deferred 1 (see frontmatter); rejected findings and reasons are in the Review Triage Log.

**Follow-up review recommendation:** true. The patches after review (the new source of the rejected-tap line in `CornerHold`, the run reset on every `retain()`, and the planning supersession wording) were verified by tests and a read-through but seen by no independent reviewer.

**Verification:** `./gradlew --no-daemon spotlessApply spotlessCheck build :app:assembleDebugAndroidTest` BUILD SUCCESSFUL; 3615 JVM/Robolectric tests, 0 failures, 7 skipped.

**Residual risks:** no emulator or physical-device run. A torch-on calibration saved when no torch-off one is kept is still unused by the Guided 6-face Scan, with no line saying so. A torch-off calibration overwritten before this change cannot be recovered. The branch is behind `origin/main`.
