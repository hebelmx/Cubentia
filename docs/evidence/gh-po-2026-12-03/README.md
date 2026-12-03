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
| Partial Quick Check unchanged (superseded by round two, which replaced this test) | `ScanRouteTest.aPartialQuickCheckStillReadsATorchOnCalibration` |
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

# Round two: product-owner follow-up decisions of 2026-12-03

Spec: `_bmad-output/implementation-artifacts/spec-gh-496-501-505-po-followups.md` (baseline `c5768af4`). These supersede
parts of round one above: "Partial Quick Check unchanged" in item 1, and "latched" for the 30-frame case in item 2. The
round-one tests `aPartialQuickCheckStillReadsATorchOnCalibration` and "the 30th failed frame ... latches unavailable"
were replaced.

## Verification

Final run (JDK 25) after main was merged (`99c8290c`) and the kept-row delete was removed (acceptance review,
2026-12-03), on the tree committed with this note.

```
./gradlew --no-daemon spotlessCheck build
BUILD SUCCESSFUL in 1m 19s
276 actionable tasks: 28 executed, 248 up-to-date
```

An incremental run, after `spotlessApply spotlessCheck build` passed in 6m 32s before the last comment and document
edits. `:app:testDebugUnitTest` and the `:core:*` tests (result XML): 3663 tests, 0 failures, 7 skipped; per class in
`test-results-round-two.txt`. No emulator and no physical device was used.

The second Color Calibration row is recorded in `ARCHITECTURE-SPINE.md` (AD-10 and the ER diagram) through
`bmad-architecture`; reviews in its `reviews/*-calibration-rows-2026-12-03.md`.

## Matrix

| Matrix row | Passing test |
|---|---|
| Calibrate from a Guided review (full Quick Check included): torch off, toggle works | `ScanRouteTest.calibrationOpenedFromAGuidedReviewStartsWithTheTorchOffAndTheToggleWorks`, `calibrationOpenedFromAFullQuickChecksReviewStartsWithTheTorchOff` |
| From a Guided review with the default torch, by the real offer: the restarted scan reads the new torch-off one | `ScanRouteTest.aCalibrationFromAGuidedReviewWithTheDefaultTorchIsReadByTheRestartedScan` |
| From a Quick Scan review or Settings: torch on | `ContinuousQuickScanRouteTest.aCalibrationOpenedFromTheReviewStartsWithTheTorchOn`; `ScanRouteTest.aTorchOnCalibrationSavedFromSettingsLeavesTheTorchOffOneForTheNextGuidedScan` |
| Torch-on save over torch-off or untagged, and again over torch-on | `RoomCalibrationRepositoryTest.aTorchOnSaveKeepsTheTorchOffCalibrationItReplaces` |
| Failed save changes nothing | `RoomCalibrationRepositoryTest.aFailedSaveChangesNeitherRow` |
| Torch-off save is both; an older kept one is not read and is overwritten by the next torch-on save over a torch-less latest; nothing is deleted | `RoomCalibrationRepositoryTest.aTorchOnSaveKeepsTheTorchOffCalibrationItReplaces` |
| Only torch-on saved; reset erases both | `onlyTorchOnSavesReadAsNoTorchlessCalibrationAndResetErasesBoth` |
| Torch-on saved from a Guided review over a torch-off one | `ScanRouteTest.aTorchOnCalibrationSavedFromAGuidedReviewLeavesTheTorchOffOneForTheRestartedScan` |
| Partial Quick Check, only torch-on stored, run colours present / absent | `QuickCheckRouteTest.aSubsetQuickCheckWithOnlyATorchOnCalibrationReusesTheStartScanColors`, `aSubsetQuickCheckWithOnlyATorchOnCalibrationAndNoStartScanColorsScansAllSixFaces`; `ScanRouteTest` partial Quick Check tests |
| Partial Quick Check, torch-on latest and kept torch-off | `QuickCheckRouteTest.aSubsetQuickCheckReadsTheTorchOffCalibrationKeptBesideATorchOnOne` |
| Quick Scan and Recognize read the latest | `ContinuousQuickScanRouteTest.quickScanAndItsHandOverStillReadATorchOnCalibration`; `CaseRecognitionRouteTest.aShutterTapOnAnIncompleteViewShowsThePlainSurfaceLineAtOnce` |
| 30 failed frames: session closed, unavailable within that scan, card kept through rotation | `DetectorFailedRunAndCloseTest` "the 30th failed frame in a row ... until the next scan"; `ContinuousQuickScanRouteTest.rotationKeepsTheCardTheMapAndTheEngineAndStartsNoCamera` |
| Next scan screen: new session, new run of 30; load failure then latches | `DetectorFailedRunAndCloseTest` "the next scan after a failed run ...", "a load failure in the scan after a failed run latches" |
| Quick Scan showed the card after 30 failed frames; opened again, the live scan runs (real detector, fake inference session) | `ContinuousQuickScanRouteTest.quickScanOpenedAgainAfterTheCardForThirtyFailedFramesRunsTheLiveScan` |
| A scan opened before the old engine closed starts its own run | `DetectorFailedRunAndCloseTest` "a scan opened before the last engine closed does not inherit its run of failed frames" |
| Load, contract, inference failures stay latched | same class, "a load failure latch outlives a close", "an inference failure latch outlives the next scan"; `LiteRtStickerCenterDetectorFailureTest` |
| Rejected tap with glare, blur or low light; without a quality problem | `CaseCaptureControllerTest.aRejectedShutterTapShowsTheQualityLineBeforeThePlainSurfaceOne`, `aRejectedShutterTapRightAfterACaptureStillSeesTheQualityProblemInView`, `aShutterTapOnAnIncompleteViewCoachesAPlainSurfaceAtOnceUntilACompleteOneIsSeen` |
| After a rejected tap the line is the latest frame's own, never one left from earlier | `CaseCaptureControllerTest.aRejectedShutterTapReadsTheLatestFrameNotALineLeftFromAnUndetectedSpell`, `aRejectedShutterTapDropsAQualityLineOnceTheLatestFrameHasNoProblem` |

## Not covered here

- No physical device, real camera or emulator run. The Room rows are tested on Robolectric.
- A torch-off calibration already replaced by a torch-on save before this change cannot be recovered.
- Planning documents: `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md` (`bmad-correct-course`, unattended).
