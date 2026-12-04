# Issue #507 device checks: adb evidence

Date: 2026-12-03. Build: benchmark variant of main at `56a68968`; the "after fix" captures of the
Activity recreation item use `203adee0`.

Devices: headless emulators only. `GalaxyS24FE_API36` (1080x2340, 450 dpi, TalkBack 16.0.0.738667889) and
`GalaxyTabS7FE_API34` (TalkBack 14.2.0.618048417; display set to 1200x2000 at 320 dpi for the 600 dp check,
or 2000x1200 at 240 dpi for the Lenovo landscape geometry). No evidence comes from the physical Lenovo or
Galaxy S24 FE: most items need a lesson, placement or a solve, which would change stored progress, and
TalkBack speech was not captured on them.

Marks used per point:

- **proven**: shown here; a layout or screen-behaviour point, for which the product owner accepts emulator
  evidence (2026-12-02), or a point that needs no device.
- **emulator only**: shown on the emulator, but not covered by that waiver (TalkBack speech, camera, speed,
  sound, vibration, or a named physical device). Needs the product owner.
- **gap**: not shown, or shown to fail.

Screenshots have the status and navigation bars cropped. Speech files hold utterance text only.

## Verdicts

| Item | Verdict |
|---|---|
| ai-b2-deferred-device-physical-2look-result-line | proven |
| ai-b4-deferred-device-demo-movenote-talkback | emulator only, needs PO (defect found, then fixed) |
| ai-b4-deferred-device-header-wrap-edge | proven |
| epic-1-retro-item-55-deferred-min-frame-floor-fails | emulator only, needs PO |
| epic-14-deferred-14.1-device-check | emulator only, needs PO |
| epic-15-retro-item-214-reproduce-activity-recreation-during-sol | proven (reproduced and fixed) |
| issue-139-deferred-device-gl-cube-34deg | proven on the emulator GPU |
| issue-204-deferred-talkback-two-live-regions | emulator only, needs PO |
| issue-313-deferred-device-check-close-placement | emulator only, needs PO |
| issue-321-deferred-talkback-face-naming | emulator only, needs PO |

## ai-b2: 2-look result line in physical mode

| Point | Mark |
|---|---|
| No result line while *Yes, it's solved* is still offered (checked with the panel scrolled too) | proven |
| The not-qualified line appears after tapping *Yes, it's solved* | proven |
| Qualified wording | not exercised; it shares the same condition (`LessonScreen.kt`, `twoLookResult`) |
| A real cube | the app cannot observe it without a camera scan; the point under test is the screen's timing |

Method: *Faster last layer* practice; the last layer was solved with Move keys (the final Move in physical
mode, entered after *I did something else*). Artefacts: `screens/b2-before-yes.png`, `screens/b2-after-yes.png`.

## ai-b4: MoveNote in a Lesson Demonstration, scrubber colour

| Point | Mark |
|---|---|
| TalkBack reads the MoveNote after each Move, phone size | **gap**: 0 of 6 Step forward taps spoke anything |
| TalkBack reads it when the note is on screen (display forced to 1080x3100) | emulator only: 5 of 6 spoke the note; the first, right after TalkBack was switched on, was silent |
| Scrubber active track is ink-secondary | proven: pixels `#5A6370` (light theme ink-secondary) |

**Defect (found by the 2026-12-03 run):** on a 1080x2340, 450 dpi phone at 100% font the Demonstration's transport pane is
too short to show the MoveNote and scrubber without scrolling. The note is a polite live region
(`PlaybackTransport.kt`), and while it is scrolled out of view TalkBack announces nothing when it changes.
The cause is inferred from the two runs, which differ only in display height. A fix needs a design choice
(where the note or its announcement lives in the short stage).
Artefacts: `screens/demo-note-below-fold-phone.png`, `screens/demo-note-visible-tall.png`,
`screens/demo-scrubber.png`, `speech/demo-movenote.txt`.

**Fixed 2026-12-04** (`DemonstrationPlayer.kt`, `spec-gh-507-demo-movenote-talkback.md`): the Demonstration now
announces the note from an invisible live region outside the scrolling pane, and its visible note is no longer a
live region. Same emulator, debug build:

| Point after the fix | Mark |
|---|---|
| TalkBack reads the MoveNote after each Move, phone size | emulator only: 6 of 6 double taps (forward, back, restart) spoke it once |
| TalkBack reads it once when the note is on screen (1080x3100) | emulator only: 6 of 6 spoke it once |

Not covered on the emulator: a Demonstration with several different Moves, Play and scrubbing (JVM tests only).
Artefact: `speech/demo-movenote-after-fix.txt`.

## ai-b4: wrapped "<N> moves" header

| Point | Mark |
|---|---|
| At 200% font on 360 dp and 320 dp the header fits on one line, clear of the right edge | proven |
| When it does wrap (forced with a 200 dp width) it keeps 16 dp from the right edge (text right edge 994 of 1080 px at 864 dpi) | proven |

Artefacts: `screens/header-360dp-200.png`, `screens/header-320dp-200.png`, `screens/header-200dp-200-wrapped.png`.

## epic-1 item 55: frame floor fails a short capture

| Point | Mark |
|---|---|
| With the floor set too high, `MinFrameCountMetric` fails the run with its message | emulator only: "Captured 346 main-thread UI frames for com.exxerpro.cubentia; minimum is 100000" |
| "On a device" | gap for physical hardware; macrobenchmarks are not run on devices holding progress |

