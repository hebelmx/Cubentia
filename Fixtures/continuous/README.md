# Continuous Quick Scan sessions (Story 10.34)

Each directory here is one **operator-curated** continuous Quick Scan session recorded from the **debug build's Solve-tab
Quick Scan** (its debug-only recording mode, AD-9 Frames as amended by SCP 2026-11-25 and SCP 2026-11-26). The frames come
from the same camera configuration (`ScanFrameSource`), detector, lattice fitter, sampler and reader, with the same
outlines, side tiles, *Sides seen* count and torch a Learner sees. Recording is developer tooling (AD-15): no
Learner-installable build can record a session (`check<Variant>FixtureWriter` fails any non-debuggable variant carrying a
class of the debug-only package `dev.cubentia.app.camera.session`, and those variants show no Rec control).

Size limits, enforced by `./gradlew :checkFixtureSize` (part of `check`/`build`, no Git LFS): **15,000,000 B per session
directory, 60,000,000 B for this whole folder** (decimal bytes).

**2026-12-07, Story 10.42.** The continuous mapper that read Quick Scan until then is removed; every build reads with
the free-order reader (`FreeFaceScan`). Sessions recorded before that ("mapper-era": `snapshots.jsonl`, no `reader` in
the manifest, or `"reader": "continuous"`) stay here and under `docs/evidence/` as files, and every file of them still
decodes. Their `snapshots.jsonl` can no longer be reproduced: the tasks `replayContinuousSession` (with
`--refresh-golden`), `reportMapperDeviations` and `generateSyntheticSessions`, the folder `mapper-parity/` and
`tools/mapper-parity/` went with the mapper. The comparison of the two readers on record is in
`docs/evidence/quick-scan-2026-12/free-order-2026-12-07/README.md` and `free-order-2026-12-07-rerecord/README.md`.

## Checked-in sessions

| Session | What it is | Outcome | Partition |
| --- | --- | --- | --- |
| `synthetic-complete-v1/` | **Synthetic**, mapper-era, generated from `SyntheticCubeStream` scenario `1_scrambled_stickered_regrip` (130 frames, no images) | COMPLETE | UNASSIGNED |
| `synthetic-partial-v1/` | **Synthetic**, mapper-era, the first 96 frames of `SyntheticCubeStream` scenario `4_mid_solve_f2l_symmetric_regrip` (46 of 54 stickers committed, 8 unknown; no images) | PARTIAL | UNASSIGNED |

Both are honestly labelled `"synthetic": true` with device `synthetic (SyntheticCubeStream)`; their `labels.json` comes
from the generator's known cube state, not from an operator. They are **frozen files**: their generator went with the
mapper (Story 10.42), so they are never regenerated. The tests read them to prove that a mapper-era session still
decodes (`ContinuousSessionJsonTest`) and replay their frames through the free-order reader for the Python parity check
(`FreeFaceParityTest`). They are not device evidence.

## Format (schema 1)

One neutral format (`core/domain/.../continuous/session/ContinuousSession.kt`) is used by the writer, the session checks and the tests.

