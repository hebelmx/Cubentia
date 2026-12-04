# GitHub #499: Quick Scan screen follow-ups, emulator evidence

Date: 2026-12-03. Build: benchmark variant of branch `fix/issue-499-quickscan-screen` (base `d794ff77` plus this
change). Device: headless emulator `GalaxyS24FE_API36` (1080x2340, 450 dpi, Android 16), TalkBack
16.0.0.738667889, port 5580, shut down afterwards. No physical device was used, and this is not Samsung TalkBack.
Path in every run: main app, Solve tab, *Quick Scan*. The camera is the emulator's virtual scene, so no sticker is
ever read.

## Landscape phone at 200% font

Window 832x384 dp (767x332 dp inside the system bars), `font_scale 2.0`.

| Point | Result | Artefact |
|---|---|---|
| Live scan: *Close*, *Reset*, *Scan face by face*, *Enter colors instead* shown whole under "Move the cube closer." | shown, before and after the change (same layout under a one-line cue) | `screens/emulator-live-before.png` (base `d794ff77`), `screens/emulator-live-after.png` |
| Each of those four tapped | *Reset* stays on the live scan; *Scan face by face* opens the hand-over and Back returns; *Enter colors instead* opens the Editor; *Close* leaves to Solve | `screens/emulator-handover.png`, `screens/emulator-enter-colors.png` |
| Hand-over viewfinder: *Close*, *Capture*, *Enter colors instead* shown whole | shown | `screens/emulator-handover.png` |
| *Review and Correct* | **not shown on the emulator**: it needs more than three mapped sides | JVM test below |
| Torch button | not shown: the emulator camera has no flash unit | |
| Net | unreadable in this window at 200% font, before and after: only a speck of dots at the top of the panel | `screens/emulator-live-before.png`, `screens/emulator-live-after.png` |

**Defect found and fixed.** Under a cue of two or more lines the panel ran out of height: *Review and Correct* and
*Enter colors instead* were squeezed and their labels cut after the first word (at 640x360 dp their touch height
fell to about 41 dp). The side panel now scrolls when its content is taller than it; where the content fits, the
layout is as before, and the camera pane is unchanged in every case. The emulator cannot produce those cues, so
these three images are Robolectric native-graphics renders of the screen at 767x332 dp, 450 dpi, 200% font, with an
empty camera pane:

- before: `screens/robolectric-long-cue-before.png`
- after, as opened: `screens/robolectric-long-cue-after.png`
- after, scrolled to the last row: `screens/robolectric-long-cue-after-scrolled.png`

`ContinuousQuickScanLargeFontTest` (`landscapePhoneAtDoubleFont`, `wideLandscapePhoneAtDoubleFont`,
`wideLandscapePhoneInsideItsBarsAtDoubleFont`) checks, under every mapper cue (`AllVerified` included) and the two
framing cues, that each offered action can be scrolled to and shows its whole label. All four actions are offered
except under `AllVerified`, a completed scan, which has no *Review and Correct*.

### The unavailable card

The Quick Scan unavailable card did not scroll either. The scan cards now scroll;
`theDetectorUnavailableCardsButtonsAreReachableOnALandscapePhoneAtDoubleFont` (Robolectric) checks *Close* and both
actions. On the emulator, in the same landscape window at 200% font, with the temporary corrupt model asset (see
below) in throw-away copies of base `d794ff77` and of this change; screenshots are halved to 1170x540:

| Point | Result | Artefact |
|---|---|---|
| Before (base `d794ff77`) | *Enter colors instead* is a squeezed empty outline, its label not visible; a swipe up changes nothing | `screens/emulator-unavailable-card-before.png` |
| After, as opened | *Close* and *Scan face by face* whole; *Enter colors instead* runs off the bottom of the card | `screens/emulator-unavailable-card-after.png` |
| After one touch swipe up | both actions whole with their labels; the first line of the message is scrolled partly out | `screens/emulator-unavailable-card-after-scrolled.png` |
| *Enter colors instead* tapped (after the swipe) | opens the Editor | `screens/emulator-unavailable-card-enter-colors.png` |
| *Scan face by face* tapped (no swipe needed) | opens the face-by-face viewfinder | `screens/emulator-unavailable-card-face-by-face.png` |

TalkBack was checked once more on the scrolling card (portrait, 100% font, first Quick Scan of the app process): the
card text was spoken once, then *Close*, "Button". The reopen case was not repeated.

Note on method: a zero-length `adb shell input tap` was sometimes ignored on the live scan, on the base build too
(3 of 24 on `d794ff77`, 2 of 12 on this branch); a 150 ms press (`input swipe` in place) worked 12 of 12.

## TalkBack and the unavailable card

Forced with a temporary corrupt `sticker_centers_v2_int8.tflite` in a throw-away copy of the tree under `build/`;
the tracked asset was never modified. Portrait, 100% font. Touches went through the emulator console
(`adb emu event mouse`); TalkBack's log level was set to verbose for the capture.

| Case | Result | Artefact |
|---|---|---|
| The card replaces the live scan (first Quick Scan of an app process) | card text spoken once, 3 of 3 runs, then *Close*, "Button" | `speech/unavailable-replaces-live-scan.txt`, `speech/model-load-log.txt`, `screens/talkback-unavailable-replaces-live.png` |
| Quick Scan reopened in the same process (card at once) | **gap**: card text not spoken, 0 of 3 runs; only the window title "Cubentia", then *Close*, "Button" | `speech/unavailable-on-reopen.txt`, `screens/talkback-unavailable-reopen.png` |

`speech/model-load-log.txt` holds only three `CameraService` lines of run 1: connect at 17:50:47.230,
`finishCameraStreamingOps` at 17:50:47.368, disconnect at 17:50:48.412 (about 1.2 s after the connect). It has no
line for the model load failure. The reopen gap is reported, not fixed here.

## Not shown on the emulator

The five behaviour fixes need a read cube, a timing window or API 29 vibration, and are proven by JVM tests only:

| Fix | Tests |
|---|---|
| Reject at most every 2 s | `ContinuousQuickScanFlowTest`: `aFlappingConflictRejectsAtMostEveryTwoSeconds`, `theRejectIntervalLeavesTickAndConfirmAlone` |
| API 29 Reject is two long presses (not felt on any device) | `ContinuousQuickScanScreenTest`: `belowApi30ARejectIsTwoLongPressesApartAndTheConfirmOne` |
| Early review's calibration drops its corrections | `ContinuousQuickScanRouteTest`: `aCalibrationSavedFromAnEarlyReviewDoesNotCarryItsCorrectionsOn`, `anEarlyReviewsCalibrationKeepsAnEarlierCompletedReviewsCorrections` |
| Hand-over *Enter colors instead* pre-fills the Editor | `ContinuousQuickScanRouteTest`: `enterColorsInAHandOverThatKeptNoFaceSeedsWhatQuickScanRead` and the other `enterColorsIn...HandOver` tests |
| Stale frame after a preview change | `CameraXFrameSourceTest.aContinuousFrameTurnsStaleWhenItsPreviewChanges`, `ContinuousQuickScanFlowTest.aStaleFrameKeepsOutlinesFramingCountsAndDebugOverlay` |
| *Scan face by face* before the calibration load | `ContinuousQuickScanRouteTest`: `scanFaceByFaceBeforeTheCalibrationHasLoadedStaysOnTheHandOver` (and `...AcrossARecreation`) |
