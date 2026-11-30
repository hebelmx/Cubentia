# Epic 10 Context: Scan my cube

<!-- Compiled from planning artifacts. Edit freely. Regenerate with compile-epic-context if planning docs change. -->

## Goal

A Learner can put their real cube into the app with the camera. They scan it face by face, correct and calibrate the colours, solve straight from the scan, and check physical Moves with a Quick Check. Quick Scan is the faster path: a continuous facelet scan where the Learner turns the cube in front of the camera and a 6-face net fills in. It replaced the dropped two-corner pipeline. All of this is v1.0 scope and behind flags. Camera code merges to `main` with the release flags OFF, and a feature reaches users only when the PO raises its flag at a release (Story 10.11), based on measured evidence. OFF is a valid level. The first camera release is 0.11.0: Guided Scan (`CAMERA_SCAN`) at GA, `PLACEMENT` at BETA, and `QUICK_SCAN` at BETA only if the PO makes that call from evidence. Every flow keeps a manual fallback and never produces a guessed state.

## Stories

- Story 10.1: Classify stickers and assemble a Scan Result
- Story 10.2: Guided 6-face Scan viewfinder
- Story 10.3: Review and correct a Scan Result
- Story 10.4: Calibrate colors for my cube
- Story 10.5: Scan my cube from the Solve tab
- Story 10.6: Quick Check evidence and Certainty
- Story 10.7: Quick Check in Physical-cube Mode and playback
- Story 10.8: Recognition test matrix and GA/BETA decision
- Story 10.9: Keep camera code out of a release whose camera flags are OFF
- Story 10.10: Live recognition baseline and fixture recorder
- Story 10.11: Raise a camera feature above OFF for a release
- Story 10.12: Fixture recorder a phone operator can finish quickly
- Story 10.13: Choose the recognition approach (OQ-7)
- Story 10.14: Scan each face in any rotation
- Story 10.15: Solve from a scan
- Story 10.16: Retake faces from the scan review
- Story 10.17: Switch from Quick Scan to the Guided Scan and keep the captured faces
- Story 10.18: Quick Scan finds the cube's real edges and corners
- Story 10.19: Quick Scan reads the side faces in good light
- Story 10.20: Record 10.19-pipeline corner fixtures and check the corner model
- Story 10.21: Quick Scan keeps the side faces it reads well
- Story 10.22: Quick Scan captures promptly once the cube is in view
- Story 10.23: A shadow sticker reader runs beside the Kotlin reads
- Stories 10.24–10.27: dropped (replaced by continuous Quick Scan); do not start
- Story 10.28: The fixture recorder checks nine of each colour before it saves a corner group
- Story 10.29: Solution Playback shows the same Quick Check result as Lessons
- Story 10.30: Port continuous facelet lattice fitter and cube mapper to pure JVM
- Story 10.31: Wire LiteRT v2 INT8 sticker-center detector, split `continuous` source set, and retire shadow reader
- Story 10.32: Continuous Quick Scan live viewfinder, growing net, Guided fallback, and Review hand-off
- Story 10.33: Continuous Quick Scan physical-device matrix and PO BETA call
- Story 10.34: Record and replay a continuous Quick Scan session in the developer build's Quick Scan
- Story 10.35: Retire the Quick-Scan-only two-corner recorder paths
- Story 10.36: Record new scrambles on the continuous recorder, analyse them, and improve continuous Quick Scan
- Story 10.37: Continuous Quick Scan detection, lattice fitting, and tracking enhancements
- Story 10.38: Keep Continuous Quick Scan consistent after an early layer turn

## Requirements & Constraints

