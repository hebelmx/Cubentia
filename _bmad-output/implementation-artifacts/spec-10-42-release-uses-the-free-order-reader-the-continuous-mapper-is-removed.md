---
title: 'Story 10.42: Release uses the free-order reader; the continuous mapper is removed'
type: 'refactor'
created: '2026-12-07'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: 'a11f2ffced039cea4d26f52fac551f39d534434a'
context:
  - '{project-root}/_bmad-output/implementation-artifacts/epic-10-context.md'
  - '{project-root}/_bmad-output/planning-artifacts/sprint-change-proposal-2026-12-06-quick-scan-free-order-back-end.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The PO made the "switch" call of Story 10.41 (PRD memlog, 2026-12-07). Release still reads Quick Scan with `ContinuousFaceletMapper`; only debug uses `FreeFaceScan`, through a build-type switch. Two readers, two screen paths and about 3,000 lines of mapper code remain.

**Approach:** Remove the switch so every build uses `FreeFaceScan`, then remove the mapper, the types, tests, tasks, fixtures, tools and strings that only it uses, and the screen and pipeline branches that only served it. Recorded sessions stay readable as files. Docs that describe the mapper as current get a dated note.

## Boundaries & Constraints

**Always:** Quick Scan behaves in every build as it does in today's debug build (same cues, tiles, accept, fallbacks that start empty). `FaceLatticeFitter`, the session recorder, the manifest value `reader: continuous` and every recorded session under `docs/evidence/` and `Fixtures/continuous/` (except `mapper-parity/`) stay; old `manifest.json`, `frames.jsonl` and `snapshots.jsonl` still decode. Python and Kotlin parity of the free-order reader stays at 0 differences. Release notes and the store listing keep "(beta)" for Quick Scan. Every removed test is listed in the spec's change log with what, if anything, now covers its behaviour on the new path.

**Never:** No change to `FreeFaceScan`/`FreeFaceAssembler` decode or accept rules, to the detector, the lattice fitter, or the Guided 6-face Scan. No edit of recorded session files. `prd.md`, `ARCHITECTURE-SPINE.md` and the UX documents are not edited by the implementation worker (see Tasks). No commit, no push, no device.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Release build | Quick Scan opened in a release or benchmark build | the free-order reader runs: six "Sides seen" tiles, its cues, accept on a unique legal cube | N/A |
| No switch left | `-PquickScanReader=...` or BuildConfig `QUICK_SCAN_READER` | neither exists; no code branches on a reader choice | N/A |
| Old mapper session | a recorded session with `snapshots.jsonl` and no `reader` in its manifest | manifest, frames and snapshot lines still parse; it is reported as a mapper-era session and is not replayed | N/A |
| Scoring tool | `scoreFreeOrderSessions` on the two 10.41 folders | same device and PC-replay numbers as before, without the mapper columns; pass line = 0 wrong accepted and median under 15 s | exit code as before, minus the mapper rule |
| Fallback routes | scan not accepted, learner chooses Guided Scan or manual entry | they start empty, as in today's debug build; no "Review and Correct" before completion | N/A |
| Strings | every `Text(...)` key left in main sources | has a string; the nine unused `msg.quick-scan.continuous.*` keys, `msg.quick-scan.sides-mapped` and `btn.quick-scan.review-and-correct` are gone if nothing references them | `ShippedContentTest` passes |

</frozen-after-approval>

## Code Map

- **Switch:** `build-logic/.../policy/QuickScanReaderPolicy.kt` (+test), `ReleaseConventionPlugin.kt` L9, L55-56, L144-148, `app/build.gradle.kts` L148-149, `app/src/main/.../flags/BuildConfigFeatureFlags.kt` L51-62 (+test L43-53), `app/src/camera/continuous/.../ContinuousScanEngineModule.kt` L46-61, L104-117.
- **App, mapper-only branches:** `ContinuousScanPipeline.kt` (mapper L66, L303, L575-589; `savedCalibration`/`torchLit`), `ContinuousScanEngine.kt`, `ContinuousQuickScanFlow.kt` (mapper cue order, `reviewAndCorrectOffered`, kept-face hand-over), `ContinuousQuickScanScreen.kt` (`ContinuousNet`, Review and Correct button), `GuidedScanActivity.kt` L186-187, L288, L609, L721, L1050-1079, `ScanFrameSource.kt` (`savedCalibration`), `ScanDiagnostics.kt` (debug and release: unread line), debug session code (`ContinuousSessionWriter.kt`, `QuickScanSessionController.kt`, `ContinuousSessionWriterFactory.kt`, `QuickScanSessionPort.kt`, `ContinuousFrameProbe.kt`).
- **Domain, delete:** in `core/domain/src/main/.../recognition/continuous/`: `ContinuousFaceletMapper.kt`, `ContinuousColorModel.kt`, `ContinuousCubeGeometry.kt`, `MapperDeviation.kt`, `SavedCalibrationAnchor.kt`, `UnreadSlot.kt`. Evaluation: `ContinuousSessionReplay.kt`, `ContinuousSessionReplayMain.kt`, `MapperDeviation*`, `MapperParityReplayTest`. Tasks `replayContinuousSession`, `reportMapperDeviations`, `generateSyntheticSessions` in `core/domain/build.gradle.kts`.
- **Domain, keep:** `FaceLatticeFitter.kt`, `ProjectiveGeometry.kt`, in `ContinuousTypes.kt` the types `Point2D`, `ScoredPeak`, `Quad2D`, `FittedFace`, `RgbColor`, `QuadObservation`, `FaceSlot`; `ContinuousFaceHandoff`/`ContinuousScanHandoff` as far as `ScanAssembler`, `GuidedScan`, `ScanReview` use them.
- **Hard cases:** `ContinuousSession.kt` L325-364, L402-470, L60-80 couples `SessionCue`/`SessionSnapshot`/`SessionOutcome` to `ContinuousScanCue`/`ContinuousScanSnapshot`; `FreeOrderGate.kt` L18, L373-390 and its pass rule L79, L227-228 use the mapper replay; `SyntheticCubeStream.kt` L290-478, L514 uses geometry from files to delete (`FaceLatticeFitterTest` needs it); `python-decodes.jsonl` holds 10 `mapper-parity` rows; `LiteRtStickerCenterDetectorDeviceTest.kt` builds the mapper.
- **Fixtures, tools:** `Fixtures/continuous/mapper-parity/` (41 files), `tools/mapper-parity/`, `Fixtures/continuous/README.md`, `docs/evidence/quick-scan-2026-12/README.md` L11, `tools/quick-scan-freeface-spike/README.md` L254-284.
- **Strings:** `core/domain/src/main/resources/content/strings/en.json` L851-862, L18, L23.
- **Size record precedent:** `docs/evidence/10-35/class-bytes.md`.

