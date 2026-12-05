---
title: 'GH-497: close the Quick Scan test gaps and edge cases'
type: 'chore'
created: '2026-12-03'
status: 'done'
baseline_revision: 'cc634b318c53a2e735a4c0dbb48fd53ec6bdb6d9'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: [oversized, multiple-goals]
deferred:
  - summary: >-
      The image replay test fails as written on 27 of 35 recorded sessions.
    evidence: |-
      docs/evidence/10-34/image-replay-emulator.md: colour classes flip on about 1e-14 px peak noise in FaceLatticeFitter input (30 frames), one replayed peak lies in letterbox padding, and sessions recorded before 08d95086 cannot match the current decoder peak counts.
    location: >-
      app/src/androidTestDebug/kotlin/dev/cubentia/app/camera/ContinuousImageReplayDeviceTest.kt
    severity: medium
  - summary: >-
      A session writer failure leaves the saved outcome and net judged by the engine export, which may be ahead of the written frames.
    evidence: |-
      ContinuousSessionWriter.fail() stops with OPERATOR, so finish() does not treat it like a cap; pre-existing behaviour.
    location: >-
      app/src/camera/debug/kotlin/dev/cubentia/app/camera/session/ContinuousSessionWriter.kt
    severity: low
  - summary: >-
      On a cube anchored on 3-5 centres, a real turn bringing an off-reference colour from an unobserved face is not counted when structural evidence is inconclusive; open for a product-owner decision.
    evidence: |-
      A synthetic turn test confirmed the miss. The colour fallback that fixed it was removed after the acceptance review for its false-twist risk from a holding hand; see docs/evidence/gh-497/README.md.
    location: >-
      core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt
    severity: medium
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

- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` (unchanged by this branch) -- `twistStickerPrototypes` (~line 1299); the partial-anchor branch returns anchored + observed centres + REF. An off-REF colour never seen as a centre is not a sticker colour there.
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
- [x] `ContinuousFaceletMapperTest.kt` -- synthetic one-off-REF partial-anchor turn test (source face unobserved) plus a finger negative; run it against unchanged production first. (It failed there; only the negatives are kept.)
- [ ] `ContinuousFaceletMapper.kt` -- NOT DONE, reverted (see Spec Change Log): if it fails, extend the partial-anchor prototypes in `twistStickerPrototypes` with off-REF colours well supported on stickers of at least two observed faces (not centres only); keep finger rejection -- #401.
- [x] `ContinuousFaceletMapperTest.kt` -- logo-centre and warm-light off-REF centre probes proving the guard stays on, with a positive control recorded.
- [x] `app/src/testDebug/kotlin/.../ScanScheduleFuzz.kt`, `app/build.gradle.kts` -- opt-in `-Pcubentia.scheduleFuzzMs=N` random delays on `Dispatchers.IO` and the scan analyzer executor, through one `setupScan()` used where route tests set up `GuidedScanActivity`; off by default.
- [x] `ScanCameraWait.kt` + route tests -- one synced wait helper; replace bare `waitUntil` in the route tests; wait for the coach-mark read before opening the review.
- [x] `app/src/test/kotlin/dev/cubentia/app/ScanRouteWaitGuardTest.kt` -- source-scan guard: no bare `waitUntil` in `*RouteTest.kt` under testDebug, and the helper keeps `waitForIdle()` inside its poll.
- [x] `app/src/testDebug/kotlin/.../ScanEngineUnreadWiringTest.kt` -- engine to logcat test.
- [x] `app/src/testDebug/kotlin/.../camera/ContinuousQuickScanNetDrawingTest.kt` -- pixel test of fill, glyph and conflict outline.
- [x] `QuickScanSessionPort.kt`, `GuidedScanActivity.kt`, `QuickScanSessionController.kt`, `ContinuousSessionWriter.kt` + tests -- stop analysing the next frames once capture ends; cap-stopped sessions derive outcome and net from the last written snapshot.
- [x] `core/domain/src/sessionFiles/kotlin/...`, `core/domain/build.gradle.kts`, `app/build.gradle.kts`, `ContinuousSession.kt` -- move the `File` readers out of shipped main into a shared dir compiled by the evaluation source set and the app test source sets.
- [ ] `docs/evidence/10-34/image-replay-emulator.md` (run and recorded; the test fails, item open) -- run the replay test on emulator-5580 with real recorded sessions; record numbers and pass/fail only.
- [x] `docs/evidence/gh-497/README.md` -- fuzz runs, probes, positive controls.

**Acceptance Criteria:**
- Given the fuzz switch at 60 ms, when the seven scan route test classes run repeatedly, then they pass; without the switch no delay is added.
- Given `:core:domain` main sources, when scanned, then they hold no `java.io.File` session reader.
- Given `./gradlew --no-daemon spotlessCheck build` and `-p build-logic test`, when run, then they pass.

## Spec Change Log

- 2026-12-03, acceptance review: the partial-anchor colour fallback was removed and `ContinuousFaceletMapper.kt` restored to
  `origin/main`, because it could latch a false twist from a holding hand in release Quick Scan (BETA) and no device check
  exists. The matrix row "Partial anchor, off-REF turn" is therefore not met; the item is open for a product-owner decision.
  The turn test was dropped; the negatives and centre probes stay. The image replay item is also open.

## Review Triage Log

Patches below that concern the two-face colour rule were later removed with that rule (see Spec Change Log).

### 2026-12-03 — Review pass
- verdicts: 33 findings — high 0, medium 9, low 22, false 2, maybe-false 0
- findings:
  - `[low]` `[patch]` (blind) A Recording to Stopped transition can let the camera analyse one more frame — sync() cleared the capture before publishing the hold and the predicate read the hold first; both orders swapped.
  - `[low]` `[patch]` (blind) An operator stop followed by a size cap while draining shows the engine outcome on the sheet — write() overwrites the stop reason with SIZE_CAP; askOutcome now waits for the drain for every stop reason.
  - `[low]` `[reject]` (blind) A size cap can leave the live hand-off ahead of the saved session — only when the size cap rejects the very completing frame; the saved record following the written data is what the action item asks, and reconciling the hand-off needs new behaviour.
  - `[low]` `[defer]` (blind) A write failure leaves the saved outcome judged by an engine ahead of the data — pre-existing: fail() stops with OPERATOR and finish() uses the export, as before this change; the session is marked WRITE_FAILED.
  - `[medium]` `[patch]` (blind) The two-face colour rule admits a finger or hand spanning two faces — reproduced with two fingertips; a cluster now needs at least 3 stickers across 2 faces; skin on 3+ stickers still latches (deferred item added).
  - `[low]` `[defer]` (blind) An off-REF colour seen on only one face is still missed and unrecorded; fixture docs describe the old rule — the miss predates this change (recorded as deferred); the I401 catalogue summary names a sticker prototype generically and stays true.
  - `[medium]` `[patch]` (blind) The written-snapshot outcome and net are barely tested — size-cap test with a coloured written net and a rejected Complete frame, plus one-argument derive tests.
  - `[low]` `[reject]` (blind) The route-test guards leave bypasses (other file names, direct buildActivity, no File-reader guard) — no current offender except one deliberate staged-lifecycle test; wider source scans add machinery for unlikely cases.
  - `[low]` `[patch]` (blind) Fuzz runs: a mistyped value silently disables the fuzz; no seed; spec command lacks --rerun — a non-integer value now fails; seed rejected (thread schedules do not replay from a seed); the spec-text part rejected as an edit to this spec.
  - `[low]` `[patch]` (blind) The gh-497 evidence claims more than it shows — opening sentence limited to the listed controls; final-code fuzz runs recorded.
  - `[medium]` `[defer]` (blind) The failing image replay has no tracked follow-up — the replay test, decoder history and fitter are unchanged by this story; deferred item added.
  - `[low]` `[patch]` (blind) The image replay evidence is hard to re-check — build commit stated; the uncommitted logging variant and pass-only summary line are disclosed or minor and were not changed.
  - `[low]` `[reject]` (blind) The net drawing test samples one colour and one border edge — the item asks the drawing to be pinned; presence of fill, glyph and outline is tested, stronger glyph matching is more than a direct correction.
  - `[medium]` `[patch]` (edge) Skin on stickers of two faces becomes a sticker prototype — same fix as the blind two-face row.
  - `[low]` `[patch]` (edge) A queued frame trips the size cap after the outcome was asked — same fix as the blind operator-stop row.
  - `[low]` `[defer]` (edge) A write failure can record COMPLETE from the engine export — same deferred item as the blind write-failure row.
  - `[false]` `[reject]` (edge) A dead writer thread leaves the cap outcome unresolved — write() never throws and the loop releases in a finally; the thread ends only by the test kill() or an Error, which as an uncaught exception ends the app process.
  - `[low]` `[patch]` (edge) A non-numeric or negative fuzz value passes unfuzzed — now fails with a message.
  - `[low]` `[reject]` (edge) One route test builds GuidedScanActivity directly, outside setupScan — aRecreationBeforeTheCalibrationHasLoaded drives the lifecycle in stages and pins its own analyzer schedule with a latch.
  - `[medium]` `[patch]` (gap) The drain wait before a cap outcome is never exercised — latched writer-thread test added.
  - `[medium]` `[patch]` (gap) Nothing separates the last written from the last staged snapshot on a cap, or checks a partial net — size-cap test added.
  - `[low]` `[patch]` (gap) One-argument SessionOutcome.derive is only checked for partial and complete — null, untracked and twist cases added.
  - `[medium]` `[patch]` (gap) The two-face requirement is not pinned — one-face skin negative added; it fails with the filter removed.
  - `[medium]` `[patch]` (gap other) Skin on two faces qualifies as a sticker prototype — same fix as the blind two-face row.
  - `[low]` `[patch]` (gap other) A size cap can override an operator stop after the outcome was asked — same fix as the blind operator-stop row.
  - `[low]` `[defer]` (intent) The partial-anchor fix covers only colours seen on two faces — same deferred item as the one-face miss.
  - `[low]` `[patch]` (intent) The std-cube probes use a single warm centre and the evidence does not say the physical check stays open — both stated in the evidence.
  - `[low]` `[patch]` (intent) The old waits were not fuzzed before being replaced — baseline route tests re-run under the fuzz, 3 runs, nothing reproduced; recorded.
  - `[low]` `[patch]` (intent) The fuzz mechanism differs, one test bypasses it, one fuzz run on final code — final-code runs recorded; mechanism is test-only by intent; bypass as in the edge row.
  - `[low]` `[reject]` (intent) The wait guard does not require setupScan — coverage of future tests by an opt-in fuzz does not justify another source scan.
  - `[low]` `[reject]` (intent) The camera hold is tested through the fake frame source and the written derivation covers caps only — the predicate is the changed code and is what the fake exercises; write failure is deferred separately.
  - `[false]` `[reject]` (intent) Session readers went to a third directory with no test pinning it — the readers are compiled by the evaluation source set, one of the two placements the action names, and no File reader remains in main recognition.
  - `[medium]` `[defer]` (intent) The image replay is run but not shown to pass in general — same deferred item as the blind replay row.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL
- `./gradlew --no-daemon :app:testDebugUnitTest --tests '*RouteTest' -Pcubentia.scheduleFuzzMs=60` -- expected: all pass

## Run Result

2026-12-03: two items stay open (partial-anchor off-REF turn; image replay, which fails on 27 of 35 recorded sessions). The
others are met. Records: `docs/evidence/gh-497/README.md`, `docs/evidence/10-34/image-replay-emulator.md`.

Update 2026-12-05: the image replay is resolved (`docs/evidence/10-34/image-replay-emulator.md`); the partial-anchor
off-REF turn was closed as not planned by the product owner on 2026-12-03, and the 402, 401 (two) and 405 synthetic
items on 2026-12-05 (GH #497 comments).

## Auto Run Result

**Summary.** Nine in-scope items of GH #497 are met by code, tests or recorded evidence (for the std-cube guard, its JVM
part). `issue-401-deferred-partial-anchor-offref-turn` and `epic-10-deferred-10.34-image-replay-never-run` stay open.

**Files changed.**
- `ContinuousFaceletMapperTest.kt` -- partial-anchor finger and skin negatives, off-colour centre probes.
- `QuickScanSessionPort.kt`, `GuidedScanActivity.kt`, `QuickScanSessionController.kt`, `ContinuousSessionWriter.kt` -- camera holds once capture ends; cap-stopped sessions are judged by written data.
- `ContinuousSession.kt`, `core/domain/src/sessionFiles`, both `build.gradle.kts` -- session file readers out of the shipped jar.
- `ScanScheduleFuzz.kt`, `ScanCameraWait.kt`, seven route test classes, `ScanRouteWaitGuardTest.kt` -- synced waits and opt-in schedule fuzz.
- `ScanEngineUnreadWiringTest.kt`, `ContinuousQuickScanNetDrawingTest.kt`, session and replay tests -- missing coverage.
- `ContinuousImageReplayDeviceTest.kt` -- summary log line only.
- `docs/evidence/gh-497/README.md`, `docs/evidence/10-34/image-replay-emulator.md` -- evidence.

**Review.** One review pass, 33 findings (see the Review Triage Log), then an acceptance review that removed the
partial-anchor colour fallback. Deferred and open items: see frontmatter.

**Follow-up review recommendation: false.** The unverified colour rule is no longer in the change.

**Verification.** After the removal: `:core:domain:test`, the app tests and `spotlessCheck` via
`./gradlew --no-daemon spotlessCheck build`; counts in `docs/evidence/gh-497/README.md`.

**Residual risks.** The open and deferred items; the physical confirmation of `issue-401-deferred-std-cube-offref-guard-off`
stays open; the schedule fuzz does not run in CI; no stall was reproduced for the old route waits.
