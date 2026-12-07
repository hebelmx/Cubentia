---
title: 'Story 10.40 part A: Quick Scan screen runs on the free-order reader (debug build)'
type: 'feature'
created: '2026-12-07'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: 'c5e4ef8f451bf32416f1f95e8ae407a15ce5db25'
context:
  - '{project-root}/_bmad-output/implementation-artifacts/epic-10-context.md'
  - '{project-root}/_bmad-output/planning-artifacts/sprint-change-proposal-2026-12-06-quick-scan-free-order-back-end.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The free-order reader (`FreeFaceScan`, Story 10.39) is in `:core:domain` but no build uses it: Quick Scan still runs `ContinuousFaceletMapper`, which finishes too few scans on the Lenovo.

**Approach:** In the debug build the Quick Scan pipeline feeds `FreeFaceScan`, and the screen shows side tiles, "Sides seen: N/6" and the new cues, as section 4.3 of the proposal says. Release and every other build type keep the mapper and today's screen. One named switch in `build-logic` chooses. This is part A of two (PO split 2026-12-07): the session recording of decodes, the debug timing line and the device evidence are part B.

## Boundaries & Constraints

**Always:** With the mapper chosen, behaviour and every existing test stay as they are (the layout and 200% font tests of Story 10.32 pass unchanged). All Learner text from `en.json`. The decode runs at most once a second. Frames stay in memory. A scan completes only with the cube `FreeFaceScan` accepted; after the first accept no further frame is fed. `frames.jsonl` keeps its format. No new dependency.

**Never:** No change to `FreeFaceAssembler`'s decode or accept rule, to `ContinuousFaceletMapper`, or to feature-flag levels. No removal of mapper code or strings (Story 10.42). No *Review and Correct*, kept faces or Editor seed from a free-order scan. No layer-turn detection or message. No manifest change, `decodes.jsonl`, timing line or device evidence here (part B). Device recordings and the release call are Story 10.41.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Nothing in view | no face read for 3 analysed frames | cue "Bring the cube into view."; 0 tiles; "Sides seen: 0/6" | N/A |
| Framing | cube mostly out of view, or too small | "Move the cube into the frame." / "Move the cube closer." win over the reader's cues (3-frame rule unchanged) | N/A |
| Sides arriving | 1 to 5 sides seen | tiles as read with colour-blind glyphs, count N, cue "Turn the cube to show every side (N of 6 seen)."; TalkBack announces each count increase | N/A |
| Six sides, no cube | six seen, not accepted | cue "Tilt the cube so two sides show at once." | N/A |
| Glare | more than half of the last second's face reads had glare | cue "Tilt the cube away from the light." instead of the reader's cue | N/A |
| Still unsure | 30 s since six sides were first seen, no accept | cue "Still not sure. Tap Reset, or scan face by face." until accept or Reset | N/A |
| Accepted | reader accepts a cube | cue "All 54 stickers verified.", confirm pulse, Scan Review opens with that cube; *Accept* returns the standard `ScanOutcome`; a solved cube gives the Solve tab's already-solved message | N/A |
| Reset | *Reset* | reader, tiles, count, 30 s clock cleared | N/A |
| Fallbacks | *Scan face by face* / *Enter colors instead* | Guided asks for all six faces; the Editor opens empty | N/A |
| Close or Back | 0 sides / 1 or more | leaves at once / asks "Discard this scan?" | N/A |
| Detector unavailable | detector cannot run | the unavailable card, unchanged | N/A |
| Recording (debug) | a session is recorded with the free-order reader | it saves as today with `frames.jsonl` unchanged; no mapper snapshot lines are written | N/A |

</frozen-after-approval>

## Code Map

"camera/" = `app/src/camera/kotlin/dev/cubentia/app/camera/`, "cont/" = `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/`.

