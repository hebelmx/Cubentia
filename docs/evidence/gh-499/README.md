# GitHub #499: Quick Scan screen follow-ups, evidence

Date: 2026-12-03. Build: benchmark variant of the final code on branch `fix/issue-499-quickscan-screen`; "before" is
base `d794ff77`. Device: headless emulator `GalaxyS24FE_API36` (1080x2340, 450 dpi, Android 16), TalkBack
16.0.0.738667889, port 5580, shut down afterwards. No physical device was used, and this is not Samsung TalkBack.
Path in every emulator run: main app, Solve tab, *Quick Scan*. The camera is the emulator's virtual scene, so no
sticker is ever read. Emulator screenshots are resized (landscape 1170x540, portrait 540x1170).

After merging `origin/main` with GH #508 (PR #539): outlined buttons are now `SecondaryButton`, with a darker border
than in the screenshots here, which predate the merge; the layout tests pass unchanged on the merged tree. Also from
GH #508, a scan that read no non-centre sticker opens a blank Editor.

## Landscape phone at 200% font: nothing scrolls

The side panel and the scan cards do not scroll. The camera pane keeps the shape and size it had before.

The panel is chosen from the tallest cue the line can ever show and all four actions, so no button moves when the cue
changes. Where the normal layout fits, it is used unchanged. Else *Reset* sits beside *Scan face by face* and *Review
and Correct* beside *Enter colors instead*, with widths set by the labels, tighter padding and less rounded corners;
only if that is still too tall, the count and cue use the body medium role and the buttons label medium (both still
follow the font setting). The net takes the height left over and is not drawn when its cell would be under 4 dp.

| Window | Panel at 200% font | Net under the longest cue | Unavailable card |
|---|---|---|---|
| 640x360 dp | two rows of two, normal text | drawn, about 6 dp cell | buttons side by side |
| 640x312 dp | two rows of two, smaller text roles | not drawn | buttons side by side |
| 767x332 dp, 450 dpi (S24 FE inside its bars) | two rows of two, normal text | not drawn (drawn under shorter cues) | buttons side by side |
| 832x384 dp | two rows of two, normal text | drawn, about 9 dp cell | buttons side by side |

JVM proof, at all four sizes: `ContinuousQuickScanLargeFontTest`. The four `...LandscapePhone...AtDoubleFont` panel
tests check, under every cue text (twist, all verified and both framing cues included), that nothing on the screen has
a scroll action; that *Close*, the torch, count, cue and every offered action are wholly on screen, buttons at least
48 dp; that no panel text is cut off or broken inside a word; and that no button moves. All four actions are offered
except under "All 54 stickers verified.", which has no *Review and Correct*. The four `theUnavailableCard...` tests
check the card the same way. `theOtherScanCardsFitTheShortestLandscapePhoneAtDoubleFont` checks the buttons of the
camera-rationale, camera-denied and camera-unavailable cards, which share the card layout, at 640x312 dp.

Longest cue with *Review and Correct* offered (Robolectric native graphics, 767x332 dp, 450 dpi, 200% font, empty
camera pane; the emulator cannot produce this state):

- before: `screens/robolectric-long-cue-before.png` (*Review and Correct* and *Enter colors instead* cut to one word)
- after: `screens/robolectric-long-cue-after.png`

On the emulator, window 832x384 dp (767x332 dp inside the bars), `font_scale 2.0`:

| Point | Result | Artefact |
|---|---|---|
| Live scan before | net an unreadable speck; *Enter colors instead* on three lines in a half-width column | `screens/emulator-live-before.png` |
| Live scan after | net readable under this short cue; *Close*, *Reset*, *Scan face by face*, *Enter colors instead* whole | `screens/emulator-live-after.png` |
| Live scan taps | *Reset* stays on the live scan; *Scan face by face* opens the hand-over and Back returns; *Enter colors instead* opens the Editor; *Close* leaves to Solve | `screens/emulator-handover.png`, `screens/emulator-enter-colors.png` |
| Hand-over viewfinder | *Close*, *Capture*, *Enter colors instead* whole | `screens/emulator-handover.png` |
| Unavailable card before | *Enter colors instead* squeezed to an empty outline | `screens/emulator-unavailable-card-before.png` |
| Unavailable card after | message and both actions whole, side by side | `screens/emulator-unavailable-card-after.png` |
| Card taps | *Scan face by face* opens the face-by-face viewfinder; *Enter colors instead* opens the Editor; *Close* leaves to Solve | `screens/emulator-unavailable-card-face-by-face.png`, `screens/emulator-unavailable-card-enter-colors.png` |