## Tasks & Acceptance

**Execution:**
- [x] Switch (files above) -- removed; the pipeline always builds a `FreeFaceScan`; nothing is nullable or defaulted for a second reader.
- [x] App main -- mapper-only branches, `ContinuousNet`, the pre-completion Review and Correct route, saved-calibration plumbing into the scan pipeline, and the unread-sticker diagnostics removed; the debug recorder writes free-order sessions only.
- [x] Domain main -- the six mapper files deleted; `ContinuousTypes.kt` keeps only what a remaining caller uses; `SessionCue` and `SessionSnapshot` become plain data that still decode old lines (no conversion to removed types); `SessionOutcome` for old sessions is read from the manifest, not derived.
- [x] Evaluation and tasks -- mapper replay, golden refresh, deviation report and synthetic generator removed; the two synthetic sessions stay as frozen files; `FreeOrderGate` loses the mapper columns and the "more than the mapper" rule (the comparison of record is in the 10.41 evidence READMEs), tests updated.
- [x] Tests -- mapper tests deleted; screen, route and large-font tests that ran on the mapper path moved to the free-order path where they test screen behaviour that still exists (layout, 200% font, back, lifecycle, recreation), deleted where they test mapper behaviour; `SyntheticCubeStream` carries the geometry it needs; `python-decodes.jsonl` regenerated without `mapper-parity`; the device test builds the free-order pipeline. Change log lists each deleted test class.
- [x] Fixtures, tools, strings, READMEs -- `mapper-parity/`, `tools/mapper-parity/` and the unused strings removed; READMEs no longer point to removed tasks.
- [x] `docs/evidence/10-42/class-bytes.md` -- `checkCameraSize` and `checkReleaseSize` output before (baseline commit) and after, with the difference.
- [x] `deferred-work.md` -- the four saved-calibration entries about removed code closed as superseded, named one by one; what stays open and why (kept-face hand-over in `ScanAssembler` now fed by no live path; mapper-era sessions no longer replayable); `sprint-status.yaml` item `issue-497-deferred-lattice-snap-device-scan` reworded only if it names the mapper.
- [x] Planning documents (build session, not the worker; through `bmad-prd`, `bmad-architecture`, `bmad-ux`) -- dated note that the amendments of SCP 2026-12-06 sections 4.1 to 4.3 now describe every build; `epic-10-context.md` and `docs/ARCHITECTURE.md` updated by the worker.

**Acceptance Criteria:**
- Given the tree, when searched for `ContinuousFaceletMapper`, `QuickScanReaderSwitch`, `QUICK_SCAN_READER` or `quickScanReader`, then nothing is found outside dated history (evidence, change logs, the SCP).
- Given `./gradlew spotlessCheck build :app:checkCameraSize :app:checkReleaseSize`, then BUILD SUCCESSFUL with Kover at or above 80%, and the class-byte change is recorded.
- Given the free-order parity and simulation checks, then 0 differences, and `scoreFreeOrderSessions` on both 10.41 folders gives the device numbers already recorded.
- Given `python3 tools/continuous-session-copy.py check`, then exit 0 and every remaining session is listed.
- Human gate: one Quick Scan on each device with a release-like build (benchmark), and the PO confirms the cube. (Done 2026-12-08: PO, both devices, "work well".)

## Spec Change Log

**2026-12-07, implementation.** Tasks 1 to 8 are done. Task 9 is done for the worker's part (`epic-10-context.md`, `docs/ARCHITECTURE.md`); the dated notes in the PRD, the architecture spine and the UX documents are left for the build session, as the task says. The human gate (one Quick Scan per device on a benchmark build) is not run: the worker touches no device.

Decisions taken while implementing, each for the build session to confirm:

