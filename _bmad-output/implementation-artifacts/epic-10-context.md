# Epic 10 Context: Scan my cube

<!-- Compiled from planning artifacts. Edit freely. Regenerate with compile-epic-context if planning docs change. -->

## Goal

A Learner can put their real cube into the app with the camera: scan it face by face (Guided 6-face Scan), correct and calibrate colours, solve straight from the scan, and check physical Moves with a Quick Check. Quick Scan is the faster path and ships as BETA since 0.11.0. The epic was reopened on 2026-12-06 to replace Quick Scan's reader: the continuous mapper, which tracked faces and stitched them across shared edges, finished too few scans on the minimum device, so a free-order face scan (`FreeFaceScan`) takes its place. It reads each face on its own, in any order and rotation, and completes only when exactly one legal cube fits the stickers as read. The debug build switches first; release keeps the current mapper until a device gate and the PO's call. Every camera feature stays behind its flag, keeps a manual fallback, and never produces a guessed state.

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
- Stories 10.24–10.27: dropped (superseded by continuous Quick Scan)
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
- Story 10.38: dropped (continuous Quick Scan work paused 2026-12-01)
- Story 10.39: Free-order face scan reader in `:core:domain`
- Story 10.40: Quick Scan screen runs on the free-order reader (debug build)
- Story 10.41: Device recordings and the PO call for the free-order reader
- Story 10.42: Release uses the free-order reader; the continuous mapper is removed

## Requirements & Constraints

- **Never guess.** No partial or unvalidated Scan Result reaches the Solver or tutor; 54 recognised colours are not valid by themselves. At most 0.1% of stickers may be both misread and marked confident.
- **Free-order Quick Scan.** The Learner shows the sides in any order and rotation, with no fixed pose or drawn guide. The reader never corrects or reopens a sticker and never publishes a partial result. When the stickers as read fit no legal cube, or more than one, it keeps scanning and asks for two sides at once. Colours are named from the scan's own six centres, with or without a saved Color Calibration. Regrips need no recovery, because nothing is tracked.
- **Layer turned mid-scan.** There is no dedicated detection or message. Such a scan must not complete as a wrong cube; after 30 s with six sides seen and no result the app suggests *Reset* or *Scan face by face*.
- **Which build runs which reader.** Since Story 10.42 (2026-12-07) every build uses the free-order reader; the continuous mapper is removed. From 10.40 until then only the debug build used it and release kept the mapper. The amended requirement, architecture and UX texts now describe every build.
- **Device gate (10.41).** At least 10 written-scramble scans per device on the Lenovo TB128XU and Galaxy S24 FE, including near-solved cubes, new lighting, a new cube brand and turned-layer scans. Pass: 0 wrong accepted scans, more scans finished than the current mapper on the same recordings on each device, median time to accept under 15 s. If it fails: one round of PC fixes and a re-record; a second failure keeps the current reader in release and closes 10.42 as not done.
- **Reader performance (10.40).** Decode at most once a second; on the Lenovo the analyser frame rate drops by no more than 10% against the current reader; the decode time is measured and reported (the 100 ms limit on its p95 was dropped by the PO on 2026-12-07).
- **Parity.** The Kotlin reader's decodes must equal the PC spike's on the recorded sessions in the repository and on at least 500 exported simulated scans; no session may accept two different cubes.
- **Quick Scan level.** Stays BETA, in release notes and the store listing too. The GA bar is unchanged: at least 95% of scans valid with at most 3 corrections, in under 15 s. A move to GA would be a normal 10.11 run.
- **Devices.** Lenovo TB128XU (no flash) is the gating minimum, Galaxy S24 FE the mid-range gate. Layouts fit a phone in portrait without scrolling and work at 200% font on 600 dp.
- **Privacy and size.** Frames stay in memory in every build a Learner can install; only the debug session recording saves frames, on the operator's device. `CAMERA` is the only runtime permission; no internet permission; a release with every camera flag OFF declares no runtime permission. Release stays below 30,000,000 B (`:app:checkCameraSize`, `:app:checkReleaseSize`); 16 KB ELF alignment. No ML Kit, Play-services ML or OpenCV; the new reader adds no dependency. The session recorder is absent from release and benchmark builds. Device evidence goes to `docs/evidence/<story>/`; continuous sessions in `Fixtures/continuous/` stay at most 15 MB each, 60 MB total.
- **Acceptance.** Camera stories are accepted on the main app build from the real entry point (Solve tab); a debug-only launcher is never the gate. Learner text comes from `en.json`. `./gradlew spotlessCheck build` passes and Kover stays at or above 80%.

## Technical Decisions