## TalkBack and the unavailable card

The card's pane title is set 600 ms after the window has focus, so it is not lost behind the new window's own
announcement. Forced with a temporary corrupt `sticker_centers_v2_int8.tflite` in a throw-away copy of the tree under
`build/`; the tracked asset was never modified. Portrait, 100% font. Touches went through the emulator console
(`adb emu event mouse`); TalkBack's log level was set to verbose.

| Case | Card text spoken | Order | Artefact |
|---|---|---|---|
| The card replaces the live scan (first Quick Scan of an app process) | exactly once in 3 of 3 runs | "Cubentia", "Close", "Button", card text | `speech/unavailable-replaces-live-scan.txt`, `screens/talkback-unavailable-replaces-live.png` |
| Quick Scan reopened in the same process (card at once) | exactly once in 3 of 3 runs | the same | `speech/unavailable-on-reopen.txt`, `screens/talkback-unavailable-reopen.png` |

The detector's failure line is in the first file: `Unable to load sticker_centers_v2_int8.tflite; continuous detector
disabled`. JVM proof of the mechanism:
`ContinuousQuickScanScreenTest.unavailableCardSetsItsPaneTitleOnlyAWhileAfterTheWindowHasFocus`.

## Not shown on the emulator

These fixes need a read cube, a timing window or API 29 vibration, and are proven by JVM tests only:

| Fix | Tests |
|---|---|
| Reject at most every 2 s | `ContinuousQuickScanFlowTest`: `aFlappingConflictRejectsAtMostEveryTwoSeconds`, `theRejectIntervalLeavesTickAndConfirmAlone` |
| API 29 Reject is two long presses | `ContinuousQuickScanScreenTest.belowApi30ARejectIsTwoLongPressesApartAndTheConfirmOne` |
| Early review's calibration drops its corrections | `ContinuousQuickScanRouteTest`: `aCalibrationSavedFromAnEarlyReviewDoesNotCarryItsCorrectionsOn`, `anEarlyReviewsCalibrationKeepsAnEarlierCompletedReviewsCorrections`, `anEarlyReviewsCalibrationDropsTheEarlierCorrectionsItRepaintedOrRemoved` |
| Hand-over *Enter colors instead* pre-fills the Editor | `ContinuousQuickScanRouteTest.enterColorsInAHandOverThatKeptNoFaceSeedsWhatQuickScanRead` and the other `enterColorsIn...HandOver` tests |
| Stale frame after a preview change | `CameraXFrameSourceTest.aContinuousFrameTurnsStaleWhenItsPreviewChanges`, `ContinuousQuickScanFlowTest.aStaleFrameKeepsOutlinesFramingCountsAndDebugOverlay` |
| *Scan face by face* before the calibration load | `ContinuousQuickScanRouteTest`: `scanFaceByFaceBeforeTheCalibrationHasLoadedStaysOnTheHandOver` (and `...AcrossARecreation`) |

Note on method: on the live scan a zero-length `adb shell input tap` is sometimes ignored, on base too (3 of 24 on
`d794ff77`), so taps here are 150 ms presses (`input swipe` in place).

## Superseded files

Kept from the first, scrolling version of this change; they do not describe the final behaviour:
`screens/emulator-unavailable-card-after-scrolled.png`, `screens/robolectric-long-cue-after-scrolled.png` and
`speech/model-load-log.txt`.

## Deferred

- After the preview is resized or replaced, the outlines from the old preview stay on screen and are averaged into the
  first frame of the new one.
- *Enter colors instead* on the camera-unavailable card, reached during a hand-over to face by face, opens a blank
  Editor: what had been scanned is not filled in.
- A layer twist within 2 s of a conflict buzz gets no buzz of its own.
- Vibration was not felt on any device (including the two-press pattern below API 30), and Samsung TalkBack was not
  checked. No physical device was used.
- The TalkBack fix depends on timing (600 ms after window focus); it was measured on this one emulator and TalkBack
  version. TalkBack reads the card text after "Close, Button".
- At 640x312 dp and 767x332 dp with 200% font the mapped-net picture is not drawn under the longest cues: there is no
  room left for it.
- Landscape windows smaller than 640x312 dp, or fonts above 200%, were not checked.
- The face-by-face (hand-over) viewfinder in landscape at 200% font still draws its small net as a tiny dot (visible in
  `screens/emulator-handover.png`). This change did not touch that screen.
- The calibration panel (offered from a review) still scrolls, as it did before this change.
- *Review and Correct* and the torch button were not seen on the emulator (no cube to read, no flash unit).