The temporary floor was reverted and never committed. Artefact: `min-frame-floor-failure.txt`.

## epic-14 14.1: entry-level picker

| Point | Mark |
|---|---|
| Welcome *I can already solve it* opens the picker | proven |
| Learn *Find my place*, *Choose my level* opens the picker | proven |
| "First two layers": Stages 1-4 Skipped, 5 In progress, 6-7 Locked | proven |
| "Beginner method": 1-7 Skipped, *Faster last layer* and its 2-look rows offered | proven |
| "2-look": Learn shows the Stages and 2-look rows Skipped; Library opens on a removable OLL chip; removing it shows all; a later visit is unfiltered | proven |
| 200% font fits at 600 dp (Welcome, picker, sheet, Learn, Library chip) | proven |
| TalkBack reads it | emulator only (Welcome, picker, sheet, first Learn rows) |
| Lenovo Tab M10 Plus and Galaxy S24 FE | gap: not run (would change stored progress) |

Observations: the *BETA* buttons are read as "..., BETA" and then again in parts; each skipped Learn row is
long to listen to ("Skipped, 1, Cube fundamentals, Button ... White diamond, Skipped").
Artefacts: `screens/141-*.png`, `speech/141-welcome-picker-sheet-learn.txt`.

## #204: two polite live regions in the Manual Cube Editor

| Point | Mark |
|---|---|
| A paint that creates a problem announces the problem lines and the selected sticker | emulator only: 7 of 7 steady-state paints spoke both |
| A paint that clears the problem announces the selected sticker | emulator only |
| First paint right after TalkBack is switched on with the editor open | emulator only: problem lines spoken, selected line silent (3 of 3). A first paint that changes no problem was silent too (3 of 3), so the two regions colliding does not explain it |
| A physical device (Samsung TalkBack) | gap |

Artefacts: `screens/204-*.png`, `speech/204-editor-problems.txt`.

## #313: Close placement on the scan screen

| Point | Mark |
|---|---|
| Phone portrait, 100% and 200%: prompt above the camera, Close beside Capture below the net, nothing clipped | proven (layout; the camera image is the emulator's virtual scene) |
| Tablet landscape with Lenovo geometry, 100% and 200%: Close beside Capture in the right pane, prompt at its top | proven |
| Prompt swatch glyphs G R B O W Y fit at 200% (tablet) | proven |
| TalkBack order: swatch, prompt, face count, camera hint, Close, Capture, *Enter colors instead* (phone 100% and 200%, tablet 100%) | emulator only |
| PO confirms that the phone-portrait arrangement meets "same control group" | gap: PO decision |
| Lenovo TB128XU and Galaxy S24 FE | gap: not run |

At 200% on the phone "Face 1 of 6" wraps to two lines. Artefacts: `screens/313-*.png`, `speech/313-reading-order.txt`.

## #321: TalkBack face naming

| Point | Mark |
|---|---|
| Unset sticker: "Up sticker 1, not set" (then "Question mark" for the glyph) | emulator only |
| Set sticker: "White sticker, up face, position 1" | emulator only |
| "Confirm or align the wording" | gap: PO decision |

In the current code both forms use the same face words (Up, up); what differs is the sentence shape
("<Face> sticker <n>" against "<colour> sticker, <face> face, position <n>"). The "?" glyph is read aloud.
Recommendation: align the unset form to "Not set sticker, up face, position 1" and silence the glyph.
No code changed. Artefacts: `screens/321-*.png`, `speech/321-face-naming.txt`.

## epic-15 item 214: Activity recreation during Solution Playback

| Point | Mark |
|---|---|
| Recreation by a configuration change (font scale, night mode): chips keep working | proven |
| Activity destroyed with the process alive ("Don't keep activities"): chips went inert | proven (reproduced on `56a68968`) |
| Fixed: the open playback's style input is held for the app process (`SolutionStyleMemory`) | proven on `203adee0`, with JVM tests in `SolutionStyleViewModelTest` |

A style build still running when the Activity is destroyed is dropped; the style that was playing stays.
Artefacts: `screens/214-*.png`, `214-activity-events.txt`.

## #139: GL Lesson cube at 34 degrees

| Point | Mark |
|---|---|
| Settled cube drawn at 34 degrees, 100% and 200% font: drawn box 245x256 px, predicted 245x257 at 34 degrees and 218x228 at 38 | proven |
| Cube fully visible | proven |
| Teaching arrow aligned (100% and 200%) | proven (by eye) |
| Face labels aligned on a rotated view (100% and 200%) | proven (by eye) |
| Galaxy S24 FE hardware GPU | not run; rendered by the emulator (host Intel GPU) |

Observation outside this item: at 200% font with the view rotated, the *View rotated* badge takes a second
header row and the Move key bar is squeezed to a sliver (`screens/139-face-labels-200.png`); at 100% the
second key row is clipped (`screens/139-face-labels-100.png`).
Artefacts: `screens/139-*.png`, `139-cube-size.txt`.

## Review notes (acceptance gate)

- The "text right edge 994 of 1080 px" figure is the text node bound; the visible glyphs end earlier.
- In the 200 dp, 200% header shot the "Suggested" badge also breaks letter by letter.
- There is no saved artefact for the scrolled-panel check of the 2-look result line.
