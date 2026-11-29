---
title: 'Continuous Quick Scan: residual pipeline omissions (unguarded analyzer exceptions, 0.5 px coordinate drift, center ROI border clipping) (GH #438)'
type: 'bugfix'
created: '2026-11-29'
status: 'done'
baseline_revision: 'd6273c879806d24c90bafac580c4ca3c7e84020c'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: []
deferred: []
---

<intent-contract>

## Intent

**Problem:** Three low-severity residual omissions remain in the continuous Quick Scan pipeline (audit finding B8, GH #438): (1) `CameraXFrameSource.read()` does not guard `image.asFullYuvFrame()` or downstream pipeline exceptions (`FaceLatticeFitter.fit()`, `mapper.processFrame()`, `uprightToViewFraction()`), so a malformed or recycled `ImageProxy` plane crashes the analyzer thread; (2) `StickerCenterModelTransform.decodePeaks` outputs continuous edge-coordinates (pixel `0` center at `0.5`) while `ContinuousFaceSampler.sample` and `sampleRgb` treat `face.quad.corners` as 0-based pixel-index coordinates, introducing a 0.5 px sampling offset across all rotations; (3) `ContinuousFaceSampler.gatherLogoTolerantCenter` samples corner patches from `[0.16..0.84]` of the 32 px warp cell, which clips black plastic sticker borders on a 2–3 px homography offset and depresses center quality.

**Approach:** Add a top-level `Exception` guard around continuous frame reading in `CameraXFrameSource.read()` that counts the failed frame via `ContinuousScanEngine.countFailedFrame()` and closes the analyzer timing interval cleanly; convert continuous upright edge-coordinates to 0-based pixel-index coordinates (`uprightToFrame(...) - 0.5` in `sample`, `(c.x - 0.5, c.y - 0.5)` in `sampleRgb`) in `ContinuousFaceSampler` while keeping `decodePeaks` and `corner-peaks-parity.json` unchanged; tighten the center cell ROI in `ContinuousFaceSampler.summarizeWarp` from `[0.16..0.84]` to `[0.20..0.80]`.

## Boundaries & Constraints

**Always:**
- Keep camera code strictly inside `app/src/camera/` behind `ScanLauncher` (AD-9, AD-13, AD-18) with no `INTERNET` permission, no telemetry/PII, and no changes to `FeatureFlagLevels.kt`.
- Catch `Exception` (not `Throwable`) in `CameraXFrameSource.read()` so fatal JVM `Error`s still propagate, and keep `analyzerStart()`/`analyzerEnd()` balanced without recording stale stage timings from a prior frame.
- Preserve exact `decodePeaks` coordinates (matching `corner-peaks-parity.json`, `uprightToFrame`, and `uprightToViewFraction`) and keep `ContinuousFaceSampler.sample` (rotations 0/90/180/270) and `sampleRgb` mathematically aligned to 0.0 px drift.
- Preserve logo-tolerance on the center cell and all existing parity, short-frame, skipped-frame, and timing tests.

**Never:**
- Do not change `decodePeaks` output convention or break `corner-peaks-parity.json` / `StickerCenterModelTransformTest`.
- Do not expand scope beyond these three items in GH #438.
- Do not push to `origin` or open a PR.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Throwing `ImageProxy` in continuous `read()` | `ImageProxy` whose `planes`/`cropRect`/`imageInfo` throws `IllegalStateException` in `asFullYuvFrame()` | `engine.countFailedFrame()` called once, `engine.analyzerEnd()` called once, no `ScanFrame` delivered, analyzer thread stays alive and processes the next valid frame | `Exception` caught in `CameraXFrameSource.read()`; `Error` propagates |
| Throwing `engine.processFrame()` in continuous `read()` | `engine.processFrame()` throws `RuntimeException` (e.g. from fitter/mapper/projection) | `engine.countFailedFrame()` called once, `engine.analyzerEnd()` called once, analyzer thread stays alive for the next frame | `Exception` caught in `CameraXFrameSource.read()` |
| Prior frame timings on failed conversion | Valid frame N followed by throwing `asFullYuvFrame()` on frame N+1 with timings enabled | `analyzerStart()` clears stage fields so `analyzerEnd()` does not record frame N's `detectorNs`/`fitNs`/`sampleNs`/`mapNs` as frame N+1 | Stage fields reset in `analyzerStart()` |
| Half-pixel alignment across rotations | Upright pixel ramp (e.g. 4 levels/px) and face quad in continuous edge-coordinates `[left, left+size]` across rotations 0°, 90°, 180°, 270° | `sampleRgb` and `sample` at all 4 rotations read the exact geometric center of the quad pixels (within `<= 0.5` levels of the true midpoint, zero 0.5 px shift) | No error expected |
| Stickered black-body center cell with 2–3 px homography offset | 96×96 or 144×144 stickered face with dark plastic borders and a 2–3 px warp-space offset on the fitted quad | Center cell (`idx == 4`) reads the true sticker color and retains high `cellQualities[4]` (no black-border clipping into the `[0.20..0.80]` corner patches) | No error expected |
| Dark center logo with tightened ROI | Stickered white center cell with a centered dark logo | `gatherLogoTolerantCenter` over `[0.20..0.80]` still reads white (`R,G,B > 220`) without glare or logo contamination | No error expected |

</intent-contract>

## Code Map

- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousScanEngine.kt` -- Engine interface; add `fun countFailedFrame() = Unit` (default no-op matching `StickerCenterDetector.countFailedFrame`).
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipeline.kt` -- Pipeline owning `detector` and `timings`; add `fun countFailedFrame() = detector.countFailedFrame()` and reset stage timing fields (`detectorNs..observationCount`) in `analyzerStart()` (lines 126–129).
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanEngineModule.kt` -- `PipelineEngine` adapter; forward `override fun countFailedFrame() = pipeline.countFailedFrame()`.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ScanFrameSource.kt` -- `CameraXFrameSource.read(image)` (lines 404–446); move `continuous?.let` before `image.imageInfo`/`image.cropRect` reads, wrap the continuous body in `try { ... } catch (_: Exception) { engine.countFailedFrame() } finally { engine.analyzerEnd() }`.
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSampler.kt` -- `sample` (lines 45–68) converts continuous upright corners via `StickerCenterModelTransform.uprightToFrame(...)` minus `(0.5, 0.5)`; `sampleRgb` (lines 74–85) subtracts `(0.5, 0.5)` from `face.quad.corners`; `summarizeWarp` (lines 326–331) tightens center ROI from `0.16..0.84` to `0.20..0.80` (and updates comment on line 29).
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/CameraXFrameSourceTest.kt` -- Robolectric JVM tests for `CameraXFrameSource.read()`; add tests for throwing `asFullYuvFrame()` and throwing `processFrame()` counting failed frames, balancing `analyzerEnd()`, and leaving the analyzer alive.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSamplerTest.kt` -- JVM tests for `ContinuousFaceSampler`; add tests for 0.5 px coordinate alignment across all 4 rotations and for stickered black-body center cell with 2–3 px homography offset retaining high center quality.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipelineTimingTest.kt` -- JVM tests for `ContinuousStageTimings`; add test confirming `analyzerStart()` clears prior frame's stage timings if a frame fails before `processFrame()`.

## Tasks & Acceptance

**Execution:**
1. `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousScanEngine.kt` -- Add `fun countFailedFrame() = Unit` with KDoc -- Allows `ScanFrameSource.read()` to count failed frames through the engine port without breaking test fakes.
2. `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipeline.kt` -- Add `fun countFailedFrame() = detector.countFailedFrame()` and reset stage timing accumulators in `analyzerStart()` -- Routes failed-frame counting to `LiteRtStickerCenterDetector` and prevents stale stage timings when conversion fails before `processFrame()`.
3. `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanEngineModule.kt` -- Implement `override fun countFailedFrame() = pipeline.countFailedFrame()` in `PipelineEngine` -- Connects `ContinuousScanEngine` to `ContinuousScanPipeline`.
4. `app/src/camera/kotlin/dev/cubentia/app/camera/ScanFrameSource.kt` -- Guard continuous frame reading in `CameraXFrameSource.read()` with `try / catch (_: Exception) { engine.countFailedFrame() } / finally { engine.analyzerEnd() }`, moving `continuous?.let` ahead of `image.imageInfo`/`image.cropRect` reads -- Prevents malformed/recycled `ImageProxy` or unexpected pipeline exceptions from crashing the analyzer thread.
5. `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSampler.kt` -- Align `sample` and `sampleRgb` to continuous edge-coordinates via `StickerCenterModelTransform.uprightToFrame(...) - (0.5, 0.5)` and `(c.x - 0.5, c.y - 0.5)`, and tighten center ROI in `summarizeWarp` from `[0.16..0.84]` to `[0.20..0.80]` -- Eliminates the 0.5 px coordinate drift and prevents 2–3 px homography offsets from clipping black plastic sticker borders.
6. `app/src/testDebug/kotlin/dev/cubentia/app/camera/CameraXFrameSourceTest.kt`, `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSamplerTest.kt`, `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipelineTimingTest.kt` -- Add unit tests covering all I/O matrix scenarios (throwing `asFullYuvFrame()` / `processFrame()`, stale timing reset, 0.5 px coordinate alignment across all 4 rotations, and stickered black-body center cell with 2–3 px homography offset) -- Proves all three fixes and guards against regressions.

**Acceptance Criteria:**
- Given a continuous Quick Scan session receiving a malformed/recycled `ImageProxy` whose `asFullYuvFrame()` throws `IllegalStateException` (or an engine whose `processFrame()` throws `RuntimeException`), when `CameraXFrameSource.read()` runs on the analyzer executor, then no exception escapes, `engine.countFailedFrame()` and `engine.analyzerEnd()` are each called once, no frame is delivered, and the next valid frame is processed and delivered normally.
- Given a fitted face quad in `decodePeaks`'s continuous edge-coordinate convention, when `ContinuousFaceSampler.sample` (at rotations 0°, 90°, 180°, 270°) and `ContinuousFaceSampler.sampleRgb` sample a pixel-level ramp, then every rotation agrees with `sampleRgb` and with the exact geometric center of the quad pixels with zero 0.5 px shift.
- Given a stickered black-body cube face whose fitted quad has a 2–3 px warp-space homography offset, when `ContinuousFaceSampler.sampleRgb` / `sample` evaluates the center cell, then the center cell reads the true sticker color and retains high quality (`cellQualities[4]` near the unshifted baseline) while centered dark logos remain rejected.

## Spec Change Log

## Review Triage Log

### 2026-11-29 — Review pass
- verdicts: 12 findings — high 0, medium 3, low 8, false 1, maybe-false 0
- findings:
  - `[low]` `[patch]` (blind-hunter) Orphaned `ContinuousSessionWriter` staging slot if `image.imageInfo.timestamp`/`width`/`height` throws after `engine.processFrame()` — Patched in `ScanFrameSource.kt` by reading `info`, `rotation`, `timestamp`, `imageWidth`, and `imageHeight` before `engine.processFrame(...)` and passing those locals to `engine.frameDone(...)`.
  - `[low]` `[reject]` (blind-hunter) Contradictory read + failed accounting when an exception occurs inside or after `processFrame()` — Rejected: `overlays` is pure arithmetic over finite `Quad2D`s and `deliver` is a channel/callback; hoisting `ImageProxy` metadata reads eliminates the realistic post-`processFrame` failure window without adding timing-state complexity.
  - `[false]` `[reject]` (blind-hunter) Silent `catch (_: Exception)` hides unexpected pipeline bugs — Refuted: matches established project convention in `LiteRtStickerCenterDetector.kt:136` (#389) and `ContinuousScanPipeline.kt:200` (#397) and AD-13 privacy policy; `recordFailedFrame()` already logs the running failure count in debug via `ScanDiagnostics.onQuickScanFrameFailed`.
  - `[low]` `[reject]` (blind-hunter) Non-continuous scan paths in `ScanFrameSource.read()` remain unguarded — Rejected: out of scope per GH #438 intent, which specifically scopes the guard to continuous Quick Scan frame reading.
  - `[medium]` `[patch]` (blind-hunter) Missing unit test for `PipelineEngine.countFailedFrame()` delegation — Patched by adding `PipelineEngine forwards countFailedFrame to the detector` in `ContinuousScanEngineModuleTest.kt`.
  - `[low]` `[reject]` (blind-hunter) Missing non-zero crop coverage for `ContinuousFaceSampler.sample()` — Rejected: non-zero crop (`cropL=16, cropT=12`) across all 4 rotations is already tested in `ContinuousFaceSamplerTest.kt:318-388`, and `uprightToFrame` with non-zero crop is tested to `1e-9` across all 4 rotations in `StickerCenterModelTransformTest.kt:221-294`.
  - `[low]` `[reject]` (blind-hunter) Residual `96/95` scale stretch on outer cells from `DST_CORNERS` (`0..95`) — Rejected: pre-existing `pc_spike/mapper.py` warp convention not introduced by this change; ~0.35% scale difference is negligible inside the 48% cell ROI (`[0.26..0.74]`).
  - `[medium]` `[patch]` (blind-hunter) Center-cell logo test does not exercise 3-of-4-corner outlier rejection and omits `-3.0` / mixed-sign offsets — Patched in `ContinuousFaceSamplerTest.kt` by expanding offsets to `(-3.0,-3.0), (-2.5,-2.5), (2.5,2.5), (3.0,3.0), (3.0,-2.5)` and placing the dark logo on the top-left 6×6 corner patch (`[38..44)`) while asserting white RGB and `>= 90%` baseline quality.
  - `[low]` `[reject]` (blind-hunter) Test gaps in `ContinuousScanPipelineTimingTest` (`analyzerMs`) and test-thread invocation in `CameraXFrameSourceTest` — Rejected: cosmetic test polish; `frames=2` and `read=1` already prove frame 1's timing record without stale stage samples, and `CameraXFrameSourceTest` already proves `AssertionError` propagates out of `read()`.
  - `[low]` `[patch]` (edge-case-hunter) `ImageProxy.imageInfo.timestamp`/`width`/`height` read after `engine.processFrame()` — Grouped with blind-hunter finding 1; patched in `ScanFrameSource.kt` by hoisting those reads before `engine.processFrame(...)`.
  - `[low]` `[reject]` (edge-case-hunter) Recycled/malformed `ImageProxy` in non-continuous Guided/Corner branch of `CameraXFrameSource.read()` — Rejected: out of scope per GH #438 intent.
  - `[medium]` `[patch]` (verification-gap) `PipelineEngine.countFailedFrame()` delegation is unverified and would silently fall back to interface no-op — Grouped with blind-hunter finding 5; patched by adding unit test in `ContinuousScanEngineModuleTest.kt`.

## Auto Run Result

- **Summary:** Fixed all three residual continuous Quick Scan pipeline omissions from GH #438 (audit finding B8): (1) guarded continuous frame reading in `CameraXFrameSource.read()` against `Exception` (counting failed frames through `ContinuousScanEngine.countFailedFrame()` → `PipelineEngine` → `ContinuousScanPipeline` → `StickerCenterDetector.countFailedFrame()`, resetting stage timings in `analyzerStart()`, and closing the timing interval cleanly in `finally`); (2) aligned `ContinuousFaceSampler.sample()` and `sampleRgb()` to `decodePeaks`'s continuous edge-coordinate convention (`uprightToFrame(...) - 0.5` and `(c.x - 0.5, c.y - 0.5)`), eliminating the 0.5 px sampling drift across all four rotations while keeping `decodePeaks` and `corner-peaks-parity.json` unchanged; (3) tightened `ContinuousFaceSampler.summarizeWarp`'s center-cell ROI from `[0.16..0.84]` to `[0.20..0.80]` so 2–3 px homography offsets on stickered black-body cubes do not clip plastic borders.
- **Files changed:**
  - `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousScanEngine.kt` — Added default no-op `countFailedFrame()`.
  - `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipeline.kt` — Added `countFailedFrame()` forwarding to `detector` and `resetStageTimings()` called from `analyzerStart()` and `processFrame()`.
  - `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanEngineModule.kt` — Forwarded `PipelineEngine.countFailedFrame()` to `pipeline.countFailedFrame()`.
  - `app/src/camera/kotlin/dev/cubentia/app/camera/ScanFrameSource.kt` — Guarded continuous frame reading in `CameraXFrameSource.read()` with `try / catch (_: Exception) / finally` and hoisted `ImageProxy` metadata reads before `engine.processFrame(...)`.
  - `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSampler.kt` — Converted continuous upright quad corners to 0-based pixel-index coordinates (`uprightToFrame(...) - 0.5` in `sample()`, `(c.x - 0.5, c.y - 0.5)` in `sampleRgb()`) and tightened center-cell ROI from `[0.16..0.84]` to `[0.20..0.80]`.
  - `app/src/testDebug/kotlin/dev/cubentia/app/camera/CameraXFrameSourceTest.kt` — Added tests for throwing `ImageProxy` (`asFullYuvFrame()` / `imageInfo`), throwing `processFrame()`, `Error` propagation, and analyzer thread survival.
  - `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSamplerTest.kt` — Added 0.5 px coordinate alignment test across all 4 rotations and stickered black-body center-cell 2–3 px homography offset + corner-overlapping logo rejection test.
  - `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanEngineModuleTest.kt` — Added test verifying `PipelineEngine.countFailedFrame()` forwards to `detector.countFailedFrame()`.
  - `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipelineTimingTest.kt` — Added test verifying `analyzerStart()` clears prior stage timings when a frame fails before `processFrame()`.
- **Review findings breakdown:** 3 patch groups applied (2 `medium` test gaps, 1 `low` metadata-hoist in `ScanFrameSource.kt`), 0 deferred, 7 rejected (`false`: 1, `low`: 6; each recorded with rationale in `## Review Triage Log`).
- **Follow-up review recommendation:** `false` (patched entries by verdict: high 0, medium 2, low 1; both medium patches are verified unit-test additions and the single code patch is a low-risk local-read hoist, leaving no unverified risk).
- **Verification performed:** `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk && ./gradlew spotlessCheck build` — exited 0 (`BUILD SUCCESSFUL` after all patches, including `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:assembleDebug`, `:app:assembleRelease`, Kover, boundary, manifest, denylist, privacy, and fixture checks).
- **Residual risks:** None within scope; non-continuous Guided/Corner branches of `CameraXFrameSource.read()` remain out of scope of GH #438.

## Design Notes

- **Why `ContinuousFaceSampler` adapts to `decodePeaks` (not vice versa):** `decodePeaks`, `fillYuvInput`, `fillRgbArrayInput`, `uprightToFrame`, `uprightToViewFraction`, `roiSubFrame`, and `corner-peaks-parity.json` all use continuous edge-coordinates where pixel `(ix, iy)` has center `(ix + 0.5, iy + 0.5)`. Converting continuous raw coordinates `(fx, fy) = uprightToFrame(ux, uy, ...)` to 0-based pixel-index coordinates `(fx - 0.5, fy - 0.5)` gives exact alignment for all four rotations (`0°: cropLeft + ux - 0.5`, `90°: cropLeft + uy - 0.5, cropBottom - ux - 0.5`, `180°: cropRight - ux - 0.5, cropBottom - uy - 0.5`, `270°: cropRight - uy - 0.5, cropTop + ux - 0.5`), matching `sampleRgb`'s `(ux - 0.5, uy - 0.5)`.
- **Center ROI `[0.20..0.80]` on 32 px warp cell:** `round(32 * 1.20) = 38`, `round(32 * 1.80) = 58`, giving `20 px` span with four `6×6` corner patches (`[38..44)` and `[52..58)`), leaving a `6 px` margin from each cell edge (clearing a 3–3.5 px black border plus 2.5–3 px homography error) and an `8×8` central gap (`[44..52)`) that still clears a centered logo.

## Verification

**Commands:**
- `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk && ./gradlew spotlessCheck build` -- expected: exits 0 with all unit tests, lint, Kover, boundary, manifest, denylist, and APK builds passing.
