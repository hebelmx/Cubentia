# Product-owner decisions of 2026-12-03 on GitHub #496, #501 and #505

Spec: `_bmad-output/implementation-artifacts/spec-gh-496-501-505-po-decisions.md` (baseline `56a68968`).

## Verification

Final run on 2026-12-03 (JDK 25), after the review fixes, on the tree committed with this note.

```
./gradlew --no-daemon spotlessApply spotlessCheck build :app:assembleDebugAndroidTest
BUILD SUCCESSFUL in 8m 58s
314 actionable tasks: 72 executed, 11 from cache, 231 up-to-date
```

`:app:testDebugUnitTest` and the `:core:*` tests (result XML): 3593 tests, 0 failures, 7 skipped; per class in
`test-results.txt`. The recreation-guard, late-notice and automatic-capture tests were each seen to fail with the code
they guard temporarily removed.

Emulator (`GalaxyS24FE_API35`, headless, port 5590, API 35 x86_64), real LiteRT interpreter and bundled model: two
instrumented tests of `LiteRtStickerCenterDetectorDeviceTest` passed; output in `emulator-reopen.txt`. No physical
device was used.

## 1. The Guided 6-face Scan ignores torch-on calibrations (`epic-10-deferred-10-21-guided-scan-uses-torch-on-calibrations`)

Code: `GuidedScanFlow.guidedCalibration`; applied in `GuidedScanActivity.onCreate` and `GuidedScanViewModel.saveCalibration`.

| Matrix row | Passing test |
|---|---|
| Torch-on, Solve-tab scan; stored row untouched | `ScanRouteTest.aGuidedScanIgnoresATorchOnCalibrationAndLeavesItStored` |
| Torch-on, full Quick Check | `ScanRouteTest.aFullQuickCheckIgnoresATorchOnCalibration` |
| Torch-off or untagged is used | `ScanRouteTest.aGuidedScanReadsATorchOffCalibration`, `aGuidedScanReadsAnUntaggedCalibration`; `GuidedScanFlowTest` "ignores only a calibration tagged torch-on" |
| Partial Quick Check unchanged | `ScanRouteTest.aPartialQuickCheckStillReadsATorchOnCalibration` |
| Quick Scan and its hand-over unchanged | `ContinuousQuickScanRouteTest.quickScanAndItsHandOverStillReadATorchOnCalibration` |
| Recognize unchanged | `CaseRecognitionRouteTest.aShutterTapOnAnIncompleteViewShowsThePlainSurfaceLineAtOnce` (asserts the scan holds the stored torch-on calibration) |
| Saved from a Guided review: stored, then ignored | `ScanRouteTest.aTorchOnCalibrationSavedFromAGuidedReviewIsStoredAndIgnoredByTheRestartedScan`; `CalibrationViewModelTest.savedCalibrationIsTaggedWithTheTorchActuallyLit` (expectation updated for this decision) |

## 2. 30 failed frames in a row make the detector unavailable (`issue-390-deferred-all-frames-fail-never-unavailable`)

Code: `LiteRtStickerCenterDetector.recordFailedFrame` / `countGoodFrame`, the end of `ContinuousScanPipeline.analyse`, the catch in `CameraXFrameSource.read`, `GuidedScanActivity.analyze`.

| Matrix row | Passing test |
|---|---|
| 29 failures then a good frame | `DetectorFailedRunAndCloseTest` "29 failed frames then a good one start the count again" |
| 30th failure of any mix: session closed, latched | same class, "the 30th failed frame in a row, of any kind, ..." |
| Sample failures after successful inference | same class, "sample failures after successful inference ..."; `ContinuousScanPipelineShortFrameTest` "30 sampling failures in a row ..." |
| Every frame fails before the detector | `DetectorFailedRunAndCloseTest` "frames that all fail before the detector ..."; `CameraXFrameSourceTest.aRunOfFramesThatAllFailToConvertEndsWithADetectorFailedNotice` |
| The card shows | `ContinuousQuickScanRouteTest.aFailedFrameNoticeWithAnUnavailableDetectorShowsTheCard` |
| A late notice outside the live scan is ignored | `ContinuousQuickScanRouteTest.aFailedFrameNoticeOutsideTheLiveScanIsIgnored` |
| A reopened detector starts a new run | `DetectorFailedRunAndCloseTest` "a reopened detector starts a new run of failed frames" |

## 3. The model session closes with the scan screen and reopens (`issue-404-deferred-close-one-way-singleton`, `epic-10-deferred-10.32-detector-session-never-closed`)

Code: `StickerCenterDetector.retain` / `release`, `ContinuousScanEngine.close`, `GuidedScanViewModel.onCleared` / `endBaseline`.

| Matrix row | Passing test |
|---|---|
| Screen gone: closed on the analyzer thread; rotation keeps it | `ContinuousQuickScanRouteTest.theEngineIsClosedWhenTheScanIsGoneAndNotOnARotation` |
| Recreation before the calibration loads: one engine, closed with the screen | `ContinuousQuickScanRouteTest.aRecreationBeforeTheCalibrationHasLoadedKeepsOneEngineAndClosesIt` |
| Baseline engine closed when it ends, or with the screen | `theBaselineEngineIsClosedWhenItsRunEnds`, `aScanClosedDuringTheBaselineRunClosesBothEngines` |
| Last close closes; the next scan reopens lazily | `DetectorFailedRunAndCloseTest` "the last engine's close closes the session ..." |
| Failure latch survives a close | same class, "a load failure latch outlives a close" and the 30th-failure test |
| Close waits for the frame in flight | same class, "a release waits for the frame being inferred" |
| Real native session closes and reopens (5 cycles) | emulator: `LiteRtStickerCenterDetectorDeviceTest.aReleasedDetectorReopensANewNativeSessionForTheNextScan` |

## 4. A shutter tap on an incomplete corner view says why (`epic-11-deferred-11.3-silent-shutter`)

Code: `CaseCaptureController.onShutter`.

| Matrix row | Passing test |
|---|---|
| Line at once, stays until a complete view, nothing captured | `CaseCaptureControllerTest.aShutterTapOnAnIncompleteViewCoachesAPlainSurfaceAtOnceUntilACompleteOneIsSeen`; `CaseRecognitionRouteTest.aShutterTapOnAnIncompleteViewShowsThePlainSurfaceLineAtOnce` |
| Without a tap, unchanged (3 s) | `CaseCaptureControllerTest.anAutomaticCaptureOfAnUnreadableViewDoesNotCoachAPlainSurface` and the existing `coachesAPlainLightSurfaceAfterThreeSecondsUndetectedAndClearsWhenFound` |

## Not covered here

- No run on a physical device or a real camera. The emulator reopen run feeds random pixels (0 peaks), so it proves that each new
  session loads and runs inference, not detection quality.
- Planning documents: recorded through `bmad-correct-course` (unattended) in
  `_bmad-output/planning-artifacts/sprint-change-proposal-2026-12-03-po-decisions-496-501-505.md`, with minimal dated
  edits to `EXPERIENCE.md` and `epics.md`.