| File | Contents |
| --- | --- |
| `manifest.json` | Written **last**. `sessionId` (`<yyyyMMdd-HHmmss>-<device>[-<label>]`, `[a-z0-9-]`), `synthetic`, `createdAt`, `device` (model, manufacturer), `cube`, `lighting`, `partition` (`TUNING` \| `HELDOUT` \| `UNASSIGNED`, for the whole directory and everything derived from it), `model` (file, SHA-256, LiteRT version, delegate `XNNPACK`, threads 2), `buildCommit` (full hash), `frameCount`, `framesWithObservations`, `imageEvery` (N = 3), `imageFrames`, `geometry` (rotation, analysis size, crop rect, upright size, letterbox scale and pads into the 256 × 256 model input, as the detector used them on the first frame it read), `geometryChanges` (`[{frameIndex, geometry}]`, e.g. after a rotation; empty when every frame had `geometry`), `timing` (first/last sensor timestamp, duration, mean interval), `captureSkips`, `droppedFrames` (estimated from sensor-timestamp gaps), `stopReason` (`OPERATOR` \| `COMPLETE` \| `RESET` \| `FRAME_CAP` \| `SIZE_CAP`), `outcome` (`COMPLETE` \| `PARTIAL` \| `FAILED` \| `LOST_TRACKING`, derived, never chosen), `latencyP50Ms`/`latencyP95Ms`, `latencyBaselineP50Ms` (null when the device had no baseline yet), `defective` + `defectReasons`, `bytes` (frame lines, decode or snapshot lines and PNGs), `reader` (`free-order`; `continuous` or absent in a mapper-era session) and `readerRevision` (Story 10.40), `goldenRevision` (mapper-era sessions only: set by the removed golden refresh). |
| `frames.jsonl` | One line per frame the engine returned (`preview` with an image, see *Repository copies*): `frameIndex`, `timestampMs` (sensor), `analyzerMs`, `inferenceMs`, `observations` (neutral `QuadObservation`s: quad, 9 cell RGBs and qualities, sharpness, glare, score; `[]` when no face was fitted), `peaks` (detected centres in model-input pixels), `image` (or null), `skipped` (true for a frame the pipeline did not read: an invalid crop or the detector unavailable; no observations and no decode). |
| `decodes.jsonl` | One line per decode of the free-order reader (at most one a second): `frameIndex` of the frame that triggered it, `kind` (`few` \| `none` \| `legal`), `fixedFaces`, `alternatives`, `accepted`, `net` (54 URFDLB characters, empty when there is no cube), `colorMargin`, `uniqueByVotes` (only when true). These are **predictions**. |
| `snapshots.jsonl` | **Mapper-era sessions only** (never written since Story 10.42, still decoded): one line per read frame, the removed mapper's snapshot (kind, net as 54 URFDLB characters `W Y G B R O` / `.`, complete state, conflicts, tracked quads, anchoring, cue, counts). These are **predictions**. |
| `labels.json` | Optional operator **truth**, kept apart from predictions: 54 stickers URFDLB row-major, each `color` (null = explicit unknown) + `source` + `reviewed`, and `countCheck` (`PASSED` \| `OVERRIDDEN` + `overrideReason` \| `REFUSED`) from `StickerTruthCheck` (the Story 10.28 rule). |
| `images/frame-<idx>.png` | Every 3rd frame's detector model input: 256 × 256 RGB, lossless. |

On the device a session streams into `files/continuous-sessions/.tmp-<sessionId>/` (app-specific storage) and becomes
complete only when it is renamed to `<sessionId>/` after `manifest.json` is written. Every reader (the session checks and tests;
`:checkFixtureSize` counts bytes only) ignores `.tmp-*` directories and any directory without `manifest.json`.

Budgets: the analyzer thread only copies the frame into one of 8 preallocated slots of a bounded queue; a frame that finds
no free slot is not captured and counts in `captureSkips`. JSON, PNG encoding and file I/O run on one writer thread.
Caps: 600 frames, 40,000,000 B on the device. A session is **defective** when `captureSkips > 0`, or when the device has a
no-capture baseline and the capture p50 is more than 1.10 × the baseline p50. A session saved with no baseline yet gets
`latencyBaselineP50Ms = null` and is judged on skips only.

## Operator procedure (PO step, debug build)

1. Install the debug build, open the Solve tab and start **Quick Scan** (the real entry point; there is no separate
   recorder). In the debug build the camera area shows a **Rec** control in its bottom-start corner.
2. Tap **Rec**. It clears the scan (like Reset) and starts recording; a red dot reads `REC <frames> · <skips> skips` at the
   top of the camera area, and Rec reads **Stop**. Turn the cube as usual: outlines, side tiles, count, cue and torch are the
   Learner's.
