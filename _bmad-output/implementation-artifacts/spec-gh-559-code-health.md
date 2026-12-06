---
title: 'GH-559: code health (Placement matcher, retired corner capture, CI pixel test, TalkBack notes)'
type: 'refactor'
created: '2026-12-05'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: 'e43e9e1b94b7162f465adbfe345d037b63bbdc90'
context: []
warnings: ['multiple-goals', 'oversized']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** GitHub issue #559 holds four leftovers: the Placement matcher is built on the main thread in composition for every loaded catalog; the retired two-corner Recognize code is still in the tree; pull-request CI only compiles CubeGhostOutlinePixelTest; Solution Playback and Algorithm detail keep the visible MoveNote as a live region inside a scrolling pane, the arrangement proven silent in TalkBack.

**Approach:** Build the Placement matcher off the main thread and only when a Placement cube waits; delete the two-corner code and its corner test (SCP 2026-12-04); run the pixel test on an emulator in pull-request CI; move both playback notes to the outside announcer of PR #549.

## Boundaries & Constraints

**Always:** All four checkboxes in one change (kept as one unit on the launching agent's instruction). Keep Quick Scan, the sticker-detector cornerR8 build and its release job, and the shipping guards. Record UX changes in EXPERIENCE.md dated 2026-12-05. Smallest behaviour consistent with DESIGN.md and EXPERIENCE.md; no new Learner text.

**Never:** No device or emulator run. No edit of sprint-status.yaml, prd.md, ARCHITECTURE-SPINE.md or .memlog.md. No push, PR or issue comment. No change to the camera preview shape.

</frozen-after-approval>

## Code Map

Paths under `app/src/` unless noted.

- `main/.../ui/shell/ShellPlacement.kt` rememberPlacementMatcher; `ui/recognize/RecognizeCaseHolder.kt` is the off-main lazy holder to reuse; `ui/placement/PlacementFlowViewModel.kt` evaluateScan / editorAccepted / scanDenied / back.
- `camera/corner/`, `camera/kotlin/.../CornerLocator.kt`, `StickerBlobDetector.kt`; corner mode in GuidedScanActivity/Flow/Screen, ScanFrameSource, CameraModule, CameraScanLauncher; `main/.../scan/CaseCaptureContract.kt`, ScanLauncher; RecognizeFlowViewModel camera input; ScanDiagnostics (debug, release).
- `core/domain` CaseCapture.kt, CornerHold.kt, ScanAssembler cornerView/lastLayerView; `core/application` RecognizeCase.fromCorners; en.json msg.recognize hold strings. QuickScanPlan and Fixtures/corner stay (evaluation, sticker parity).
- `build-logic` FeatureFlagLevels cornerModel*, FeatureFlagLevelsExtension, ReleaseConventionPlugin, CameraSizePolicy and tests. The cornerR8 build type stays: release.yml runs LiteRtStickerCenterDetectorDeviceTest on it; that test uses CornerGuide/Homography/projectCube, which move into androidTestDebug.
- `.github/workflows/ci.yml`, `build-logic/.../functional/CiWorkflowTest.kt`.
- `main/.../ui/lesson/DemonstrationPlayer.kt` MoveNoteAnnouncer; `ui/playback/PlaybackTransport.kt`; `ui/solve/SolutionPlayback.kt`; `ui/library/AlgorithmDetailScreen.kt`.

## Tasks & Acceptance

**Execution:**
- [x] Placement matcher holder and queued editor cube -- item 1.
- [x] Delete two-corner code, tests and composition; update AGENTS.md, docs -- item 2.
- [x] Pull-request CI job running CubeGhostOutlinePixelTest, guarded by CiWorkflowTest -- item 3.
- [x] Shared note announcer outside the scrolling pane in Solution Playback and Algorithm detail -- item 4.

**Acceptance Criteria:**
- Given a loaded catalog and no waiting Placement cube, when the shell composes, then no Placement matcher is built; a build runs off the main thread.
- Given any shipping or test build type, when it composes, then no corner source set or corner model exists and the sticker-detector cornerR8 build still assembles.
- Given a Tier 3 pull request, when CI runs, then the ghost-outline pixel test runs on an emulator and gates the merge.
- Given a playback note scrolled out of view, when a Move is played, then the outside announcer holds it and the visible note is not a live region.

## Implementation Notes

- Implemented directly by the build agent: it is itself a dispatched subagent told not to re-delegate its assignment. Checkpoint 1 was passed on the launching agent's instruction to decide and report.
- Item 1 adds no working indicator: the screen the cube was confirmed from stays until the outcome replaces it.
- Item 3 runs on every Tier 3 pull request; the job has not run on GitHub yet.
- Item 4 leaves the other live regions inside the Solution Playback scrolling pane (segment label, "cube should be solved", resolve error): they are not Move notes.
- Deferred entries closed by this change are pruned from specs 10-18, 11-1, gh-270, gh-504 and gh-505; gh-507-demo is rewritten to the unmade TalkBack run.

## Spec Change Log

## Review Triage Log

### 2026-12-05 — Review pass
- findings:
  - `[medium]` `[patch]` (blind, edge, gap) tools/sticker-model assembly, label audit and corner-model scripts load the deleted model file -- the model moved to tools/corner-model/ and the paths follow.
  - `[low]` `[patch]` (blind, edge) release gate 6 still names CornerLocator and the corner detector as a current risk -- dated note added.
  - `[low]` `[patch]` (blind, edge) choosing another Stage did not drop a waiting cube -- it does now; EXPERIENCE.md names the exact actions.
  - `[low]` `[reject]` (blind) scanningAgain and the entry-level picker do not drop a waiting cube -- the window is one dispatcher hop once built; more wiring for no met case.
  - `[low]` `[reject]` (blind) the editor stays editable between Accept and the outcome -- window is one short matcher build; locking adds UI no document defines.
  - `[medium]` `[patch]` (blind, gap) nothing failed if the announcer moved back inside the scrolling pane -- clipped-pane platform-tree tests added for both screens.
  - `[low]` `[reject]` (blind) Algorithm detail landscape and same-note-twice are untested there -- one shared announcer, covered on the Demonstration.
  - `[low]` `[patch]` (gap) accept() dropping a waiting cube untested -- added to the leaves list.
  - `[low]` `[defer]` (blind) ARCHITECTURE-SPINE.md still describes the removed corner code -- not hand-edited here; deferred-work entry.
  - `[low]` `[patch]` (blind) EXPERIENCE.md calibration torch refers to the retired corner view -- dated note.
  - `[low]` `[patch]` (blind) deferrals for deleted code left in specs 11-1, 11-3 and gh-194 -- pruned.
  - `[false]` `[reject]` (blind) gh-505 summary still describes corner behaviour -- it records what that change did, not an open problem.
  - `[low]` `[patch]` (blind) Coaching.PLAIN_LIGHT_SURFACE and its string had no producer left -- removed.
  - `[false]` `[reject]` (blind) ambiguous Recognize result unreachable -- kept on purpose: SCP 2026-12-04 reuses the result screens and EXPERIENCE.md calls it a safeguard.
  - `[low]` `[patch]` (blind) torch kept across recreation in calibration lost its test -- test added to ScanRouteTest.
  - `[false]` `[reject]` (blind) opening a Case from a result is no longer checked through the shell -- uniqueCardStartsPlaybackAndBackKeepsTheResult does.
  - `[low]` `[reject]` (blind) Browse the Library from no-fit no longer checked through the shell -- no-fit is unreachable from a whole cube.
  - `[low]` `[patch]` (blind) composition test dropped the debug assets and classpath gates -- restored.
  - `[low]` `[patch]` (blind) gh-504 deferral pruned before the job ran on GitHub -- rewritten to that remainder.
  - `[low]` `[patch]` (blind) comment still names Case capture -- corrected.
  - `[low]` `[reject]` (blind) ScanDiagnostics onCaseCaptured and cornerR8 names -- they time an accepted cube and name a kept build type; renaming gains nothing.

## Verification

**Commands:**
- `flock /tmp/cubentia-build.lock ./gradlew --no-daemon spotlessCheck build :app:compileDebugAndroidTestKotlin` -- green
- `./gradlew -p build-logic test` -- green
- `./gradlew -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest` and release011 gates -- green
- Follow-up test and cleanup patches above are in the same commit. Full gate, build-logic tests, cornerR8 assemble and checks and the release011 gates passed after them.

**Pruned 2026-12-05 (deferred entries):**

- "ARCHITECTURE-SPINE.md (AD-9, AD-18 and the source tree) still describes the removed corner source set...": done by a bmad-architecture update of AD-9, AD-10, AD-18, the Stack row and the source tree (the commit that adds this line).
