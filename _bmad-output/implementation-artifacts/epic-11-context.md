# Epic 11 Context: Scan shortcuts: Quick Scan, Placement and Case recognition

<!-- Generated from planning artifacts. Regenerate with compile-epic-context if planning docs change. -->

## Goal

Give Learners camera shortcuts on top of the Epic 10 scan pipeline: Quick Scan reads the whole cube faster, Placement looks at the Learner's cube and suggests which Course Stage to start from, and Case recognition names the last-layer OLL/PLL Case. Each sits behind its own feature flag and can be turned OFF with no dead UI. Case recognition no longer uses its own two-corner capture: it reads a whole cube from the Guided 6-face Scan (or the Manual Cube Editor) and ships in release at GA with no beta label (PO 2026-12-04: "build it, but no beta label").

## Stories

- Story 11.1: Quick Scan from two corners (its capture method was later replaced by continuous Quick Scan)
- Story 11.2: Start the Course from my cube (Placement)
- Story 11.3: Recognize an OLL/PLL Case (two-corner capture superseded by 11.4; that code remains only for the `cornerR8` test build)
- Story 11.4: Recognize case from the Guided 6-face Scan (also Story 10.11 run 2, which raises `CASE_RECOGNITION`)

## Requirements & Constraints

**Case recognition (current rule)**
- Input is an accepted Guided 6-face Scan, with its usual calibration, review and *Accept* steps, or an accepted Manual Cube Editor cube. The whole cube is read, so the first two layers are checked before any Case is named.
- Home frame is white first, yellow last layer; the cube may be held any way. Example: solved with yellow on top, then R U R' U R U2 R', is "OLL 26".
- Name the OLL Case while the last layer is unoriented and the PLL Case once oriented. Also report unsolved first two layers and an already solved last layer. Never pick silently among several fits; say so when none fits.
- Tapping the result opens that Algorithm detail with its Demonstration playing. *Mark as Learning* is offered, never automatic.
- Recognizing never changes a live solve or lesson session, and the accepted cube never reaches it.
- Cancel returns to the Library; *Enter colors instead* and a camera denial open the Manual Cube Editor. An earlier input still being evaluated must never replace the editor.
- Targets: result within 1 s of the accepted cube; at most 1% wrong single-Case names. Neither has been measured on a release build.

**Release (11.4)**
- Release and benchmark: `CASE_RECOGNITION` GA, no beta label on the button. Other features keep their levels and labels (Quick Scan and Placement stay BETA).
- No corner source set or `corner_keypoints.tflite` in release or benchmark; `debug` and `cornerR8` keep them. `CAMERA` stays the only runtime permission, no `INTERNET`, and the release stays below 30,000,000 bytes.
- Done means: `spotlessCheck build`, the `build-logic` tests, `:app:checkPrivacyFacts` and `:app:checkReleaseSize` pass, and an emulator run of a benchmark build shows the unlabelled button opening the Guided Scan.
- Not part of the story, owed before the release that ships it: device check of this entry point on a release build, site privacy page wording check, store listing paste, Data safety re-confirmation, version and tag.
- Removing the retired two-corner code is deferred.

**Placement**
- Evaluate Stage Predicates on an accepted Full cube and suggest the first unmet Stage, with *Choose another Stage*. Accepting unlocks it and marks earlier Stages skipped by placement (never mastered, always revisitable).
- Before the suggestion, show what the scan saw and why. A cube at most 2 Moves from solved gets its own outcome before the predicates; a solve started from a non-white color is credited and the white-first Course explained.
- Re-placement only adds progress: never re-locks or erases completions, Checkpoints, attempts or Algorithm Statuses.
- With `PLACEMENT` OFF, every *Start from my cube* link is absent, including the one on Recognize.

**All features**
- Frames stay in memory, never stored or sent. A manual route is always available. Accept features on the main app build from the real entry point; emulator cameras are never device acceptance evidence.

## Technical Decisions

- **Flags:** the `FeatureFlags` port gives OFF/BETA/GA per build type, set in `build-logic`; features never read `BuildConfig`. `QUICK_SCAN`, `PLACEMENT` and `CASE_RECOGNITION` require `CAMERA_SCAN` above OFF or the build fails. A release level changes only through a Story 10.11 run with a recorded PO decision.
- **Build composition:** any camera flag above OFF composes `app/src/camera/`. The continuous detector source set follows `QUICK_SCAN`. The corner source set is composed only into `debug` and `cornerR8`, and only with `CASE_RECOGNITION` above OFF there, so a GA flag alone must not pull it (or its LiteRT need) into release or benchmark. Build checks for classpath, camera size and composition enforce this.
- **Camera boundary:** main code reaches the camera only through the `ScanLauncher` port (optional binding); only the camera source set touches pixels. With no binding, scan entry points are hidden. The Guided Scan stays pure Kotlin and needs no model.
- **One matcher:** `LastLayerMatcher` in `:core:domain` is the only definition of Case patterns and AUF (canonical frame: last layer opposite the solved first two layers, rotated to U). Reuse it, the existing `RecognizeCase` whole-cube path and the shipped result screens; add no second matcher.
- **Progress writes:** `PlaceFromScan` is the only writer of Placement skips; it appends to the append-only progress log and never resets or downgrades. Placement never calls the Solver.

## UX & Interaction Patterns

- *Recognize case* is in the Library top bar and hidden entirely when OFF. The Guided Scan is used unchanged: prompts, calibration rules (including the Guided Scan's handling of torch-on saved calibrations, which now applies to Recognize), review, discard confirmation.
- Result copy: a unique match reads like "OLL 45 · T-shape". Several: "This could be one of 3 cases" with tiles and *Scan another angle*. No fit: "I couldn't match this to a case. Try another angle or better light." with *Scan another angle* and *Browse the Library*. Unsolved first two layers: "The first two layers aren't solved yet." with *Start from my cube*. Solved: "Your last layer is already solved." with *Back to Library*. *Scan another angle* starts a new scan.
- A BETA feature uses the one shared beta label component; a GA feature shows none. Links to OFF features are removed.
- Placement shows reading, reason, then suggestion, in that order for TalkBack too; all text comes from content strings, with no exclamation marks.

## Cross-Story Dependencies

- 11.4 reuses the Guided 6-face Scan (Epic 10), the matching and result screens from 11.3, and the Algorithm Library (Epic 9). It changes release flag levels, so it also updates Story 10.11 (run 2).
- Recognize's *Start from my cube* link depends on Placement (11.2) being above OFF.
- Placement's "It looks like {case}." uses the same matcher as Recognize.
- 11.1's original two-corner approach was replaced by continuous Quick Scan (Stories 10.30–10.37); corner code left behind serves only test builds.