- **Never guess.** No partial or unvalidated Scan Result reaches the Solver or tutor. Unread or conflicted stickers stay blank. Confidently-wrong rate at most 0.1%, zero silent wrong commits. A layer turned mid-scan is detected and rejected, never stitched in. Stickers that match only the pre-turn or only the post-turn state must never mix in the live net or in any hand-off (Review, Guided, Editor); reopened stickers republish only on fresh evidence.
- **Continuous Quick Scan.** Any starting side, 1–3 faces per frame, no fixed pose or drawn guide. Self-calibrates from the six centres; saved calibration is optional. Works on stickered, stickerless and pastel cubes. Regrip recovery only when orientation is unambiguous.
- **Pipeline change gates.** A recorded failing replay that the change makes pass; full recorded-corpus replay as regression gate; S1–S7 stress scenarios at 54/54 with 0 wrong stickers; no face fits on cube-free frames; deliberate mapper deviations from the PC spike recorded in `Fixtures/continuous/mapper-parity/expected-differences.json` and the `ContinuousFaceletMapper` KDoc. Retraining or replacing `sticker_centers_v2_int8.tflite` needs a separate PO decision. `./gradlew spotlessCheck build` passes.
- **Quick Scan GA bar.** At least 95% of scans reach a valid state with at most 3 corrections (Guided fallback allowed) in under 15 s; otherwise BETA.
- **Latency.** Per-frame pipeline p50 at most 50 ms on Lenovo TB128XU, 20 ms on Galaxy S24 FE; device runs record per-stage timings and analysed frame rate.
- **Devices.** Lenovo Tab M10 Plus 3rd Gen (TB128XU, no flash) is the gating minimum; Galaxy S24 FE the mid-range gate; Galaxy Tab S7 FE compatibility only. Fixture cubes `stla`, `stlb`, `stka`, `stkb`. Layouts fit a phone in portrait without scrolling and work at 200% font on 600 dp.
- **Privacy and size.** Frames stay in memory; never stored, sent or logged by release or benchmark builds (only the debug session recorder saves frames, on the operator's device). `CAMERA` is the only runtime permission; no internet permission. Release below 30,000,000 B (`:app:checkCameraSize`, `:app:checkReleaseSize`, minified 0.11.0-profile build); 16 KB ELF alignment. No ML Kit, Play-services ML or OpenCV.
- **Acceptance.** Camera stories are accepted on the main app build from their real entry point; a debug-only launcher is never the gate. Learner text comes from content strings. Device evidence goes to `docs/evidence/<story>/`.
- **Fixtures.** Held-out groups never used for tuning; a session and its derivatives stay in one partition. Labels pass `StickerTruthCheck` (54 stickers, nine per colour), with an operator reason for any off-count set. Continuous sessions live in `Fixtures/continuous/` (at most 15 MB each, 60 MB total).
- **Releasing a flag (10.11).** Driven by the PO's level decision recorded in the PRD memlog. The release-prep PR moves features into `FeatureFlagLevels.releaseBeta`/`releaseGa`, regenerates `docs/privacy-facts.json` with the camera permission, updates `FeatureFlagLevelsTest`, keeps size below the limit, and is the last PR before the `vX.Y.Z` tag. The site privacy page (`hebelmx/cubentia-site`) is updated first and its `check` passes; `APP_REF` moves only after the release run passes. Play Console Data safety stays "No data collected". Store listing names each raised feature, "(beta)" only for BETA. Each raised feature has a working manual fallback. `CASE_RECOGNITION` stays OFF in 0.11.0.

## Technical Decisions

- **Camera isolation.** Only `app/src/camera/` touches pixels or calls `Interpreter`. Main code reaches the camera through optional Hilt ports (`@BindsOptionalOf`); with no binding, every scan entry point is hidden. Only neutral numbers and fixed words cross into `:core:domain`.
- **Continuous pipeline.** `LiteRtStickerCenterDetector` (`app/src/camera/continuous/`) runs `sticker_centers_v2_int8.tflite` on LiteRT with XNNPACK CPU, off the main thread, 256×256 letterboxed input, 64×64 heatmap. Load, contract or inference failure reports "unavailable" as its own state, never an empty detection. `FaceLatticeFitter` and `ContinuousFaceletMapper` are the pure, deterministic reader of record in `:core:domain` (`recognition.continuous`); `ContinuousScanPipeline` connects detection, fitting, sampling and mapping.
- **Detector framing.** Continuous mode reads the full upright analysis frame, then a square tracked-faces region (35% margin), falling back to the full frame periodically or when tracking weakens. The preview shape does not affect detection. Guided Scan and calibration still read the viewport crop.
- **10.37 rules.** Only peaks of 0.45 or more set lattice scale and seeds; lower peaks (down to 0.25–0.30) are inliers only. Face 1 edges seed faces 2–3. Previous-frame quads may seed the next fit within bounds; a prior fit with fewer than 6 inliers writes no observation. Saved calibration may anchor 3–5 centres until all six are seen. XNNPACK thread count chosen by benchmark.
- **Mapper output.** A completed scan is put in `Orientation.HOME` (WHITE on U, GREEN on F) and goes to `ScanReview`. `ScanAssembler` remains the only code that rotates samples for Guided Scan, Editor and per-face retake.
- **Flags compose the build.** `QUICK_SCAN` above OFF composes `camera/continuous/`; `CASE_RECOGNITION` composes `camera/corner/`; LiteRT ships only when either is above OFF. A release with every camera flag OFF declares no runtime permission.
- **Session recording and replay.** Debug-only package `dev.cubentia.app.camera.session`, absent from release, benchmark, `cornerR8` and `release011` builds (`FixtureWriterPolicy`). Capture never blocks the analyzer. State replay runs in the `:core:domain` evaluation source set; `frames.jsonl` holds only peaks of 0.45 or more.
- **State.** `CalibrationRepository` alone owns calibration (never in session state or a Checkpoint). The scan flow returns a `ScanOutcome` that only the caller dispatches. Lessons and Solution Playback share one Quick Check result component showing the Certainty chip, never a numeric confidence.

## UX & Interaction Patterns

- **Quick Scan screen.** Live preview with outlines on tracked faces, a growing URFDLB net with colour-blind glyphs, "Sides mapped: N/6", and one cue line. Portrait: preview on top at full width, near 4:3 or squarer where controls fit, wider on phones and near-square windows, never tall; cue, count, net, actions below. Landscape: preview left, rest right.
- **Cue priority.** Layer turned > all 54 verified > bring cube into view > move into frame > move closer > the mapper's other cues. Framing cues need 3 frames to show and 3 to clear.
- **Controls.** *Reset* clears the map. *Scan face by face* is always visible and opens Guided Scan for missing faces only (whole confirmed faces kept). *Review and Correct* appears past half the sides and stickers. *Enter colors instead* opens the Editor with confirmed stickers only. At 54/54 Scan Review opens automatically (per-face retake, suspect ranking, Paint mode).
- **Exits.** Guided Scan with captured faces asks "Discard the faces you captured?"; Quick Scan with mapped faces asks "Discard this scan?"; otherwise they leave at once. System Back behaves like *Close*.
- **Detector unavailable.** A card replaces the live scan and offers only *Scan face by face* and *Enter colors instead*; no retry until process restart.
- **Torch, BETA, a11y.** Torch only on devices with a flash, OFF by default, off on hand-over, leave and background. Quick Scan carries the shared BETA badge; GA Guided Scan has none. An OFF flag shows no entry point, string or rationale. TalkBack announces side-count milestones, cues, conflicts, the unavailable card and completion.

## Cross-Story Dependencies

- **Status.** 10.30–10.32, 10.34 and 10.35 done; 10.37 ready for development; 10.33, 10.36, 10.38 and 10.11 in backlog.
- **10.37** follows 10.34 and fixes #431–#437; E4/E11 measurement needs #406 timings and #413 full-resolution clips. It feeds 10.36 and 10.33 and does not hard-block 10.11.
- **10.38** builds on 10.30 and 10.32 and gets device corroboration from 10.36 via 10.34 recordings; the 10.11 gate applies.
- **10.33** follows #406 and the framing fixes #415 then #407. A BETA call there lets 10.11 start before 10.36; otherwise the `QUICK_SCAN` level comes from 10.36 results.
- **10.11** runs once per release raising a camera flag (copied as 10.11-n). It depends on 10.8's recommendation or a recorded PO decision, on 12.3, 12.4, 13.6 and 12.18 (hard), and runs before 12.5, which promotes a `v1.0.0` tag from main with the same levels. Raising `QUICK_SCAN` also needs 10.30–10.33 done with the 10.33 BETA call recorded.
- **Reuse.** Continuous Quick Scan reuses review (10.3), solve and Editor fallback (10.15), per-face retake (10.16) and the Guided hand-over (10.17).