3. Recording stops when you tap **Stop**, when the scan completes (`Stopped: complete`; the sheet opens before Scan
   Review), when you tap Reset (`Stopped: reset`; the scan is cleared after Save or Discard), or at a cap
   (`Stopped: frame cap` / `Stopped: size cap`). Leaving the screen (Close/Back, Scan face by face, Enter colors instead,
   the background, the detector becoming unavailable) stops it first; after the background the screen comes back to the
   sheet, and a screen left for good with the sheet unanswered deletes the `.tmp-*` directory.
4. The **session sheet** cannot be swiped away, closed by an outside tap or by Back. It shows the stop reason, frames,
   skips and MB, the capture p50/p95, the device baseline p50 (or *No baseline yet*), the derived outcome and, when it
   already applies, *Will be marked defective: …*. Fill **Cube** and **Lighting** (free text, pre-filled with the last values,
   chips `stla`/`stlb`/`stka`/`stkb` and `warm`/`low`/`cool`/`backlit`) and pick a **partition** (default `UNASSIGNED`).
5. **Run baseline (30 s)** first, once per device: the pending session is kept aside and a fresh engine with no capture runs
   on the live screen (indicator `Baseline <seconds> s`; Reset, Scan face by face and Enter colors instead are disabled). After 30 s the
   per-device p50/p95 is stored in `files/continuous-sessions/.baseline-<model>.json`
   and the pending session's sides, count, cue and hold come back with the sheet. Close/Back, the background or a detector
   failure end the run without storing a value.
6. **Save** writes the group and shows `Saved <sessionId>` (with ` · defective: <reasons>` when it applies) and **Label**.
   **Discard…** asks *Discard this recording?* and deletes the temp directory. For a session stopped by completion, Save
   holds the Scan Review hand-off until you dismiss the notice or close the labeller; Discard continues at once.
7. **Label** (optional) opens the full-screen labeller: six face chips, the face's net and a palette (six colours and
   **Unknown**, stored as `null`), pre-filled with the cube the session accepted (all **Unknown** when it accepted none). **Save labels** stays locked until every pre-filled sticker is tapped; `StickerTruthCheck` decides, and a
   refused count (`Not saved: White 10 (over) · Blue 8 (under) · 2 unknown`) offers **Override…** (non-empty reason) or
   **Keep as refused**. Closing it returns to the notice.
