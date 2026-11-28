---
title: 'GH #407: Continuous Quick Scan crops the detector input to the tracked cube and cues "Move the cube closer."'
type: 'feature'
created: '2026-11-28'
status: 'done'
baseline_revision: '4bd3613c82e02ea71c096cee9a2c09c4ed349fab'
review_loop_iteration: 0
followup_review_recommended: false
context:
  - '{project-root}/AGENTS.md'
  - '{project-root}/_bmad-output/planning-artifacts/sprint-change-proposal-2026-11-27-quickscan-framing-crop.md'
warnings: []
deferred:
  - summary: >-
      Device comparison (crop on vs crop off: side-face sticker coverage and time to 6/6, with the #406 per-stage timings) on the Story 10.33 physical-device matrix or a Story 10.34 replay.
    evidence: >-
      Explicitly deferred out of the #407 fix gate by SCP 2026-11-27 quickscan-framing-crop (section 5) and epics.md:2991; tracked as a Story 10.33 matrix / Story 10.34 replay action item.
    location: >-
      _bmad-output/planning-artifacts/epics.md (Story 10.32, line 2991)
    severity: medium (deferred by PO)
---

<intent-contract>

## Intent

**Problem:** Continuous Quick Scan always letterboxes the full upright camera frame to 256×256, leaving side-face stickers on a normally held cube only ~2–3 heatmap cells apart (64×64 heatmap, stride 4) so `FaceLatticeFitter` loses peaks, and giving Learners no cue when the cube is simply too small in the frame.

**Approach:** When the previous analysed frame tracked faces, crop the detector input to a square region of interest around the tracked faces (expanded by 35% margin and clamped to the full upright frame), letterbox that ROI alone to 256×256, and map its peaks back to full-frame upright coordinates and preview fractions while falling back to the full frame on loss, every N analysed frames, or fewer faces than the last full-frame read. Compute the largest per-face median neighbouring-sticker spacing scaled to the full frame's 256-pixel input and show the `en.json` cue "Move the cube closer." on the camera side with 3-frame hysteresis and the approved cue precedence order.

## Boundaries & Constraints

**Always:**
- Model input remains `256×256` (`StickerCenterModelContract.INPUT_SIZE`); inference runs at most once per analysed frame (no same-frame double inference).
- Tracked-cube ROI: bounding box of the previous analysed frame's tracked face quads (`snapshot.trackedQuads`) in full-frame upright coordinates, expanded into a square by `ROI_MARGIN_FRACTION = 0.35` (one named constant), shifted/clamped to `[0, fullUprightW] × [0, fullUprightH]`, converted to raw sensor bounds for any rotation (`0, 90, 180, 270`) and non-zero crop rect, letterboxed alone to 256×256, and peaks mapped back to full-frame upright coordinates (within `0.5 px`) and full-frame `PreviewView` fractions so `FaceLatticeFitter`, `ContinuousFaceSampler`, `ContinuousFaceletMapper`, and overlay projection are unchanged.
- Full-frame fallbacks (in `ContinuousScanPipeline`): read the full upright frame instead when (1) nothing was tracked on the previous analysed frame, (2) every `FULL_FRAME_INTERVAL = 15` analysed frames (one named default held in one place), or (3) the previous cropped read fitted fewer faces than the last full-frame read. `reset()` clears ROI tracking state; skipped frames neither advance nor reset it.
- "Move the cube closer." metric: for each fitted face in full-frame upright coordinates, take the median Euclidean distance across its 12 neighbouring sticker-centre pairs (6 row pairs + 6 column pairs in the 3×3 `gridCenters` lattice); take the largest per-face median across the frame's fitted faces, and scale to the full frame's 256-pixel model input (`maxMedianPx * 256.0 / max(fullUprightW, fullUprightH)`), independent of resolution and of the ROI crop.
- "Move the cube closer." thresholds and hysteresis (named constants in `ContinuousQuickScanFlow.Companion`): show when `< MOVE_CLOSER_SHOW_PX` (`12.0` px) for `FRAMING_CUE_FRAMES` (`3`) consecutive analysed frames; clear when `> MOVE_CLOSER_CLEAR_PX` (`14.0` px) or no fitted faces (`null`) for `FRAMING_CUE_FRAMES` (`3`) consecutive analysed frames. Skipped frames (`analysed == false`) neither advance nor reset the count.
- Cue precedence order in `ContinuousQuickScanFlow.cueText`: (1) layer turned mid-scan, (2) all 54 stickers verified, (3) "Bring the cube into view.", (4) "Move the cube into the frame.", (5) "Move the cube closer.", (6) mapper's other cues in their existing order. Unavailable card still replaces the cue line; TalkBack announces the cue via the existing polite live region.
- Copy in `core/domain/src/main/resources/content/strings/en.json` only (`"msg.quick-scan.continuous.move-closer": "Move the cube closer."`), and include it in `ContinuousQuickScanFlow.allCueTexts()` so stable cue height measurement covers it.
- AD-9: base camera code (`app/src/camera/kotlin`) never references `dev.cubentia.app.camera.continuous.*`; only primitive numbers/fixed words cross seams. AD-13: no frame is stored, logged, or sent.

**Never:**
- Do not modify `ContinuousFaceletMapper`, `ContinuousScanCue`, `FaceLatticeFitter`, `ContinuousFaceSampler`, or `:core:domain` Kotlin types.
- Do not modify release feature flags in `FeatureFlagLevels.kt`, Guided 6-face Scan, calibration, or Case capture.
- Do not edit `_bmad/`, `.claude/skills/`, `prd.md`, `ARCHITECTURE-SPINE.md`, or `sprint-status.yaml`.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| ROI round-trip (4 rotations + non-zero crop) | `YuvFrame` with non-zero `(left, top, right, bottom)`, rotation in `{0, 90, 180, 270}`, square upright ROI | `roiSubFrame` → `fillYuvInput` → `decodePeaks` → `mapRoiDetection` maps every peak back to full-frame upright coords within `0.5 px` and identical `viewX/viewY` | Invalid/empty ROI returns `null` (full frame) |
| Fallback: nothing tracked | Previous analysed frame had `trackedQuads.isEmpty()` | Next frame reads full upright frame | No error expected |
| Fallback: periodic full frame | Tracked faces present on consecutive frames, `fullFrameInterval = N` | Analysed frames `0, N, 2N, ...` read full frame; intermediate frames read cropped ROI | `N <= 1` always reads full frame |
| Fallback: cropped fewer faces | Last full-frame read fitted `k` faces (`k >= 1`); cropped read fits `< k` faces | Next analysed frame reads full frame instead of ROI | No error expected |
| Skipped frame during ROI | Detector returns `SKIPPED` or sampler throws | ROI tracking state and periodic counter are untouched | Returns `skippedFrame` |
| Small cube cue shows | 3 consecutive analysed frames with scaled spacing `< 12.0` px, in view, normal mapper cue | `cueText` becomes `"Move the cube closer."` on frame 3 (not frames 1–2) | No error expected |
| Small cube deadband | Cue shown, then frames with spacing in `[12.0, 14.0]` px | Cue remains shown (clear count resets to 0) | No error expected |
| Small cube cue clears | Cue shown, then 3 consecutive analysed frames with spacing `> 14.0` px (or `null`) | Mapper cue returns on frame 3 (not frames 1–2) | No error expected |
| Boundary values | Hidden with `spacing == 12.0` px; shown with `spacing == 14.0` px | Neither triggers a state flip | No error expected |
| Cue precedence | Both `framingShown` and `moveCloserShown` true; or twist / complete / bring-into-view active | Twist > AllVerified > BringIntoView > MoveIntoFrame > MoveCloser > other mapper cues | No error expected |
| Foreshortened side face + normal front face | Two fitted faces: one with median 8 px (scaled) and one with median 16 px (scaled) | Frame spacing is `max(8, 16) = 16.0` px; cue does not show | Non-finite points ignored |

</intent-contract>

## Code Map

- `app/src/camera/kotlin/dev/cubentia/app/camera/StickerCenterDetector.kt` -- `StickerCenterDetection` carries `inputScale`, `inputPadLeft`, `inputPadTop`; add `inputOriginX: Int = 0` and `inputOriginY: Int = 0` so model-input peak projection (`modelInputThumbnail`, `ContinuousSessionWriter`) stays exact for cropped reads.
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/StickerCenterModelTransform.kt` -- pure JVM coordinate/letterbox/peak transforms; add `UprightRoi`, `computeRoi(...)`, `roiSubFrame(...)`, `mapRoiDetection(...)`, and `maxFaceMedianSpacingPx(...)` (full-frame 256-px scaled spacing from fitted faces).
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipeline.kt` -- session-scoped pipeline (`processFrame`, `analyse`, `modelInputThumbnail`, `reset`); own ROI selection, full-frame fallback state (`FULL_FRAME_INTERVAL`), peak offset mapping, and per-frame scaled spacing computation (`cubeSpacingPx`).
- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousScanEngine.kt` -- `ContinuousFrame`; add `cubeSpacingPx: Double? = null` (AD-9 primitive).
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanEngineModule.kt` -- `PipelineEngine.processFrame` forwards `result.cubeSpacingPx` into `ContinuousFrame`.
- `app/src/camera/debug/kotlin/dev/cubentia/app/camera/session/ContinuousSessionWriter.kt` -- `frameOf()` projects peaks to model-input pixels via `(peak.x - detection.inputOriginX) * scale + detection.inputPadLeft`.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanFlow.kt` -- holds `MOVE_CLOSER_SHOW_PX`, `MOVE_CLOSER_CLEAR_PX`, `MOVE_CLOSER_KEY`, `moveCloserShown`, `moveCloserRun`, hysteresis in `next()`, cue priority in `cueText`, and `allCueTexts()`.
- `core/domain/src/main/resources/content/strings/en.json` -- Learner copy `"msg.quick-scan.continuous.move-closer": "Move the cube closer."`.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/StickerCenterModelTransformTest.kt` -- add ROI round-trip tests at all 4 rotations with non-zero crop rect and spacing metric tests.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousFullFrameReadTest.kt` -- update multi-frame assertion now that frame 0 reads full frame and subsequent tracked frames read the ROI around the off-screen face.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipelineRoiTest.kt` (new) -- unit tests for all 3 fallback triggers, ROI clamping, skipped-frame preservation, reset, and scaled spacing propagation.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/ContinuousQuickScanFlowTest.kt` -- flow tests for "Move the cube closer." show/clear/deadband/boundary/skipped/priority behavior.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/ContinuousQuickScanLargeFontTest.kt` -- large-font screen test verifying `"Move the cube closer."` displays cleanly without moving the preview or clipping controls.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousStressScenariosTest.kt` -- read-only verification that S1–S7 still reach 54/54 with 0 wrong.

## Tasks & Acceptance

**Execution:**
- `core/domain/src/main/resources/content/strings/en.json` -- add `"msg.quick-scan.continuous.move-closer": "Move the cube closer."` next to `move-into-frame` -- AD-12 Learner copy.
- `app/src/camera/kotlin/dev/cubentia/app/camera/StickerCenterDetector.kt` -- add `inputOriginX: Int = 0` and `inputOriginY: Int = 0` to `StickerCenterDetection` -- keeps model-input peak projection exact when the detector reads a cropped ROI.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousScanEngine.kt` -- add `cubeSpacingPx: Double? = null` to `ContinuousFrame` -- passes full-frame 256-px scaled sticker spacing to the flow without touching `:core:domain`.
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/StickerCenterModelTransform.kt` -- add `UprightRoi`, `ROI_MARGIN_FRACTION = 0.35`, `computeRoi`, `roiSubFrame`, `mapRoiDetection`, and `maxFaceMedianSpacingPx` -- pure JVM-testable ROI geometry and full-frame scaled spacing.
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipeline.kt` -- wire tracked-cube ROI selection and all three full-frame fallbacks (`FULL_FRAME_INTERVAL = 15`, constructor-overridable), map ROI detections back to full-frame upright coordinates, update `modelInputThumbnail` to subtract `inputOriginX`/`inputOriginY` and report the actual ROI resized dimensions, compute `cubeSpacingPx` on `ContinuousPipelineFrame`, and clear ROI state in `reset()` -- core #407 pipeline behavior.
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanEngineModule.kt` -- pass `result.cubeSpacingPx` to `ContinuousFrame` -- wires spacing into the UI flow.
- `app/src/camera/debug/kotlin/dev/cubentia/app/camera/session/ContinuousSessionWriter.kt` -- subtract `detection.inputOriginX` / `detection.inputOriginY` when computing `SessionPeak` coordinates in `frameOf()` -- keeps recorded session peaks aligned with cropped model inputs.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanFlow.kt` -- add `MOVE_CLOSER_SHOW_PX = 12.0`, `MOVE_CLOSER_CLEAR_PX = 14.0`, `MOVE_CLOSER_KEY`, `moveCloserShown`, `moveCloserRun`, Schmitt-trigger + 3-frame hysteresis in `next()`, precedence in `cueText`, and include `MOVE_CLOSER_KEY` in `allCueTexts()` -- camera-side "Move the cube closer." cue.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/StickerCenterModelTransformTest.kt` -- add ROI crop round-trip tests at rotations `0, 90, 180, 270` with a non-zero crop rect asserting `<= 0.5 px` upright accuracy and exact view-fraction parity, plus `computeRoi` clamping and `maxFaceMedianSpacingPx` unit tests -- covers I/O matrix and #407 round-trip AC.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipelineRoiTest.kt` -- add JVM tests covering tracked ROI cropping, all 3 fallback triggers (nothing tracked, every N analysed frames, cropped fewer faces than last full-frame read), skipped-frame preservation, `reset()`, and `cubeSpacingPx` calculation -- covers pipeline fallback and spacing ACs.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousFullFrameReadTest.kt` -- update the multi-frame `handed` assertion so frame 0 reads full frame and subsequent tracked frames read the clamped ROI around the off-screen face while preserving `CROP` as the view region -- aligns existing #415 test with #407 ROI cropping.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/ContinuousQuickScanFlowTest.kt` -- add flow tests for "Move the cube closer." showing on small cubes, staying off at normal distance, deadband `[12, 14]`, boundary values `12.0`/`14.0`, 3-frame hysteresis, skipped frames, and full 6-level cue precedence -- covers flow cue AC.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/ContinuousQuickScanLargeFontTest.kt` -- add large-font screen test verifying `"Move the cube closer."` displays on the cue line (polite live region) without moving the preview or clipping controls at 200% font -- covers large-font screen test AC.

**Acceptance Criteria:**
- Given a `YuvFrame` with a non-zero crop rect at each rotation (`0, 90, 180, 270`), when the detector reads a square tracked-cube ROI letterboxed to 256×256 and maps peaks back, then full-frame upright coordinates match within `0.5 px` and `PreviewView` fractions match full-frame projection.
- Given a continuous Quick Scan session, when faces are tracked on frame `k`, then frame `k+1` crops to the 35%-expanded clamped square ROI, and falls back to the full upright frame when nothing is tracked, every `N` analysed frames, and after any cropped read that fits fewer faces than the last full-frame read.
- Given a small cube (largest per-face median sticker spacing scaled to 256 px `< 12 px`) in view for 3 consecutive analysed frames, when the cue line renders, then it shows `"Move the cube closer."` (including in the 200%-font screen test) and yields to twist, complete, bring-into-view, and move-into-frame cues; at normal distance (`> 14 px`) it does not show (or clears after 3 frames).
- Given the synthetic stress scenarios S1–S7 and the full Gradle verification gate, when `./gradlew spotlessCheck build :app:compileDebugAndroidTestKotlin` runs, then all tests (including S1–S7 at 54/54 with 0 wrong), `checkLearnerText`, lint, Kover, and APK builds pass.

## Spec Change Log

## Review Triage Log

### 2026-11-28 — Review pass
- verdicts: 20 findings — high 0, medium 10, low 9, false 1, maybe-false 0
- findings:
  - `[medium]` `[patch]` (blind) `computeRoi` clips tracked faces when their bounding box exceeds `min(fullUprightWidth, fullUprightHeight)` — patched `StickerCenterModelTransform.computeRoi` to return `null` (falling back to full frame) when `boxW > minSide || boxH > minSide` and updated `StickerCenterModelTransformTest`.
  - `[medium]` `[patch]` (blind) `ContinuousSessionWriter.track()` appends spurious `geometryChanges` and records mismatched crop/upright `SessionGeometry` on ROI frames — patched `ContinuousSessionWriter.track()` to skip updating `SessionGeometry` on cropped ROI detections and verified in `ContinuousSessionWriterTest`.
  - `[medium]` `[patch]` (blind) No full-frame fallback when `rotationDegrees` or full-frame crop/upright dimensions change — patched `ContinuousScanPipeline` to track previous `(rotation, cropLeft, cropTop, fullUprightW, fullUprightH)` (cleared in `reset()`) and fall back to full frame on geometry change; covered in `ContinuousScanPipelineRoiTest`.
  - `[low]` `[patch]` (blind) Periodic full-frame cadence not reset after a fallback full-frame read — replaced `analysedFrames % fullFrameInterval == 0` with `croppedSinceFullFrame` reset to `0` on every full-frame read; covered in `ContinuousScanPipelineRoiTest`.
  - `[low]` `[patch]` (blind) Zero or non-positive sticker spacing can trigger `"Move the cube closer."` — patched `maxFaceMedianSpacingPx` (`bestMedian > 0.0`) and `ContinuousQuickScanFlow.next()` (`spacing > 0.0`); covered in transform and flow tests.
  - `[low]` `[patch]` (blind) Undocumented coordinate-space split on `StickerCenterDetection` after `mapRoiDetection` — added KDoc note on `StickerCenterDetection` explaining that `peaks` are full-frame upright while `uprightWidth`/`uprightHeight` and letterbox fields describe the detector read region.
  - `[low]` `[patch]` (blind) ROI round-trip test did not verify `fillYuvInput` bright-pixel centroid within `0.5 px` or use odd crop origin — hardened `StickerCenterModelTransformTest` to use odd crop origin `(21, 15)` and verify the actual bright-pixel centroid in `fillYuvInput` output and decoded peaks within `0.5 px` across all 4 rotations.
  - `[medium]` `[patch]` (blind) No unit test for `ContinuousSessionWriter` cropped-ROI peak projection — added test in `ContinuousSessionWriterTest` asserting `SessionPeak` projection with non-zero `inputOriginX`/`inputOriginY` and empty `geometryChanges`.
  - `[low]` `[reject]` (blind) Pipeline ROI tests only cover `rotationDegrees = 0` and zero crop origin — all 4 rotations and non-zero crop rect are directly verified in `StickerCenterModelTransformTest`, and 4-rotation pipeline projection is already verified in `ContinuousScanPipelineDebugViewTest`; duplicating in `ContinuousScanPipelineRoiTest` adds test complexity without uncovering new failure modes.
  - `[low]` `[patch]` (blind) Flow tests omit non-finite/non-positive spacing and interrupted show-run reset — added `0.0`, `Double.NaN`, `Double.POSITIVE_INFINITY`, and interrupted show-run assertions in `ContinuousQuickScanFlowTest`.
  - `[low]` `[patch]` (blind) Large-font screen test omits `LiveRegionMode.Polite` assertion and clear-transition preview stability — added `LiveRegionMode.Polite` assertion and `moveCloserShown = false` toggle stability check in `ContinuousQuickScanLargeFontTest`.
  - `[medium]` `[patch]` (edge-case) Stale ROI when `rotationDegrees` or frame crop bounds change between consecutive analysed frames — same root cause as blind #3; patched in `ContinuousScanPipeline` and tested in `ContinuousScanPipelineRoiTest`.
  - `[medium]` `[patch]` (edge-case) Cropped ROI detection reaches `ContinuousSessionWriter.track` with ROI dimensions/scale alongside full-frame crop bounds — same root cause as blind #2; patched in `ContinuousSessionWriter.track` and tested in `ContinuousSessionWriterTest`.
  - `[medium]` `[patch]` (verification-gap) `ContinuousSessionWriter.frameOf()` ROI origin subtraction is unverified — added test in `ContinuousSessionWriterTest` verifying persisted `SessionPeak` coordinates for non-zero `inputOriginX`/`inputOriginY`.
  - `[medium]` `[patch]` (verification-gap) `PipelineEngine.processFrame()` forwarding of `cubeSpacingPx` is unverified — added test in `ContinuousScanEngineModuleTest` verifying `PipelineEngine.processFrame` forwards non-null `cubeSpacingPx` when a face is fitted and `null` otherwise.
  - `[medium]` `[patch]` (verification-gap) `ContinuousSessionWriter.track()` mixes full-frame crop bounds with ROI upright/letterbox dimensions — same root cause as blind #2; patched in `ContinuousSessionWriter.track` and tested in `ContinuousSessionWriterTest`.
  - `[false]` `[reject]` (intent-alignment) Same-frame vs. next-frame fallback on fewer faces — SCP 2026-11-27 section 3.3 explicitly specifies unchanged inference cost; running a second inference on the same frame would double latency, so next-frame fallback is the intended design.
  - `[low]` `[patch]` (intent-alignment) Periodic counter not reset after fallback full-frame read — same root cause as blind #4; patched to `croppedSinceFullFrame` in `ContinuousScanPipeline`.
  - `[medium]` `[patch]` (intent-alignment) `ContinuousSessionWriter.track()` appends `SessionGeometryChange` on ROI frames — same root cause as blind #2; patched in `ContinuousSessionWriter.track`.
  - `[low]` `[patch]` (intent-alignment) `ContinuousScanPipelineRoiTest` only asserted normal-distance `cubeSpacingPx` (`16.0 px`), not small-cube (`< 12.0 px`) — added small-cube (`10.0 px`) assertion in `ContinuousScanPipelineRoiTest`.

## Verification

**Commands:**
- `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk && ./gradlew spotlessCheck build :app:compileDebugAndroidTestKotlin` -- expected: exit 0, all JVM + Robolectric tests pass, S1–S7 pass 54/54 with 0 wrong, `checkLearnerText` passes, debug/release APKs and androidTest Kotlin compile cleanly.

## Auto Run Result

- **Summary:** Implemented GH #407 tracked-cube square ROI cropping (35% margin, clamped, mapped back to full-frame upright coords and preview fractions across all 4 rotations and non-zero crop rects), all three full-frame fallbacks (nothing tracked, every 15 analysed frames with cadence reset on fallback, and fewer faces than last full-frame read, plus geometry-change fallback), and the camera-side `"Move the cube closer."` cue (`< 12 px` show / `> 14 px` clear, 3-frame hysteresis, 6-level cue precedence, `en.json` copy).
- **Files changed:**
  - `core/domain/src/main/resources/content/strings/en.json` — added `"msg.quick-scan.continuous.move-closer": "Move the cube closer."`.
  - `app/src/camera/kotlin/dev/cubentia/app/camera/StickerCenterDetector.kt` — added `inputOriginX`/`inputOriginY` and KDoc clarifying ROI vs full-frame fields on `StickerCenterDetection`.
  - `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousScanEngine.kt` — added `cubeSpacingPx: Double?` to `ContinuousFrame`.
  - `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/StickerCenterModelTransform.kt` — added `ROI_MARGIN_FRACTION = 0.35`, `UprightRoi`, `computeRoi`, `roiSubFrame`, `mapRoiDetection`, and `maxFaceMedianSpacingPx`.
  - `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipeline.kt` — wired ROI selection, `FULL_FRAME_INTERVAL = 15`, all fallbacks, geometry-change fallback, `cubeSpacingPx`, thumbnail peak/dimension alignment, and `reset()`.
  - `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanEngineModule.kt` — forwarded `result.cubeSpacingPx` into `ContinuousFrame`.
  - `app/src/camera/debug/kotlin/dev/cubentia/app/camera/session/ContinuousSessionWriter.kt` — subtracted `inputOriginX`/`inputOriginY` in `frameOf()` and skipped ROI geometry churn in `track()`.
  - `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanFlow.kt` — added `MOVE_CLOSER_SHOW_PX = 12.0`, `MOVE_CLOSER_CLEAR_PX = 14.0`, `MOVE_CLOSER_KEY`, hysteresis in `next()`, 6-level precedence in `cueText`, and `allCueTexts()`.
  - `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/StickerCenterModelTransformTest.kt` — 4-rotation odd-crop ROI round-trip (`<= 0.5 px`), clamping, oversized-box fallback, and `maxFaceMedianSpacingPx` tests.
  - `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipelineRoiTest.kt` — new JVM tests for ROI tracking, all fallbacks, geometry change, skipped frames, reset, and small/normal `cubeSpacingPx`.
  - `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousFullFrameReadTest.kt` — updated multi-frame `handed` expectation for tracked ROI reads preserving viewport crop.
  - `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipelineShortFrameTest.kt` & `ContinuousScanPipelineSkippedFrameTest.kt` — made stub detectors ROI-origin-aware.
  - `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanEngineModuleTest.kt` — verified `PipelineEngine.processFrame` forwards `cubeSpacingPx`.
  - `app/src/testDebug/kotlin/dev/cubentia/app/camera/session/ContinuousSessionWriterTest.kt` — verified ROI `SessionPeak` origin subtraction and no spurious `geometryChanges`.
  - `app/src/testDebug/kotlin/dev/cubentia/app/camera/ContinuousQuickScanFlowTest.kt` — added show/clear/deadband/boundary/non-finite/non-positive/interrupted-run/skipped/precedence tests.
  - `app/src/testDebug/kotlin/dev/cubentia/app/camera/ContinuousQuickScanLargeFontTest.kt` — added 200%-font screen test for `"Move the cube closer."` with polite live-region and preview stability checks.
- **Review findings breakdown:** 20 total (18 patched across 12 distinct root causes: `high 0, medium 5, low 7`; 0 newly deferred; 2 rejected: 1 `false` same-frame fallback contradicts unchanged inference cost, 1 `low` redundant 4-rotation pipeline test already covered by transform + debug-view tests).
- **Follow-up review recommendation:** `false` (patched counts by entry verdict: `high 0, medium 5, low 7`; every patched defect is directly covered by a new passing unit test and verified by the full build gate, leaving no unverified code risk).
- **Verification:** `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk && ./gradlew :app:compileDebugUnitTestKotlin && ./gradlew spotlessCheck build :app:compileDebugAndroidTestKotlin` — **BUILD SUCCESSFUL** (exit 0; all unit/Robolectric tests, S1–S7 stress tests 54/54 with 0 wrong, Kover, lint, `checkLearnerText`, `checkModuleBoundaries`, `checkPrivacyFacts`, release manifest/classpath/denylist checks, debug/release APKs, and androidTest compilation passed).
- **Residual risks:** Physical-device crop-on vs crop-off comparison (side-face coverage and time to 6/6 with `#406` timings) remains deferred to the Story 10.33 matrix / Story 10.34 replay per SCP 2026-11-27.
