---
title: 'GH #496/#501/#505: product-owner decisions of 2026-12-03'
type: 'bugfix'
created: '2026-12-03'
status: 'done'
review_loop_iteration: 0
followup_review_recommended: false
context: []
baseline_revision: '56a68968bc7652e09fd9957bdf082bf8a39c3682'
warnings: ['multiple-goals', 'oversized']
deferred:
  - summary: >-
      Calibrating from a Guided scan review starts with the torch on, so on a device with a flash the saved result is
      ignored by the restarted Guided scan, can be offered again, and replaces any torch-off calibration.
    evidence: |-
      GuidedScanActivity onCalibrate sets torchOn = true (Story 10.21); the decision of 2026-12-03 makes the Guided
      6-face Scan ignore torch-on calibrations and asks for nothing more. Needs a product-owner decision.
    location: >-
      app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanActivity.kt (onCalibrate)
    severity: medium
  - summary: >-
      Torch-less flows outside the plain Guided 6-face Scan (partial Quick Check, Quick Scan's face-by-face hand-over)
      still read a torch-on calibration, and a partial Quick Check does not get the colours a Guided scan measured while
      that calibration is stored.
    evidence: |-
      MainActivity passes run-scan colours only when nothing is saved; the decision names the Guided 6-face Scan only and
      keeps Quick Scan unchanged.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/MainActivity.kt:280
    severity: low
---

<intent-contract>

## Intent

**Problem:** Four follow-ups waited for a product-owner decision (comments on GitHub #496, #501, #505, 2026-12-03): the Guided 6-face Scan reads with torch-on calibrations; a detector whose every frame fails is never reported unavailable; the detector's model session is never closed (and closing is one-way); a Recognize shutter tap on an incomplete corner view is silent.

**Approach:** (1) `epic-10-deferred-10-21-guided-scan-uses-torch-on-calibrations`: the Guided 6-face Scan ignores calibrations tagged torch-on (use a non-torch calibration, else the defaults / existing uncalibrated behaviour). (2) `issue-390-deferred-all-frames-fail-never-unavailable`: after 30 consecutive failed frames (convert or decode) the detector is reported unavailable; any good frame resets the count. (3) `issue-404-deferred-close-one-way-singleton` + `epic-10-deferred-10.32-detector-session-never-closed`: close the model session when the scan screen goes away (not on mere recreation such as rotation) and reopen it on the next scan; close stays safe against concurrent frames. (4) `epic-11-deferred-11.3-silent-shutter`: a Recognize shutter tap on an incomplete corner view shows the existing line "Try a plain, light surface." at once. Planning documents these change are updated minimally through the project's process, recording the decision and date.

## Boundaries & Constraints

**Always:** Stored calibration is never deleted or rewritten by item 1. Quick Scan (including its face-by-face hand-over and review retakes) keeps reading the saved calibration as today. Failure latches (model load, contract, inference, 30 frames) stay until process restart; only a close is reversible. Camera code stays in `app/src/camera*`. Learner text only from `en.json` (existing key `msg.scan.plain-light-surface`).

**Never:** Change feature release levels (`CASE_RECOGNITION` stays OFF). Add copy, UI elements, settings, or torch defaults. Change Quick Check partial scans or Case capture calibration choice. Edit `_bmad/`, `.claude/skills/`, or hand-edit `.memlog.md`; never delete tracked files.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| Guided, torch-on calibration | saved `torchOn == true`, Solve-tab or full-Quick-Check 6-face scan | scan runs as with no saved calibration; stored row untouched | none |
| Guided, torch-off/untagged | `torchOn` false or null | used as today | none |
| Quick Scan / partial Quick Check / Recognize | torch-on calibration | unchanged | none |
| Calibration saved from a Guided review | torch actually lit | stored as today; restarted Guided scan ignores it | none |
| 29 failed frames then a good one | convert, fill, decode or sample failures | count resets, detector available | frames skipped |
| 30 consecutive failed frames | any mix of those | unavailable; session closed; card shows, also when every frame fails before the detector | no retry |
| Scan screen finished | Quick Scan Activity gone for good | session closed after any in-flight frame | close errors swallowed |
| Rotation / recreation | same view model | session stays open | none |
| Next Quick Scan | after a plain close | session reopens lazily; not unavailable | load failure latches as today |
| Next Quick Scan after a failure latch | latched | card at once, as today | none |
| Shutter, incomplete corner | any rejected corner view | plain-surface line at once, stays until a complete view is seen | nothing captured |
| Auto frames, no tap | undetected | unchanged: line only after 3 s | none |

</intent-contract>

## Code Map

- `app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanActivity.kt` -- onCreate: engine creation (guard against a second create on recreation before `calibrationLoaded`), coroutine loading `scan.saved` (line ~181; `quickFaces` decides partial Quick Check); `analyze` Continuous branch returns on `frame.continuous ?: return` before the #390 detectorUnavailable check; `GuidedScanViewModel.saveCalibration` sets `saved`; `isGuidedRun`; `startBaseline`/`endBaseline` create/drop a second engine; `onCleared` shuts `analyzerExecutor`.
- `app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanFlow.kt` -- pure decisions; home of the calibration filter.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ScanFrameSource.kt` -- `read`: continuous catch calls `engine.countFailedFrame()` and delivers nothing.
- `app/src/camera/kotlin/dev/cubentia/app/camera/StickerCenterDetector.kt`, `ContinuousScanEngine.kt` -- seams (default no-op members keep test fakes).
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/LiteRtStickerCenterDetector.kt` -- `recordFailedFrame`, `latchDisabled`, `ensureSession`, `close`, all under `lock`.
- `.../continuous/ContinuousScanPipeline.kt` -- `analyse`: sample failure counts via detector; the end of `analyse` is the only fully good frame.
- `.../continuous/ContinuousScanEngineModule.kt` -- `PipelineEngine`.
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/CaseCapture.kt` -- `CaseCaptureController.onShutter` returns silently when `ScanAssembler.cornerView` is null; also the auto-capture path from `onFrame`. `CornerHold.coaching` is recomputed every frame.
- Tests: `app/src/testDebug/.../continuous/LiteRtStickerCenterDetectorFailureTest.kt` (`CountingStickerCenterSession`), `ContinuousScanEngineModuleTest.kt`, `ContinuousQuickScanRouteTest.kt`, `CameraXFrameSourceTest.kt`, `CaseRecognitionRouteTest.kt`, `core/domain/.../CaseCaptureControllerTest.kt`.
- Planning: `_bmad-output/planning-artifacts/ux-designs/ux-RubikXplorer-2026-10-29/EXPERIENCE.md` (line 45 Color Calibration torch, 106 Quick Scan capture "Unavailable", 107 Recognize capture, state row "Quick Scan unavailable"); `epics.md` ~2981 (detector unavailable AC).

## Tasks & Acceptance

**Execution:**
- `GuidedScanFlow.kt`, `GuidedScanActivity.kt` -- filter torch-on calibration for the Guided 6-face Scan at load and after a save from its review -- item 1.
- `LiteRtStickerCenterDetector.kt`, `StickerCenterDetector.kt`, `ContinuousScanPipeline.kt` -- consecutive-failure counter (30) reset by a good-frame signal; latch like other failures -- item 2.
- `ScanFrameSource.kt`, `GuidedScanActivity.kt` -- a failure that leaves the detector unavailable still reaches the screen so the card shows -- item 2.
- `StickerCenterDetector.kt`, `LiteRtStickerCenterDetector.kt`, `ContinuousScanEngine.kt`, `ContinuousScanEngineModule.kt`, `GuidedScanActivity.kt` -- reference-counted use: each engine retains, closing it releases; last release closes the session; retain reopens; view model closes its engines on the analyzer thread in `onCleared` and the baseline engine when it ends -- item 3.
- `CaseCapture.kt` -- a rejected manual shutter sets the plain-surface coaching until a complete view -- item 4.
- Tests for every matrix row.
- Planning documents -- minimal edits via `bmad-ux`/`bmad-correct-course`, unattended, recording PO decision 2026-12-03.
- `docs/evidence/gh-po-2026-12-03/README.md` -- per-item proof and test output.

**Acceptance Criteria:**
- Given a stored torch-on calibration, when a Guided 6-face Scan finishes, then its review is read without it and the stored calibration is unchanged.
- Given a camera whose every frame fails to convert, when 30 frames have failed in a row, then Quick Scan shows the unavailable card.
- Given a finished Quick Scan screen, when the next one opens, then the detector is available and runs on a new session; given a rotation, then the same session stays open.
- Given Recognize's corner viewfinder with an incomplete view, when the shutter is tapped, then "Try a plain, light surface." shows with no 3 s wait.

## Spec Change Log

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 26 findings — high 0, medium 4, low 20, false 2, maybe-false 0
- findings:
  - `[low]` `[patch]` blind: failed-frame run carries into the next scan — retain() on a closed detector now starts a new run; test added.
  - `[low]` `[reject]` blind: failures after the pipeline finished a frame (frameDone, delivery) never reach 30 — those are neither conversion nor decoding, which the intent limits the rule to; no such persistent throw was shown.
  - `[low]` `[patch]` blind: any analyzer exception counts, and EXPERIENCE.md omits that — counting predates this change (GH #438, #397); planning wording now says as built; narrowing rejected.
  - `[low]` `[reject]` blind: the tap line hides glare or low-light coaching — the owner chose this line for an incomplete view and the spec holds it until a complete view; a precedence rule would contradict "at once". Raised as a question.
  - `[medium]` `[defer]` blind: calibrating from a Guided review is ineffective by default and replaces the stored calibration — real; the fix (torch default or copy) is excluded by "Do nothing more".
  - `[low]` `[reject]` blind: an ignored calibration leaves no diagnostic line — debug logging was not asked for.
  - `[low]` `[patch]` blind: dead runScan assignment, stale KDocs, run colours unused by a later partial check — assignment removed, KDocs corrected; the partial-check part is deferred (second deferred item).
  - `[low]` `[reject]` blind: retain() can wait on the detector lock on main, and each scan reloads the model — only when a previous frame is still in flight; a second lock is not worth it; reload is what the intent asks.
  - `[medium]` `[patch]` blind: recreation guard untested — route test added, seen failing without the guard.
  - `[false]` `[reject]` blind: sprint status left unfinished — the entries record that GitHub tracks them, which is still true until merge; the spec's in-review state is this workflow step.
  - `[low]` `[patch]` blind: thin evidence — final output, per-class results and emulator run saved; Recognize calibration asserted.
  - `[low]` `[patch]` blind: weak tests — CalibrationViewModelTest expectations written out; the 200 ms join check left as is (it can only under-detect, and a stronger one needs hooks).
  - `[low]` `[patch]` edge: failure run survives release and retain — same fix as the first row.
  - `[low]` `[reject]` edge: post-pipeline throws restart the run at one — same refutation as the second row.
  - `[low]` `[reject]` edge: tap line overrides quality coaching — as the fourth row.
  - `[low]` `[reject]` edge: tap right after a reset or in a short gap flashes the line — the view was incomplete at the tap and the next complete frame clears it; fix adds timing state.
  - `[medium]` `[patch]` gap: recreation guard untested — same test as the ninth row.
  - `[low]` `[patch]` gap: leftover failed-frame notice outside the live scan untested — test added.
  - `[low]` `[patch]` gap: automatic-capture test never reached a capture — replaced by one that does.
  - `[low]` `[patch]` gap (other): failure run carry-over — same fix as the first row.
  - `[low]` `[reject]` intent: counted failures wider than "convert or decode" — as the third row; sampling is part of converting the frame.
  - `[low]` `[patch]` intent: planning text attributes as-built scoping to the owner — the proposal now separates the decision from "As built".
  - `[low]` `[reject]` intent: the line persists beyond "at once" — a one-frame line would not be readable; recorded as built.
  - `[medium]` `[defer]` intent: calibrate-from-review consequence — as the fifth row.
  - `[false]` `[reject]` intent: items beside the four decisions — spec and evidence are required by the run; the engine guard is needed for item 3's close.
  - `[low]` `[patch]` intent: native close/reopen only faked, paths tested in halves — instrumented emulator test of the real session added; the all-frames-fail halves meet at ScanFrame.detectorFailed and are left.

## Design Notes

"Guided 6-face Scan" is the PRD Glossary mode: the six-face live scan opened on its own (Solve tab and other callers, a full Quick Check included). Quick Scan's hand-over belongs to Quick Scan, which the decision leaves unchanged.

A good frame is one the pipeline finishes (detected, sampled, mapped), so a run of sampling failures after successful inference still counts as consecutive.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` (JDK 25, ANDROID_HOME) -- expected: BUILD SUCCESSFUL

## Auto Run Result

Status: done

**Summary:** The four product-owner decisions of 2026-12-03 are implemented; planning documents are amended through `bmad-correct-course` (unattended).

**Files changed:**
- `GuidedScanFlow.kt`, `GuidedScanActivity.kt` -- torch-on calibration ignored by the Guided 6-face Scan; engine close; failure notice.
- `LiteRtStickerCenterDetector.kt`, `StickerCenterDetector.kt`, `ContinuousScanPipeline.kt`, `ContinuousScanEngine.kt`, `ContinuousScanEngineModule.kt`, `ScanFrameSource.kt` -- 30-failure latch, retain/release, reopen.
- `CaseCapture.kt` -- plain-surface line on a rejected shutter tap.
- `ScanOutcome.kt`, `QuickCheckCapture.kt` -- comments.
- Unit, route and one instrumented test.
- `EXPERIENCE.md`, its `.memlog.md`, `epics.md`, new `sprint-change-proposal-2026-12-03-po-decisions-496-501-505.md`; `docs/evidence/gh-po-2026-12-03/`.

**Review:** patched entries by verdict: medium 1, low 7; deferred 2 (see frontmatter); rejected findings and reasons are in the Review Triage Log.

**Follow-up review recommendation:** false.

**Verification:** `./gradlew --no-daemon spotlessApply spotlessCheck build :app:assembleDebugAndroidTest` BUILD SUCCESSFUL; 3593 JVM/Robolectric tests, 0 failures, 7 skipped; 2 instrumented detector tests passed on emulator `GalaxyS24FE_API35`.

**Residual risks:** no physical-device run; the deferred calibrate-from-review behaviour.