- **The place of *Review and Correct* stays in the layout.** Today's debug build already kept the hidden button (not drawn, not tappable, no TalkBack node) taking its place, so removing the place would move the tiles and the other actions on screen. Per the design note ("stop and report") the route, the action and the offer are removed and the place is kept as a disabled, invisible placeholder. `btn.quick-scan.review-and-correct` therefore still has a reference and stays in `en.json`. Removing the place is a product-owner layout decision.
- **Strings removed:** the nine unused `msg.quick-scan.continuous.*` keys (`turn-remaining`, `tilt-adjacent`, `keep-turning-realign`, `tilt-away-light`, `tilt-away-light-remaining`, `resolve-conflict`, `layer-twist`, `all-verified`, `tilt-remaining-stickers`) and `msg.quick-scan.sides-mapped`. `bring-into-view`, `move-into-frame` and `move-closer` keep their keys.
- **`colorHeld`/`trackingOnly` matter to the new reader and stay.** `FreeFaceScan` skips a tracking-only read, so a face seen while the camera still meters on the cube adds no colour. The pipeline keeps the hold; `ContinuousScanPipelineCubeRegionTest` proves it on the free-order path.
- **`Scan face by face` keeps the hand-over viewfinder, with an empty hand-off** (as today's debug build): Guided asks for all six faces. The kept-face code behind it is fed by no live path and is listed in `deferred-work.md`, with `ScanReview.checkFirst` and `ScanReviewScreen`'s `onBack`, which only *Review and Correct* used.
- **A mapper-era session is reported, not replayed:** `scoreFreeOrderSessions` lists it as unscorable with the reason `FreeOrderGate.MAPPER_ERA`. Its frames still run through the free-order reader (`FreeFaceParityTest`, `replayFreeFace`).
- **The debug timing line keeps `mapMs=`, always `-`,** so `evaluateQuickScan` and older logs keep one field order; every line now ends with `decodeMs= decodes=`. Two lines in the new shape were added to `Fixtures/diagnostics/quick-scan-timing-run-lines.txt`; the two old lines are unchanged.
- **The debug recorder's `save` takes no engine export** and always judges a session by the decodes it wrote; `ContinuousSessionSetup.reader` is gone, the manifest always says `free-order`.
- **`python-decodes.jsonl`** was regenerated with `export_golden.py` after `mapper-parity/` was deleted: 93 sessions, byte-identical to the old file minus its ten `mapper-parity` rows.
- **Not touched, still naming the mapper (dated history or outside the worker's remit):** `prd.md`, `ARCHITECTURE-SPINE.md`, `epics.md`, the UX documents, older specs and SCPs, `docs/evidence/**`, `docs/mvp-draft-product-and-architecture.md` (dated log entry), `docs/spikes/cubie-invariant-color-resolution-spec.md` (parked 2026-11-27), and the research script `pc_spike/export_parity_sessions.py`, which wrote the deleted `mapper-parity` sessions.

### Removed tests and what covers their behaviour now

`:core:domain`, whole classes:

  - `ContinuousFaceletMapperTest` (50 tests) — the mapper. Nothing: behaviour removed. The reader that replaces it is covered by `FreeFaceScanTest`, `FreeFaceAssemblerTest`, `FreeFaceTilesTest`, `FreeFaceSimulationTest` and `FreeFaceParityTest`.
  - `ContinuousColorModelTest` (7) — the mapper's colour model. Nothing: behaviour removed (the reader names colours from the scan's own centres: `FreeFaceAssemblerTest`).
  - `ContinuousFrameRateDecimationTest` (11) — the mapper's frame-count rules at other frame rates (GH #412). Nothing: behaviour removed.
  - `ContinuousSavedCalibrationTest` (18) — the saved-calibration anchor (Story 10.37 E9). Nothing: behaviour removed.
  - `ContinuousStressScenariosTest` (13) — the mapper on synthetic streams. Nothing: behaviour removed (simulated scans of the reader: `FreeFaceSimulationTest`).
  - `MapperMergeAwbSwitchTest` (1), `PlausibleQuadCountTest` (2), `UnreadSlotDiagnosticsTest` (9) — mapper internals and its unread-sticker diagnostics. Nothing: behaviour removed.
  - `ContinuousSessionReplayTest` (16) — mapper replay and golden refresh. Replay: nothing, removed. That old session files still decode: `ContinuousSessionJsonTest` ("the frozen mapper-era sessions still decode, with the outcome their manifest recorded", "every cue of a mapper-era snapshot line decodes as plain data", "a mapper-era twist snapshot line with conflicts and tracked quads decodes", "a mapper-era outcome is read from the manifest, never derived"). Replay of every session by the reader in its manifest: `FreeOrderSessionTest`.
  - `MapperParityReplayTest` (16) — Kotlin mapper against `pc_spike/mapper.py` on `mapper-parity/`. Nothing: behaviour and fixture removed.
  - Helpers that were not tests, removed with them: `SyntheticSessionGenerator`, `MapperDeviationReplay`, `MapperDeviationReportMain`. `SyntheticCubeStream` now carries the geometry it took from the mapper's files.

`:core:domain`, single tests:

  - `ContinuousHandoffTest` — "real mapper partial export integrates end-to-end with assembleHandover and toFallbackStickers". Why: a real mapper export. Now: nothing for the mapper; the hand-over of an empty hand-off, which is what Quick Scan now hands over, is the new "an empty unanchored hand-off and six Guided faces assemble into the scanned cube", and the accepted cube's review is the new "an accepted free-order cube without Labs or centres reviews as all 54 stickers with no evidence". The tests that used a mapper run to get a complete export now build it by hand.
  - `ContinuousSessionJsonTest` — "every cue round-trips", "scanning and twist snapshots round-trip", "a complete snapshot keeps its cube state…", "outcome is derived from the final export and the last snapshot". Why: conversion to and from the removed snapshot and cue types, and the derived mapper outcome. Now: the four mapper-era decode tests named above.
  - `FreeOrderGateTest` — no test removed; the mapper columns and the "more than the mapper" rule left its assertions, a mapper session is expected as `MAPPER_ERA`.
  - `FreeOrderSessionTest` — no test removed; the number of mapper-era sessions is now asserted exactly (46).

`build-logic` and `:app` (main source set tests):

  - `QuickScanReaderPolicyTest` (4 tests) and `BuildConfigFeatureFlagsTest` "the Quick Scan reader comes from build-logic per build type" — the reader switch. Nothing: behaviour removed.

`:app` debug unit tests, route and diagnostics (40 tests; 57 route tests moved to the free-order path):

  - `ContinuousQuickScanRouteTest` — completionOpensReviewAndAcceptReturnsToSolve. Why: mapper completion (AllVerified snapshot). Now covered by: aFreeOrderScanShowsSidesSeenAndAnAcceptedCubeOpensTheReviewWhoseAcceptReturnsToSolve
  - `ContinuousQuickScanRouteTest` — unanchoredEditorIsBlankAndUnanchoredGuidedAsksAllSix. Why: mapper anchoring (unanchored map). Now covered by: fromAFreeOrderScanGuidedAsksForAllSixFacesAndTheEditorOpensEmpty
  - `ContinuousQuickScanRouteTest` — twistOffersSeededEditorAndResetUnlocksScanning. Why: twist latch + Editor seeded from Quick Scan. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — theCameraReadsTheRepositoryCalibrationAfterLoadAndTheNewOneAfterAMidScreenSave. Why: saved-calibration supplier to the camera (ScanFrameSource.savedCalibration removed). Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — theCameraReadsNoCalibrationWhenOnlyRunScanColoursArePresent. Why: saved-calibration supplier to the camera. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — theLiveFallbackStillReceivesATorchOnCalibrationWhileTheScanClassifiesWithTheKeptOne. Why: live fallback calibration (liveSaved removed). Now covered by: nothing for the live fallback; the kept torch-off one: aTorchOnCalibrationSavedFromAReviewIsStoredSoAndTheScanKeepsItsTorchOffOne
  - `ContinuousQuickScanRouteTest` — anEarlyReviewWithoutItsOwnCentresAndItsRetakeReadTheKeptTorchOffCalibration. Why: early review (Review and Correct). Now covered by: nothing: behaviour removed (completed review: aCompletedReviewWithoutItsOwnCentresAndItsRetakeReadTheKeptTorchOffCalibration)
  - `ContinuousQuickScanRouteTest` — anEarlyReviewWithOnlyATorchOnCalibrationSavedReadsWithNone. Why: early review. Now covered by: nothing: behaviour removed (completed review: aCompletedReviewWithOnlyATorchOnCalibrationSavedReadsWithNone)
  - `ContinuousQuickScanRouteTest` — aHandOverThatAsksNoFaceAndItsRetakeReadTheKeptTorchOffCalibration. Why: kept faces handed to Guided (a hand-over that asks no face). Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — aHandOverThatAsksNoFaceWithOnlyATorchOnCalibrationSavedReadsWithNone. Why: kept faces handed to Guided. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — enterColorsFromTheHandOverReviewKeepsWhatTheKeptTorchOffCalibrationRead. Why: kept faces handed to Guided (review of a hand-over that asks no face). Now covered by: review:enterColors after a hand-over: enterColorsDuringTheHandOversLastFreezeWaitsForTheReviewReadWithTheKeptTorchOffCalibration
  - `ContinuousQuickScanRouteTest` — enterColorsFromTheHandOverReviewWithOnlyATorchOnCalibrationSavedNeverReadsIt. Why: kept faces handed to Guided. Now covered by: enterColorsDuringTheHandOversLastFreezeWithOnlyATorchOnCalibrationSavedNeverReadsIt
  - `ContinuousQuickScanRouteTest` — scanFaceByFaceWithThreeFullyReadFacesAsksOnlyTheOtherFacesAndAccepts. Why: kept faces handed to Guided. Now covered by: its Close-asks-first, retake-from-review and Accept parts were carried into scanFaceByFaceAsksForAllSixFacesAndItsReviewHasNoBlanksTakesARetakeAndAccepts
  - `ContinuousQuickScanRouteTest` — aCalibrationSavedWithItsDefaultsFromTheHandOverReviewIsReadByTheNextHandOverReview. Why: kept faces handed to Guided (hand-over that asks no face). Now covered by: aCalibrationSavedWithItsDefaultsFromARetakesReviewIsReadByTheNextReview
  - `ContinuousQuickScanRouteTest` — aCalibrationSavedFromAnEarlyReviewDoesNotCarryItsCorrectionsOn. Why: early review. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — enterColorsInTheHandOverWithNoGuidedCaptureReturnsTheKeptFaces. Why: kept faces + Editor seeded from Quick Scan. Now covered by: enterColorsInAnEmptyHandOverOpensABlankEditor
  - `ContinuousQuickScanRouteTest` — enterColorsInAHandOverThatKeptNoFaceSeedsWhatQuickScanRead. Why: Editor seeded from Quick Scan. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — enterColorsOnTheCameraUnavailableCardDuringAHandOverReturnsTheScannedStickers. Why: Editor seeded from Quick Scan / kept faces. Now covered by: enterColorsOnTheCameraUnavailableCardAfterAGuidedCaptureReturnsThatFace
  - `ContinuousQuickScanRouteTest` — enterColorsInAnUnanchoredHandOverOpensABlankEditor. Why: mapper anchoring. Now covered by: enterColorsInAnEmptyHandOverOpensABlankEditor
  - `ContinuousQuickScanRouteTest` — reviewAndCorrectOpensTheReviewWithTheConflictedStickersFirstAndAcceptFinishesTheScan. Why: Review and Correct / conflicts / earlyReview=1 run mark. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — backFromACalibrationOpenedInTheEarlyReviewReturnsToItAndThenToTheLiveScanWithTheTorchOff. Why: early review. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — enterColorsInACalibrationOpenedFromTheEarlyReviewStillMarksTheRunAsAnEarlyReview. Why: early review. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — enterColorsInTheEarlyReviewKeepsItsStickersForTheEditorAndAsksNothing. Why: early review. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — aRotationKeepsTheEarlyReviewWithItsColoursAndBackStillReturnsToTheLiveScan. Why: early review. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — theEarlyReviewCorrectsWronglyReadStickersAndAcceptFinishesTheScan. Why: early review. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — backFromTheEarlyReviewReturnsToTheLiveScanAsItWasAndDropsItsColours. Why: early review. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — aRetakeFinishedInTheEarlyReviewIsDroppedOnBack. Why: early review. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — backReturnsToTheLiveScanEvenBeforeTheEarlyReviewIsDrawn. Why: early review. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — closeInTheEarlyReviewAlwaysAsksAndDiscardCancelsTheScan. Why: early review. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — underALatchedTwistReviewAndCorrectStaysAndBackReturnsToTheWaitingScan. Why: twist latch + Review and Correct. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanRouteTest` — reviewAndCorrectIsNotOfferedBelowItsLimitsOrDuringTheCompletionHold. Why: Review and Correct offer limits. Now covered by: never offered: the free-order tests assert no quickScan:reviewAndCorrect node (aFreeOrderScanShowsSidesSeen..., assertAnEmptyFreeOrderScan)
  - `ContinuousQuickScanRouteTest` — anExportThatIsAlreadyCompleteOpensTheCompletedScansReview. Why: Review and Correct. Now covered by: nothing: behaviour removed
  - `ScanDiagnosticsRunLineTest` — a quick scan that ends from an early review adds earlyReview=1 and the evaluation still parses it. Why: early review run mark (onQuickScanRun has no earlyReview). Now covered by: nothing in :app: behaviour removed (the parser still reading earlyReview=1 in old logs is :core:domain's QuickScanMeasurementTest)
  - `ScanDiagnosticsUnreadLineTest` — whole class, 5 tests (git rm). Why: unread-slot diagnostics (onQuickScanUnread / UnreadSlot removed). Now covered by: nothing: behaviour removed
  - `ScanEngineUnreadWiringTest` — whole class, 2 tests (git rm). Why: unread-slot diagnostics through the mapper engine. Now covered by: nothing: behaviour removed

`:app` debug unit tests, flow, screen and large font (23 tests; about 50 moved, the 20 layout and large-font tests among them, which now also prove the kept place of *Review and Correct*):

  - `ContinuousQuickScanNetDrawingTest` — readStickersAreFilledWithTheirColourAndUnreadOnesWithTheStage. Why: the mapper's net drawing. Now covered by: ContinuousQuickScanFreeOrderScreenTest.sidesSeenFillTheirTilesAndTheCountAndCueFollowWithNoReviewAndCorrect + aNewFreeOrderScanShowsSixEmptyTilesNoSideSeenAndBringIntoView (tiles)
  - `ContinuousQuickScanNetDrawingTest` — theColourBlindGlyphIsDrawnOnReadStickersOnlyWhenSwitchedOn. Why: the mapper's net drawing. Now covered by: ContinuousQuickScanFreeOrderScreenTest.theColourBlindGlyphIsDrawnOnSeenTilesOnlyWhenSwitchedOn (its "the fill stays under the glyph" assertion was carried over to it)
  - `ContinuousQuickScanNetDrawingTest` — onlyAConflictedStickerIsOutlined. Why: the net's conflict border. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanFlowTest` — outlinesEaseEveryCornerAndExpireOnTheThirdMiss. Why: mapper outline tracking (eased corners, anchored/unanchored outline keys). Now covered by: ContinuousQuickScanFreeOrderFlowTest.theOutlinesAreTheFacesReadInTheFrameAsReadWithNoSmoothing + theOutlinesGoAfterTwoFramesInARowThatWereNotRead + anAcceptedCubeVerifiesAll54ConfirmsOnceAndOpensTheReviewAfterItsHold (no outline on completion)
  - `ContinuousQuickScanFlowTest` — conflictAndTwistKeepTheMapAndPulseOnlyOnTransition. Why: conflict / twist cues, reject pulse, kept faces, Editor seed. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanFlowTest` — aFlappingConflictRejectsAtMostEveryTwoSeconds. Why: reject haptic rate limit. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanFlowTest` — theRejectIntervalLeavesTickAndConfirmAlone. Why: reject haptic rate limit. Now covered by: nothing: behaviour removed (Tick/Confirm: ContinuousQuickScanFreeOrderFlowTest.sidesArriveWithTheirTilesTheCountACueATickAndAnAnnouncementEach + anAcceptedCubeVerifiesAll54ConfirmsOnceAndOpensTheReviewAfterItsHold)
  - `ContinuousQuickScanFlowTest` — theHandOverSeedFillsOnlyFacesNeitherKeptNorCaptured. Why: Editor seeded from Quick Scan (handOverStickers removed). Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanFlowTest` — anOwnFaceReadAsItsCentreOnlyKeepsWhatQuickScanRead. Why: Editor seeded from Quick Scan (handOverStickers removed). Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanFlowTest` — aRetakeAfterAHandOverCalibratesFromTheKeptCentresWithoutSixSamples. Why: kept faces handed to Guided. Now covered by: nothing for kept faces; the retake after a hand-over is in scanFaceByFaceHandsNothingOverAndTheSixGuidedFacesMakeAReviewWithNoBlanks
  - `ContinuousQuickScanFlowTest` — guidedAssemblyPreservesUnreadKeptStickersEvenWhenTheirLabsWouldClassify. Why: kept faces handed to Guided. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanFlowTest` — aRealMapperExportBelowSixSidesAsksGuidedForEveryFaceWithUnreadStickersAndTheReviewHasNoBlanks. Why: ContinuousFaceletMapper export, kept faces. Now covered by: nothing: behaviour removed (all six asked: scanFaceByFaceHandsNothingOverAndTheSixGuidedFacesMakeAReviewWithNoBlanks)
  - `ContinuousQuickScanFlowTest` — reviewAndCorrectNeedsMoreThanEachNamedFractionOfTheSidesAndOfTheStickers. Why: Review and Correct. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanFlowTest` — eachNamedFractionChangesTheReviewAndCorrectRule. Why: Review and Correct. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanFlowTest` — reviewAndCorrectStaysUnderATwistHidesOnCompleteAndWhenANumberFallsBack. Why: Review and Correct, twist latch. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanFlowTest` — theConflictedStickersOfTheShownSnapshotAreTheReviewsStickersToCheckFirst. Why: conflicts, early review. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanFreeOrderFlowTest` — aMapperFlowBecomesAFreeOrderOneOnTheFirstFreeOrderFrame. Why: the reader switch (a mapper state). Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanFreeOrderFlowTest` — theFallbacksStartEmptyWhateverTheEngineExports. Why: flow.fallback()/keptForGuided() removed with the mapper's hand-over. Now covered by: nothing in the flow: the view model always hands over empty (route / view-model tests); the empty hand-off's review is ContinuousQuickScanFlowTest.scanFaceByFaceHandsNothingOverAndTheSixGuidedFacesMakeAReviewWithNoBlanks
  - `ContinuousQuickScanScreenTest` — reviewAndCorrectIsOnTheScreenOnlyWhileBothLimitsAreMet. Why: Review and Correct offered. Now covered by: nothing for the offer; "its place is kept but is no button" is thePlaceOfReviewAndCorrectStaysEmptyAndTheOtherActionsStayPut
  - `ContinuousQuickScanScreenTest` — reviewAndCorrectIsNeverTheEmphasisedAction. Why: Review and Correct, Reset's twist emphasis. Now covered by: resetIsNeverTheEmphasisedAction (Reset is outlined like Scan face by face under every cue)
  - `ContinuousQuickScanScreenTest` — belowApi30ARejectIsTwoLongPressesApartAndTheConfirmOne. Why: reject haptic. Now covered by: nothing: behaviour removed
  - `ContinuousQuickScanFreeOrderScreenTest` — aMapperStateStillShowsTheNetAndSidesMapped. Why: the mapper's screen (net, "Sides mapped"). Now covered by: nothing: behaviour removed

`:app` debug unit tests, camera source and pipeline (11 tests; 1 added, the rest moved):

  - `CameraXFrameSourceTest` — continuousFramesCarryTheCurrentSavedCalibrationAndTheAppliedTorch. Why: mapper behaviour: saved calibration and applied torch handed to the engine per frame (Story 10.37 E9); ScanFrameSource.savedCalibration() and the engine arguments are removed. Now covered by: nothing: behaviour removed
  - `ContinuousScanEngineModuleTest` — the factory-built engine hands each frame's saved calibration and torch state to the mapper. Why: mapper behaviour: saved-calibration anchoring (Story 10.37 E9). Now covered by: nothing: behaviour removed
  - `ContinuousScanPipelineShortFrameTest` — the saved calibration and the torch state of each frame reach the mapper. Why: mapper behaviour: saved-calibration anchoring (Story 10.37 E9). Now covered by: nothing: behaviour removed
  - `ContinuousScanPipelineSkippedFrameTest` — a skip inside a run of real empty views neither resets nor bumps the empty-frame streak. Why: mapper behaviour: the mapper's empty-frame streak. Now covered by: nothing: behaviour removed (that a skip is not a read frame and an empty view is one: the two tests kept in the class)
  - `ContinuousStageTimingsTest` — without the free-order reader the lines have no decode fields. Why: mapper behaviour: the mapper's timing line shape (no decodeMs/decodes, mapMs timed). Now covered by: nothing: behaviour removed; every line now ends with decodeMs/decodes ("known samples give nearest-rank percentiles in the fixed field order" asserts the whole line, mapMs=-)
  - `ContinuousScanPipelineIntervalTest (whole class, file removed with git rm; 7 tests, the class was already @Disabled for GH #412)` — 6 tests deleted: computes frameIntervalMs from monotonic sensorTimestampNs across analysed frames / skipped frame leaves lastAnalysedTimestampNs untouched ... / invalid crop skipped frame does not alter timestamp tracking / invalid or non-monotonic sensorTimestampNs falls back to null ... / rounds a large timestamp interval without overflow / reset clears lastAnalysedTimestampNs .... Why: mapper behaviour: the frame interval handed to the mapper (GH #412); the pipeline computes none now. Now covered by: nothing: behaviour removed. The 7th test (PipelineEngine forwards sensorTimestampNs) is MOVED, see below.
  - `ContinuousFullFrameReadTest` — no test removed; it ran on the mapper path, where the region read started on frame 2, and now expects it from frame 1, as the free-order path always did.

`:app` debug unit tests, session recorder (3 tests removed, 3 trimmed to their surviving half):

  - `ContinuousSessionWriterTest` — outcome follows the export and the last snapshot, and the net is the labeller's pre-fill. Why: mapper behaviour: outcome derived from the engine export + last mapper snapshot (LOST_TRACKING without a tracked quad, FAILED from ContinuousScanExport.TwistDetected), net from the snapshot. Now covered by: LOST_TRACKING and the 54-null net: "a free-order session in which no side was seen lost tracking, and a cap on the accepting frame keeps the cube"; FAILED / twist: nothing: behaviour removed
  - `QuickScanSessionControllerTest` — a mapper session is set up without the free-order reader. Why: the reader switch (QuickScanSessionHost.freeOrderReader, ContinuousSessionSetup.reader, writer.freeOrder). Now covered by: nothing: behaviour removed (every session is FREE_ORDER: "a session is judged by the decodes it wrote", writer "a saved session has every manifest field...")
  - `QuickScanSessionControllerTest` — Review and Correct stops the recording, and Back returns to the sheet as it was. Why: Review and Correct (QuickScanLeave.REVIEW_AND_CORRECT removed). Now covered by: nothing for the leave kind: behaviour removed; its generic part (the hidden sheet comes back with its fields and stop reason) was folded into "the screen's own discard question hides the sheet until it is answered, and it returns as it was"; the sheet hidden while the live scan is not shown stays covered by the three "... stops the recording, and leaving with the sheet unanswered discards it" tests
  - `ContinuousSessionWriterTest` — free-order frames are written as the mapper's are, and a mapper session records no reader and no decodes. Why: mapper half deleted: a mapper session writes snapshots.jsonl, no decodes.jsonl, no reader in the manifest, and frames.jsonl byte-equal to the mapper's (snapshots.jsonl writing, reader switch). Now covered by: nothing: behaviour removed (mapper-era sessions still decode: covered in :core:domain). Rest moved, renamed "frames are written in the frames format without a frame interval, and no side seen is lost tracking": same counts (5 frames, 3 with observations, 2 images at 0 and 3), LOST_TRACKING, no snapshots.jsonl; added: every frame reads back with frameIntervalMs = null and the observation round-trips
  - `QuickScanSessionControllerTest` — a size-capped session takes outcome and net from the last written snapshot, not the last staged one. Why: mapper part deleted: the saved net was the partial net of the last written mapper snapshot. Now covered by: nothing: behaviour removed (a session's net is the accepted cube or 54 nulls). Rest moved, renamed "... from the last written frame, not the last staged one": the accepting frame is staged but past the size cap, so PARTIAL, 54 nulls, frameCount 2, and no accepted decode line
  - `QuickScanSessionControllerTest` — the baseline run stores a per-device p50 and p95 .... Why: only the line asserting onLeaving(REVIEW_AND_CORRECT) is locked during the baseline was removed. Now covered by: nothing: leave kind removed; the test otherwise unchanged

### Rewritten tests

Tests that kept their place with different assertions: what they asserted before, what they assert now.

  - `ContinuousHandoffTest` "non-HOME YOB scan canonicalizes to Orientation HOME and ScanReview preserves all 54 stickers", now "a complete hand-off with Labs and centres reviews as all 54 stickers with their evidence". Before: a mapper run of a cube held yellow up exported the canonical facelets and a calibration, and the review kept all 54 stickers. Now: the export is built by hand, so the facelets and calibration assertions (they would compare the fixture with itself) and the mapper's canonicalisation are gone; the review part is unchanged (no blanks, no problems, accepted facelets, 6 centres, 54 Labs).
  - `ContinuousHandoffTest`, the Story 10-16, issue 323 and `assembleHandover` tests: same assertions, on a hand-built export instead of a mapper run.
  - `FreeOrderGateTest` "the mapper on the same frames is finished or not, right or wrong against the same truth, inexact with frames missing", now "the current reader replayed on the PC is right or wrong against the same truth, inexact with frames missing". Before: also the mapper's run per session (finished, right or wrong, missing frames), the device row's mapper counts and the mapper cells of the tables. Now: the PC replay of the current reader only. The other tests of the class lost their `MapperRun` assertions and the failure "accepted N, not more than the mapper's N": the gate no longer judges how many scans finish (said in the report's pass-line paragraph).
  - `FreeOrderGateTest` "a session without truth, defective, of the mapper or without decodes is unscorable…", now "…of the mapper era…": a mapper session is expected as `MAPPER_ERA`, not replayed.
  - `ContinuousScanPipelineRoiTest` "tracks ROI once mapper emits tracked quads, maps peaks and thumbnail back, and falls back periodically", now "reads the ROI of the faces fitted on the last analysed frame, …". Before: the cropped read started on frame 2, once the mapper tracked a quad. Now: it starts on frame 1, from the faces fitted on frame 0; full frames are 0, 4 and 8. The other ROI tests moved their frame numbers the same way; the new test "the region read is that of the faces fitted on the last analysed frame and follows them as the cube moves" proves the region itself.
  - `ContinuousFullFrameReadTest` "aFacePaintedOutsideTheCropIsReadFromTheFullFrame": frames 0 and 1 were full reads; now only frame 0 is.
  - `ContinuousScanPipelineCubeRegionTest` "held colour adds nothing to a face already tracked, which stays tracked", now "held colour adds nothing to a scan under way, whose faces go on being read". Before: the mapper's hand-off colours were equal before and after the hold and changed after it, and the quad stayed tracked. Now: eight held frames a second apart give no decode and the same progress, the faces are still read and the region still given, and the first frame after the hold decodes.
  - `ContinuousScanPipelineCubeRegionTest` "held colour makes every observation tracking-only, still gives the region, and ends with the hold": "no quad tracked" became no side seen and no decode during the hold; "tracked after release" became a decode on the first frame after it.
  - `ContinuousScanPipelineSkippedFrameTest` and `ContinuousScanPipelineShortFrameTest`: "the mapper is untouched" (same snapshot) became the same reader progress, and a control scan without the skipped frames ends in an equal state and decode.
  - `QuickScanSessionControllerTest` "a cap on the completing frame keeps the written scan's completion and canonical net", now "a cap on the accepting frame …". Before: a `Complete` mapper snapshot on the capped frame. Now: the accepting decode on it. Both assertions are kept: outcome `COMPLETE` and the saved net equal to the solved cube.
  - `QuickScanSessionControllerTest` "a cap-stopped session is judged by its last written snapshot, not by an engine that read on" and its size-cap twin, now "… by the decodes it wrote, not by a reader that read on". Before: partial from the last written snapshot while the engine's export said complete. Now: the reader accepts on a frame past the cap; the session is `PARTIAL` with 54 nulls.
  - `QuickScanSessionControllerTest`, tests that set `host.export = complete`: completion now comes from a written accepting frame; the host's export is only waited for.
  - `ContinuousSessionWriterTest` "a saved session has every manifest field, …": "7 snapshot lines" became `reader = free-order`, the reader revision, an empty `decodes.jsonl` and no `snapshots.jsonl`.
  - `ContinuousQuickScanFlowTest`/`ContinuousQuickScanFreeOrderFlowTest`: every `reviewAndCorrectOffered()` check is gone; the `Pulse.Reject` check became "no pulse at all"; the cue-text test counts exactly 14 texts.
  - `ContinuousQuickScanScreenTest` "theFramingCueNeverMovesThePreview" and the layout and large-font tests: run on free-order states; they now also prove the kept, empty place of *Review and Correct*.

**2026-12-08, review fixes.** `ContinuousSessionCapture` now declares `drained` and `writtenOutcome()`, so the controller asks any capture for its outcome without a downcast (new test "a capture that is not the debug writer is asked for its outcome too"). `QuickScanMeasurementTest` parses the fixture lines the app emits now (new test "every fixture line the app now emits attaches to its run with no mapper stage"); the parser's `RunTiming` has no decode fields, so the test proves the lines parse with `mapMs == null`, not the decode values. The unused test hook `applyTorchForTest` is deleted. Wording fixed in comments, KDoc, `Fixtures/README.md`, `docs/pilot-session-protocol.md`, the gate's pass-line paragraph and `class-bytes.md`; one entry added to `deferred-work.md` (device test p50 limits).

## Design Notes

- The app uses `ContinuousScanSnapshot` as a placeholder on the new path (`ContinuousFrame`, `ContinuousFrameProbe`, `ScanDiagnostics`); remove the placeholder, do not keep the type for it.
- `msg.quick-scan.continuous.bring-into-view`, `move-into-frame` and `move-closer` are still used by the new path; they keep their keys (renaming is not in scope).
- If a removal would change what today's debug build does on screen, stop and report it; do not decide it.
- Whether `colorHeld`/`trackingOnly` in the pipeline matter to the new reader was not established; verify before removing.

## Review Triage Log

Three reviewers (blind, edge case, verification gap) on the diff since the baseline, 2026-12-08. 15 patched, 1 deferred, 8 rejected.

| # | Finding | Verdict | Route | Evidence |
|---|---------|---------|-------|----------|
| 1 | The timing lines the app now emits are parsed by no consumer test (gap) | medium | patch | Filed evidence: the fixture's new lines reached the parser only through a literal. Test added over every fixture line with `decodes=`. |
| 2 | Orphaned "Story 10.37 E9" comment in `GuidedScanActivity` (blind; edge; gap) | low | patch | The call it described is removed; comment deleted. |
| 3 | `Fixtures/README.md` points to the removed replay task (blind; edge) | medium | patch | Lines 108-114 named `replayContinuousSession` and golden refresh; reworded. |
| 4 | `KotlinStickerReads` KDoc points to deleted task and class (blind; edge; gap) | low | patch | Now points to `replayFreeFace`. |
| 5 | UX note sat outside its table row (blind) | low | patch | The note made a fourth cell in a three-column table; moved inside the cell. |
| 6 | `askOutcome` leaves the outcome null for a capture that is not the debug writer (blind; edge) | low | patch | The downcast is gone; the interface carries what is asked; controller test added. |
| 7 | `host.export` KDoc describes a result the callers now discard (blind) | low | patch | Contract documented on the port, no API change. |
| 8 | Comments that are false after the removal (blind) | low | patch | "Map kept for both actions" and similar corrected; the uncalled `applyTorchForTest` hook deleted. |
| 9 | `docs/pilot-session-protocol.md` says "sides mapped" (blind) | low | patch | The screen says "Sides seen: N/6" in every build. |
| 10 | The gate no longer checks how many scans finish (blind; edge) | medium | patch | True and intended by the approved matrix; the KDoc and the report now say so. No new rule: a floor is a PO decision. |
| 11 | Spine lines 261 and 263 still state the mapper in the present tense (blind; edge) | medium | patch | Dated "superseded" note added to both lines. |
| 12 | `class-bytes.md`: APK delta is alignment-sized, commands differ (blind) | low | patch | Sentence added; the dex figure is the measured drop. |
| 13 | Tests rewritten with other assertions are not in the change log (blind) | low | patch | "Rewritten tests" list added; no dropped assertion needed restoring. |
| 14 | `ScanFrameSource.applyTorchForTest` documented for a removed test (gap) | low | patch | No caller; deleted (row 8). |
| 15 | PRD FR-22 keeps mapper wording with a trailing note (blind) | low | patch | Same dated note pattern as the SCP used; the note is in place on the FR-22 paragraph. |
| 16 | Device latency test keeps p50 limits that a slow decode cannot fail (blind; edge) | medium | defer | Real; needs a device run to set a decode bound. Entry in `deferred-work.md`. |
| 17 | Add a minimum accepted share to the gate (blind; edge) | maybe-false | reject | A new pass rule; the approved matrix fixes the pass line. Told to the PO. |
| 18 | The invisible Review and Correct placeholder keeps its string, against the matrix row (blind) | low | reject | Kept so the layout does not move; the PO was told and a follow-up is logged in `deferred-work.md`. |
| 19 | `FaceSlot` survives with test-only callers (edge) | low | reject | Already logged in `deferred-work.md` by the build. |
| 20 | No evidence on a release-like build (blind) | false | reject | The PO scanned on both devices with the benchmark build on 2026-12-08 and confirmed the cube; `:app:compileDebugAndroidTestKotlin` ran in the gate. |
| 21 | Spec verification expectation omits the Lenovo's known time miss (blind) | low | reject | The fix is to edit this spec; the miss and its acceptance are in the 10.41 evidence README and the PRD memlog. |
| 22 | Status fields disagree while in review (blind) | false | reject | They are set together at the end of the build. |
| 23 | "Mapper" vocabulary in identifiers such as `resetMap`, `onMapReset` (blind) | low | reject | Renames across the screen code for wording only; the false comments are fixed (row 8). |
| 24 | `class-bytes.md` has no per-class figures (blind) | low | reject | The story asks for the size-gate change; both report blocks are recorded. |

## Verification

**Commands:**
- `./gradlew :core:domain:test :app:testDebugUnitTest` -- expected: all pass.
- `./gradlew :core:domain:scoreFreeOrderSessions --args='docs/evidence/quick-scan-2026-12/free-order-2026-12-07-rerecord docs/evidence/quick-scan-2026-12/free-order-2026-12-07-rerecord/truth.json'` -- expected: same device table as the folder's README without mapper columns.
- `./gradlew spotlessCheck build :app:checkCameraSize :app:checkReleaseSize` -- expected: BUILD SUCCESSFUL.

**Environment:** work only in the worktree `/mnt/e/Dynamic/IndFun/Cubentia-10-42`. `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`. Do not touch connected devices. No commit, no push.
