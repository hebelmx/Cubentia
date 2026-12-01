---
title: 'GH #480: compile switch showing the continuous Quick Scan peak points in debug builds'
type: 'feature'
created: '2026-12-01'
status: 'done'
route: 'oneshot'
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** In the PC pipeline, seeing the detector peaks on the picture gave the feeling that the scan was working. On the app, even in test builds, the points appear only after an adb broadcast, so the product owner misses them (2026-12-01: "let's instead set a compile switch to turn on, at least on debug for now, these peak points").

**Approach:** Add a compile-time switch that draws the detector's peak points over the continuous Quick Scan preview for the whole scan: on in debug builds, off in release. It replaces the on-screen switch first asked for in #480. Only the peak points are on by default; the full debug view (fitted lattices, counts line, model-input thumbnail) stays behind the existing adb toggle.

</frozen-after-approval>

## Implementation Notes

- `ScanDiagnostics.QUICK_SCAN_PEAK_POINTS` is the compile switch: `true` in `app/src/debug`, `false` in `app/src/release` (release and benchmark builds).
- `ContinuousScanPipeline` takes `peakPoints` (default: the switch). With the full debug view off it attaches a `ContinuousDebugOverlay` holding only the peaks; a skipped frame attaches nothing. No model-input copy is made.
- `ContinuousDebugOverlay.counts` is now nullable, and the screen draws the counts line only when present.
- Debug-build timings now include building and drawing the peak points. Set the switch to `false` for measurement runs that must match release.
- Tests: new pipeline default and screen pixel tests; the engine and model-input tests follow the new default.
- Verification: `./gradlew spotlessCheck build` passed on 2026-12-01 (app debug unit tests 1,694 with 7 skipped, domain 1,105; no failures; after the outline limit, 1,695 and 1,105, no failures). The first run had one failure in `ContinuousScanPipelineModelInputTest`, which still expected no overlay with the full view off. No device check yet.
- Review: the Blind Hunter layer was skipped (reviewer agents are opt-in for this product owner).
- Product owner, 2026-12-01, after trying it on the Galaxy (many points outside the cube, mostly while turning): "can we instead limit the peak dot detection within the cube zone?" The peak points alone now keep only the peaks inside a drawn face outline, and show none when no outline is drawn. Only the drawing is limited: the detector, fitter and mapper see every peak, and the full debug view still shows them all.