- `core/domain/.../recognition/freeface/FreeFaceScan.kt` -- `onFrame(frameIndex, timestampMs, observations)`, `progress` (stable tiles, cue), `reset()`. Stop feeding at the first accepted step. `FreeFaceReplay` (evaluation source set) replays `frames.jsonl` with its `timestampMs`.
- `cont/ContinuousScanPipeline.kt` -- detector, fitter, sampler, then `mapper.processFrame` (L241); `reset`/`export`/`exportHandoff` (L420-430); stage timings (`mapNs`); the `tap` call. Default constructor must keep the mapper (pipeline tests).
- `cont/ContinuousScanEngineModule.kt` -- `factory` builds `PipelineEngine(ContinuousScanPipeline(...))`: the place to choose the reader. `camera/ContinuousScanEngine.kt` -- `ContinuousFrame`, `ContinuousScanEngine`, `ContinuousFrameTap`.
- `camera/ContinuousQuickScanFlow.kt` -- screen state: `count`, `cueText` (framing rule, `FRAMING_CUE_FRAMES`), outlines, `CountAnnouncement`, `pulsesSince`, `reviewAtMs`, `confirmClose`, `allCueTexts()`.
- `camera/ContinuousQuickScanScreen.kt` -- outline canvas L103, count L179, buttons L210-271, `ContinuousNet` L708, `CueAnnouncer` L137-198.
- `camera/GuidedScanActivity.kt` -- `resetContinuous` L982, `completeContinuous` L1016 (`ScanReview.from(handoff)`, `reviewCalibration`), `switchToFaceByFace` L1076, `onEnterColors` L228, close/discard L543-580, saved calibration for the live scan L183/L679.
- `build-logic/.../policy/FeatureFlagLevels.kt`, `ReleaseConventionPlugin.kt` L140 -- pattern: policy object, `buildConfigField`, unit test (`FeatureFlagLevelsTest`).
- `app/src/camera/debug/.../session/ContinuousSessionWriter.kt` -- tap `onFrame` L215 takes the mapper snapshot, writes `snapshots.jsonl` L411-432; `timestampMs = sensorTimestampNs / 1e6` L441 (use the same for the reader). `app/src/camera/debug/.../debugview/QuickScanDebugProbe.kt` reads the snapshot and `mapper.lastPlausibleQuadCount`; both must keep working without a mapper.
- Tests: `app/src/testDebug/.../camera/ContinuousQuickScan{Flow,Screen,LargeFont,NetDrawing,Route}Test.kt` (build mapper states; must pass unchanged), `camera/continuous/ContinuousScanPipeline*Test`, `ContinuousScanEngineModuleTest`.
- `core/domain/src/main/resources/content/strings/en.json` -- `msg.quick-scan.free.*` (three exist), `msg.quick-scan.continuous.{bring-into-view,move-into-frame,move-closer}` reused.

## Tasks & Acceptance

**Execution:**
- [x] `build-logic/.../policy/QuickScanReaderPolicy.kt` (new) + `ReleaseConventionPlugin.kt` + test -- `BuildConfig.QUICK_SCAN_READER`: `FREE_ORDER` for the `debug` build type, `CONTINUOUS` for every other; Gradle property `quickScanReader` overrides it for debug only (evidence runs). Tested for both build types.
- [x] `cont/ContinuousScanPipeline.kt`, `ContinuousScanEngineModule.kt`, `camera/ContinuousScanEngine.kt` -- with the free-order reader the pipeline gives each analysed frame's observations to `FreeFaceScan` (timestamp as the recorder writes it), never calls the mapper, outlines the faces read in this frame, and carries progress, accepted cube and glare share in `ContinuousFrame`; reset resets the reader; the live saved calibration is not read.
- [x] `camera/ContinuousQuickScanFlow.kt` -- free-order state beside the mapper's: count = tiles, cue order of the matrix, 30 s clock, announcements, tick and confirm pulses, `allCueTexts()` extended.
- [x] `camera/ContinuousQuickScanScreen.kt` -- six face tiles instead of the net, "Sides seen: N/6", no *Review and Correct*, for free-order state only; same layout slots.
- [x] `camera/GuidedScanActivity.kt` -- accept opens Scan Review with the accepted cube (saved torch-less calibration for retakes); fallbacks start empty; close rule on tiles.
- [x] `core/domain/.../strings/en.json` -- `msg.quick-scan.sides-seen`, `msg.quick-scan.free.still-unsure`, `msg.quick-scan.free.tilt-away-light`.
- [x] `ContinuousSessionWriter.kt`, `QuickScanDebugProbe.kt`, `ContinuousFrameTap` -- accept a frame without a mapper snapshot: the writer skips the snapshot line, the probe shows what it can.
- [x] `app/src/testDebug/...` -- a test for every matrix row; pipeline tests for both readers.
- [x] `_bmad-output/implementation-artifacts/sprint-status.yaml` -- story status per the workflow.