- **Camera isolation.** Only `app/src/camera/` touches pixels or calls the LiteRT `Interpreter`. Main code reaches the camera through optional Hilt bindings; with no binding every scan entry point is hidden. Only neutral sticker-centre coordinates, per-cell colour statistics and quality scalars cross into `:core:domain`.
- **Reader of record.** `FaceLatticeFitter` + `FreeFaceScan` (`recognition/freeface/`, with `FreeFaceAssembler`), pure JVM. It holds no state between frames beyond a bounded window of face reads; groups reads per face by centre and outer stickers in any rotation; names the six colours by order around the scan's own centres (least colourful is white, the rest by hue), never from fixed values or a saved calibration; takes touch votes from two-face frames, only from reads whose rotation is certain; and searches face rotations for cubes that are legal with the stickers exactly as read.
- **Unchanged around it.** The sticker-centre detector (`sticker_centers_v2_int8.tflite`, LiteRT with XNNPACK, off the main thread), the lattice fitter, the sampler, the observation boundary, modules, ports, persisted entities and session events.
- **Output.** `FreeFaceScan` emits a `CubeState` reached through `CubeValidator`, shown in `ScanReview`. It exports no kept faces, so the Guided hand-over and the Editor fallback from Quick Scan start empty. `ScanAssembler` stays the only sample rotator for Guided Scan, the Editor and per-face retake.
- **Build-type switch.** Removed in 10.42 (2026-12-07). From 10.40 until then one named switch in `build-logic`, tested for both build types, selected the reader.
- **Calibration.** `CalibrationRepository` alone owns calibration. The live Quick Scan stops reading the saved calibration; from 10.42 the latest-saved read serves only the calibration screen. Quick Scan's review and retakes still use the torch-less calibration when the scan's own centres are not valid.
- **Session recording.** Debug-only. `frames.jsonl` keeps its format so the frames of old recordings stay readable; each session records which reader ran and what it decoded. Since 10.40 a free-order session has `decodes.jsonl` in place of the mapper's `snapshots.jsonl`; since 10.42 the recorder writes free-order sessions only, and a mapper-era session still decodes as files but nothing reproduces its snapshots any more. Repository copies go through the existing copy tool, which blanks everything outside the previewed region.
- **Removed in 10.42 (2026-12-07).** The continuous mapper and the types only it used, their tests, `Fixtures/continuous/mapper-parity/`, `tools/mapper-parity/`, the `replayContinuousSession`, `reportMapperDeviations` and `generateSyntheticSessions` tasks, the pre-completion *Review and Correct* route, the saved-calibration read of the live scan, the unread-sticker diagnostics, and the unused `msg.quick-scan.continuous.*` strings. `FaceLatticeFitter`, the session format and every recorded session stay.
- **Flags.** `QUICK_SCAN` above OFF composes `app/src/camera/continuous/` and LiteRT; it needs `CAMERA_SCAN` above OFF. The scan flow returns a `ScanOutcome` that only its caller dispatches.

## UX & Interaction Patterns

- **Live display.** The preview outlines the faces read in the current frame. Six face tiles fill in as each side has been read often enough, with "Sides seen: N/6". A tile shows the nine colours as read (`FreeFaceScan.progress.sides`: the count never drops and a tile keeps its place, but its colours are provisional and can change between decodes until the scan completes), with the shared colour-blind glyphs, and makes no claim about where the face sits; the placed net appears only in Scan Review.
- **Cues, one at a time, in this order.** Bring the cube into view; move it into the frame; move it closer (framing cues unchanged and first); "Turn the cube to show every side ({count} of 6 seen)."; "Tilt the cube so two sides show at once." once six sides are seen and no single cube fits; tilt away from the light when most reads of the last second had glare; "Still not sure. Tap Reset, or scan face by face." after 30 s with six sides seen and no cube; all 54 verified. The layer-turn, conflict, keep-turning and tilt-remaining cues are gone.
- **New strings.** `msg.quick-scan.free.turn-all-sides` (placeholder `{count}`), `msg.quick-scan.free.show-two-sides`, `msg.quick-scan.free.all-verified` (all three added in 10.39), `msg.quick-scan.free.still-unsure` (10.40).
- **Controls.** *Review and Correct* before completion is removed. A completed scan opens Scan Review, where *Accept* is the Learner's one confirmation and returns the standard outcome; a solved cube shows the Solve tab's already-solved message. *Reset* clears the scan. *Scan face by face* and *Enter colors instead* stay always visible and start empty: Guided asks for all six faces, the Editor is not seeded.
- **Close and Back.** Leave at once at 0 sides seen; ask "Discard this scan?" at 1 or more.
- **Unchanged.** Torch (only with a flash, off by default, off on hand-over, leave and background), the detector-unavailable card, portrait and landscape layout, 200% font rules, the BETA label. TalkBack announces count milestones, cues, completion and the card's text.

## Cross-Story Dependencies

- **Order.** 10.39 → 10.40 → 10.41 → 10.42. None blocks Story 12.5 or a release tag. Since 10.42 there is one reader, so v1.0.0 ships with the free-order reader.
- **10.39** is device-free and merges the spike branch's reader, adding the progress, cue and reset the screen needs.
- **10.40** needs a main-app pass from the Solve tab on both devices (debug build). It reuses the 10.32 screen, whose layout and 200% font tests must pass unchanged.
- **10.41** needs an operator recording session and the PO's call, recorded in the PRD memlog: switch release, fix and re-record, or stop.
- **10.42** runs only on a "switch" call. It closes, one by one, the open action items of Story 12.18 that concern removed code, and adds a dated note that the amended planning texts now describe every build.
- **10.11** is not needed for this work while `QUICK_SCAN` stays BETA.
- **Reuse.** Scan Review (10.3), solve and Editor fallback (10.15), per-face retake (10.16). The kept-faces hand-over of 10.17 no longer applies from Quick Scan once the free-order reader runs.
- **Other epics.** Case recognition and Placement read the Guided 6-face Scan and are not affected.
