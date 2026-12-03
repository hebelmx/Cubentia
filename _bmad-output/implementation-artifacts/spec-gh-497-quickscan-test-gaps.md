---
title: 'GH-497: close the Quick Scan test gaps and edge cases'
type: 'chore'
created: '2026-12-03'
status: 'in-review'
baseline_revision: 'cc634b318c53a2e735a4c0dbb48fd53ec6bdb6d9'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: [oversized, multiple-goals]
deferred: []
---

<intent-contract>

## Intent

**Problem:** GitHub #497 collects Quick Scan test gaps and edge cases deferred from #400, #401, #405 and Stories 10.32 and 10.34: an uncounted layer turn on a partly anchored cube, untested log and net-drawing wiring, route tests that can stall or race, a recording cap seen late, debug file I/O in the shipped core module, and a device replay test that has never run.

**Approach:** Meet each in-scope item with a test, a narrow code fix or recorded emulator evidence under `docs/evidence/`.

## Boundaries & Constraints

**Always:** In scope: issue-401-deferred-partial-anchor-offref-turn (synthetic palette; fix `twistStickerPrototypes` if it fails), issue-405-deferred-engine-log-wiring-untested, epic-10-deferred-10.32-net-drawing-untested, issue-400-deferred-pin-per-poll-camera-sync, issue-400-deferred-schedule-fuzz-not-in-repo (opt-in, test-only), issue-400-deferred-other-route-waits-unpumped, issue-400-deferred-coach-mark-read-race, epic-10-deferred-10.34-cap-stop-tick-lag, epic-10-deferred-10.34-session-io-in-domain-main, epic-10-deferred-10.34-image-replay-never-run, and the JVM part of issue-401-deferred-std-cube-offref-guard-off. Existing S1-S7, finger, pastel, golden and mapper parity tests keep passing with no golden refresh. Emulator only, every adb call with `-s emulator-5580`. Every gradle command uses `--no-daemon`.

**Never:** Not in scope: issue-402-deferred-full-cell-color-freeze, issue-401-deferred-unobserved-offref-pre-anchor, issue-405-deferred-synthetic-colours-retune. No physical device; no `connectedAndroidTest` task (a physical device is attached). No recorded image, video or session data committed to the repository. No production hook for the schedule fuzz. No test removed, ignored or weakened; no raised timeout. No edit to planning artifacts, `sprint-status.yaml`, `_bmad/` or `.claude/skills/`.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| Partial anchor, off-REF turn | anchored on 3-5 centres; off-REF colour seen on stickers of observed faces; turn source face unobserved | twist latches | No error expected |
| Partial anchor, finger | same anchoring, skin over an edge row | no twist | No error expected |
| Off-colour centre | one centre reads off every REF colour (logo, warm light) before anchoring, finger over a row | guard stays on: no twist | No error expected |
| Frame/size cap | writer stops capture before the tick | no further frame is analysed; saved outcome and net come from the last written snapshot | No error expected |

</intent-contract>

## Code Map

- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` -- `twistStickerPrototypes` (~line 1299); the partial-anchor branch returns anchored + observed centres + REF. An off-REF colour never seen as a centre is not a sticker colour there.
- `core/domain/src/test/kotlin/.../continuous/ContinuousFaceletMapperTest.kt` -- direct `QuadObservation` tests for #401 (finger, partly off-palette pre-anchor turn ~line 818); `ContinuousStressScenariosTest.kt` already holds the 20-seed S3-logo and S1+awbDrift finger probes and the `ONE_OFF_REF` partial-anchor test; `SyntheticCubeStream.Palette`.
- `app/src/camera/continuous/kotlin/.../ContinuousScanEngineModule.kt` -- `PipelineEngine.processFrame` calls `ScanDiagnostics.onQuickScanUnread` for an anchored six-face snapshot; `pipeline.mapper` is internal. `ScanDiagnosticsUnreadLineTest` shows the `ShadowLog` pattern (`ScanDiagnostics.resetQuickScanUnread()`). `Fixtures/continuous/synthetic-*` hold observations that can feed the mapper.
- `app/src/camera/kotlin/.../ContinuousQuickScanScreen.kt` -- private `ContinuousNet` (~line 496): fill, `StickerGlyph` under `colorBlindGlyphs`, conflict border `stickerHighlight`; clears semantics, so pixel capture (`@GraphicsMode(NATIVE)`, as in `ContinuousQuickScanScreenTest`).
- `app/src/testDebug/kotlin/dev/cubentia/app/ScanCameraWait.kt` + seven `*RouteTest.kt` -- `awaitScanCamera` syncs per poll; many other `waitUntil` calls do not. `ScanRouteTest.coachMarkStaysPending...` does not wait for the coach-mark read (`vm.coachMarkPending`).
- `app/src/test/kotlin/dev/cubentia/app/ComposeTestTimingGuardTest.kt` -- source-scan guard pattern.
- `app/src/camera/kotlin/.../GuidedScanActivity.kt` -- READ for fuzz: calibration load, then a hop to `GuidedScanViewModel.analyzerExecutor`, coach-mark read on `Dispatchers.IO`. `bindContinuous` (~670) holds the camera-side analysing predicate; `analyze` (~687) runs after the writer's `frameDone`, so a cap frame must still be delivered.
- `app/src/camera/debug/kotlin/.../session/QuickScanSessionController.kt` (`tick`, `sync`, `askOutcome`), `ContinuousSessionWriter.kt` (`frameDone` cap, `write` size cap, `finish`, `lastSnapshot`), `app/src/camera/kotlin/.../QuickScanSessionPort.kt`.
- `core/domain/src/main/kotlin/.../continuous/session/ContinuousSession.kt` -- `File` functions: `ContinuousSessionFormat.isComplete/sessions`, `ContinuousSessionJson.read*`. Users: evaluation source set, core tests, app `testDebug` and `androidTestDebug`. Shared-source-dir pattern: `core/solver/src/benchmarkShared` in `app/build.gradle.kts`.
- `app/src/androidTestDebug/kotlin/.../ContinuousImageReplayDeviceTest.kt` -- reads `/data/local/tmp/cubentia-10-34-sessions`. Recorded sessions with `images/` live outside the repo, read-only: `/mnt/e/Dynamic/IndFun/Cubentia/captures/issue-473/` and `/mnt/e/Dynamic/IndFun/RubikXplorer-recordings/`.

## Tasks & Acceptance

**Execution:**
- [x] `ContinuousFaceletMapperTest.kt` -- synthetic one-off-REF partial-anchor turn test (source face unobserved) plus a finger negative; run it against unchanged production first.
- [x] `ContinuousFaceletMapper.kt` -- if it fails, extend the partial-anchor prototypes in `twistStickerPrototypes` with off-REF colours well supported on stickers of at least two observed faces (not centres only); keep finger rejection -- #401.
- [x] `ContinuousFaceletMapperTest.kt` -- logo-centre and warm-light off-REF centre probes proving the guard stays on, with a positive control recorded.
- [x] `app/src/testDebug/kotlin/.../ScanScheduleFuzz.kt`, `app/build.gradle.kts` -- opt-in `-Pcubentia.scheduleFuzzMs=N` random delays on `Dispatchers.IO` and the scan analyzer executor, through one `setupScan()` used where route tests set up `GuidedScanActivity`; off by default.
- [x] `ScanCameraWait.kt` + route tests -- one synced wait helper; replace bare `waitUntil` in the route tests; wait for the coach-mark read before opening the review.
- [x] `app/src/test/kotlin/dev/cubentia/app/ScanRouteWaitGuardTest.kt` -- source-scan guard: no bare `waitUntil` in `*RouteTest.kt` under testDebug, and the helper keeps `waitForIdle()` inside its poll.
- [x] `app/src/testDebug/kotlin/.../ScanEngineUnreadWiringTest.kt` -- engine to logcat test.
- [x] `app/src/testDebug/kotlin/.../camera/ContinuousQuickScanNetDrawingTest.kt` -- pixel test of fill, glyph and conflict outline.
- [x] `QuickScanSessionPort.kt`, `GuidedScanActivity.kt`, `QuickScanSessionController.kt`, `ContinuousSessionWriter.kt` + tests -- stop analysing the next frames once capture ends; cap-stopped sessions derive outcome and net from the last written snapshot.
- [x] `core/domain/src/sessionFiles/kotlin/...`, `core/domain/build.gradle.kts`, `app/build.gradle.kts`, `ContinuousSession.kt` -- move the `File` readers out of shipped main into a shared dir compiled by the evaluation source set and the app test source sets.
- [x] `docs/evidence/10-34/image-replay-emulator.md` -- run the replay test on emulator-5580 with real recorded sessions; record numbers and pass/fail only.
- [x] `docs/evidence/gh-497/README.md` -- fuzz runs, probes, positive controls.

**Acceptance Criteria:**
- Given the fuzz switch at 60 ms, when the seven scan route test classes run repeatedly, then they pass; without the switch no delay is added.
- Given `:core:domain` main sources, when scanned, then they hold no `java.io.File` session reader.
- Given `./gradlew --no-daemon spotlessCheck build` and `-p build-logic test`, when run, then they pass.

## Spec Change Log

## Review Triage Log

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL
- `./gradlew --no-daemon :app:testDebugUnitTest --tests '*RouteTest' -Pcubentia.scheduleFuzzMs=60` -- expected: all pass

## Run Result

2026-12-03: all tasks done. Fuzz, positive controls and gates: `docs/evidence/gh-497/README.md`. Image replay on the emulator
ran and fails as written on 27 of 35 recorded sessions: `docs/evidence/10-34/image-replay-emulator.md`.