**Acceptance Criteria:**
- Given the debug build, when Quick Scan opens from the Solve tab, then the free-order reader runs; given the release build, then the mapper runs and the screen is today's.
- Given TalkBack, then count increases, cue changes and completion are announced as today.
- Given `./gradlew spotlessCheck build`, then it passes with Kover at or above 80%; `:app:checkCameraSize` and `:app:checkReleaseSize` pass.

## Implementation Notes

## Spec Change Log

- 2026-12-07: cue order. The matrix rows "Glare" and "Still unsure" do not rank the cues against each other or against the framing cues. The owner approved this order at the spec checkpoint: accepted, bring into view, move into frame, move closer, still not sure, glare, the reader's cue. The first build had "Still not sure" above the framing cues; corrected before review.

## Review Triage Log

| Layer | Finding | Verdict | Route | Evidence |
|---|---|---|---|---|
| blind, edge | Missing sensor timestamp freezes the scan after one decode | medium | patch | True by reading `readFreeOrder`; fallback clock added. |
| edge | Sensor timestamp going backwards | low | reject | CameraX sensor timestamps are monotonic; no shown path; fix adds state. |
| blind, edge | Glare share stale on skipped frames | low | patch | True; a skipped frame reports 0. |
| edge | Outlines freeze through a run of unanalysed frames | low | patch | True; aged as the mapper path does. |
| edge | "Still not sure" right after a pause | false | reject | The matrix says 30 s since six sides were first seen. |
| blind | "Still not sure" needs frames to appear | low | reject | Frames arrive continuously while the screen is live. |
| blind, edge, gap | Unfinished free-order recordings get outcome `LOST_TRACKING`; lost saved net | medium | defer (part B) | True; part B records the reader and decodes and owns the outcome. Added to the part B entry. |
| blind | Timing run line counts no reads; decode time in no stage | medium | defer (part B) | True; the timing line is part B. Added to the part B entry. |
| blind | Part A recordings cannot be told from mapper sessions | low | defer (part B) | The manifest `reader` field is part B. |
| blind | `onFreeOrderFrame` defaults to a no-op | low | reject | One implementation exists; making it abstract changes existing test fakes. |
| blind, gap | Free-order detector region untested | medium | patch | True: every free-order pipeline test used `fullFrameInterval = 1`. |
| blind | Review of an accepted cube with no saved calibration untested | medium | patch | True, and it is the normal first run. |
| blind | "Sides seen: 6/6" with "Turn the cube… (6 of 6 seen)" | low | defer | Real but rare (2 of 563 decodes on recordings); a fix needs a new text or a reader change. Filed. |
| blind | Cue order differs from the matrix wording | low | reject | Order approved by the owner at the spec checkpoint; recorded in the Spec Change Log. |
| blind, gap | Nothing pins the debug build to the free-order reader | medium | patch | True: the app-side check held for either value. |
| blind, gap | No 200% font or small-size test for the free-order screen | medium | patch | True. |
| blind | `allCueTexts()` mixes both modes | medium | patch | True: the release screen reserved height from free-order strings. |
| blind | Fake empty snapshot is read by the activity | false | reject | `twistDetected` is always false on it; no bad outcome. |
| gap | Three `newContinuousFlow()` sites not exercised with a free-order engine | low | defer (part B) | Self-healing on the next frame, debug-only; part B touches recording. |
| gap | Reader timestamp vs recorder rounding only tested on whole milliseconds | low | defer (part B) | Both use Long division today; part B replay test pins it. |

## Design Notes

- The screen takes its mode from the frame it is given, not from the switch, so mapper-state tests in the debug variant keep passing and the route tests' fake engine works for both.
- Tiles show colours as read with no "provisional" marking: the count says "seen" and the placed net appears only in Scan Review (PO decision 5 of the proposal). Tile colours can change between decodes (see `deferred-work.md`).
- The decode runs on the analyser thread; its cost on the Lenovo is measured in part B.
- Review from an accepted cube goes through the existing hand-off type filled with the 54 colours and no measured centres, so retake and calibration code stays one path.

## Verification

**Commands:**
- `./gradlew :build-logic:test :app:testDebugUnitTest --tests '*QuickScan*' --tests '*ContinuousScan*'` -- expected: all pass.
- `./gradlew spotlessCheck build` -- expected: BUILD SUCCESSFUL.

**Environment:** work only in the worktree `/mnt/e/Dynamic/IndFun/Cubentia-10-40`. `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`. No commit, no push.