8. adb mirrors the on-screen controls while Quick Scan is open (a command whose control is unavailable is ignored and
   logged under `QuickScanSession`; a save or discard sent while recording stops first). The receiver accepts only senders
   holding `android.permission.DUMP` (`adb shell` does; an installed app cannot):

   ```sh
   tools/cube-session.sh session lenovo start --cube stla --lighting warm --partition TUNING --label run1
   tools/cube-session.sh session lenovo stop          # opens the same sheet
   tools/cube-session.sh session lenovo baseline      # from the sheet only
   tools/cube-session.sh session lenovo save --lighting low   # extras override the sheet fields; or: discard
   # the same as: adb shell am broadcast -a dev.cubentia.debug.RECORDER_SESSION -p com.exxerpro.cubentia --es command start --es label run1
   adb logcat -s QuickScanSession:*
   ```

   Debug builds also take an exposure offset (GH #473) while a Quick Scan screen is open; it applies to the continuous scan
   only, defaults to 0, is kept until the process ends and is restored to 0 whenever the scan is left:
   `adb shell am broadcast -a dev.cubentia.debug.QUICK_SCAN_EXPOSURE --ef ev -0.5 -p com.exxerpro.cubentia` (the
   `CubentiaScanDiag` log shows `quickScan exposure ev= index= range= step=`).

9. Pull: `tools/cube-session.sh session lenovo pull` copies `files/continuous-sessions/` (via `run-as`) into
   `build/continuous-sessions/<device>/`.
10. Curate: copy only the chosen complete session directories (never `.tmp-*`, never `.baseline-*.json`) into
    `Fixtures/continuous/` with the copy tool, never by hand (see *Repository copies* below):
    `python3 tools/continuous-session-copy.py copy build/continuous-sessions/<device>/continuous-sessions/<id> Fixtures/continuous`.
    Then keep or set their partition (a session and everything derived from it stay in one partition;
    held-out sessions are never used for tuning), then run `./gradlew :checkFixtureSize`. A checked-in session must stay
    ≤ 15,000,000 B; a full 600-frame capture with a PNG every 3rd frame (~200 KB each) can exceed it, so record a shorter
    session (about 200 frames or less) for check-in rather than deleting files from one.
## Repository copies: only what the preview showed (GH #498)

The detector reads the whole analysis frame (GH #415), so a recorded model input can hold area the Learner's preview never
showed. The recording on the device keeps that exact input, and each frame with an image records in `preview`
(`{left, top, right, bottom}`, model-input pixels, right and bottom exclusive) the part made only from what the preview
showed (3 upright pixels inside its edge). Nothing is recorded when the preview size is unknown.

```sh
python3 tools/continuous-session-copy.py copy <session-dir> <dest-parent>                    # images blanked
python3 tools/continuous-session-copy.py copy <session-dir> <dest-parent> --without-images   # numbers only
python3 tools/continuous-session-copy.py check                                               # the repository gate
```

`copy` blanks every pixel outside `preview` and sets `imagesBlankedOutsidePreview` in the manifest; the source is not
changed. It refuses the images, and writes nothing, when an image has no recorded region (any recording made before
GH #498), is missing or is not the recorder's 256 × 256 RGB PNG. `check` fails a committed session (here,
`docs/evidence/` or anywhere else in the repository) holding an image without a region, with a pixel outside it, without
the mark, or any file that is neither JSON, Markdown nor an image its frames name. It runs in CI Tier 1 and in
`./gradlew check`.

**A blanked copy is not an exact replay.** The free-order checks read only the numbers and are unaffected. Its images are not the
detector's inputs: the image replay refuses it (`EXCLUDED <id>: ...`), so run image replay on the original recording. The
`observations` and `peaks` of a copy still describe the whole frame the detector read; they are numbers, not pixels.

## Checks and replay

A free-order session is checked from its numbers (not part of `check`, except the tests named here):

```sh
# device recordings against the scramble written down for each scan (see tools/quick-scan-freeface-spike/README.md)
./gradlew :core:domain:scoreFreeOrderSessions --args='ROOT TRUTH.json'
# the frames of any session, mapper-era ones included, through the free-order reader
./gradlew :core:domain:replayFreeFace --args='OUT.jsonl . Fixtures/continuous docs/evidence/quick-scan-2026-12'
```

`scoreFreeOrderSessions` also replays each session's `frames.jsonl` through the current reader and compares the result
with its `decodes.jsonl` (`FreeOrderSessionCheck`; a "not exactly replayable" session has frame gaps or capture skips).
`FreeOrderSessionTest` and `FreeFaceParityTest` (in `:core:domain:test`) do the same for every session in the
repository and compare the Kotlin reader with the Python reference decode by decode. A mapper-era session is reported
as such by the scorer and is not scored: there is no reader left that reproduces its `snapshots.jsonl`.

Image replay (instrumented debug test; LiteRT is Android-only):

```sh
adb push build/continuous-sessions/<device>/continuous-sessions/<id> /data/local/tmp/cubentia-10-34-sessions/<id>  # the original, not a blanked copy
adb push candidate.tflite /data/local/tmp/cubentia-10-34-candidate.tflite        # optional
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.cubentia.app.camera.ContinuousImageReplayDeviceTest
```

With the recorded model (its SHA-256 must match the manifest) each stored PNG must give the same centre count, every
centre within 2 px (model-input pixels) after nearest matching, and the same per-sticker colour class; a candidate model's
differences are logged (`CubentiaImageReplay`), never failed.

`exportKotlinStickerReads` is not used for Quick Scan; it stays for its legacy
`Fixtures/corner` + `tools/sticker-model/holdout.json` readers (`docs/evidence/10-35/legacy-replay.md`).
