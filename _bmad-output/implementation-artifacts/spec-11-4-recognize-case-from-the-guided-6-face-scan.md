---
title: 'Story 11.4: Recognize case from the Guided 6-face Scan (Story 10.11 run 2)'
type: 'feature'
created: '2026-12-04'
status: 'done'
review_loop_iteration: 0
baseline_revision: 'c4ec0a236180f1fc1a448f6d059c0b9818ad7fd9'
followup_review_recommended: false
context:
  - '{project-root}/AGENTS.md'
  - '{project-root}/_bmad-output/implementation-artifacts/epic-11-context.md'
  - '{project-root}/_bmad-output/planning-artifacts/sprint-change-proposal-2026-12-04-recognize-case-grid-scan.md'
warnings: ['oversized']
deferred: []
---

<intent-contract>

## Intent

**Problem:** *Recognize case* ships OFF because it depends on a two-corner capture and a corner model. PO decision 2026-12-04, told the plan: "build it, but no beta label".

**Approach:** Library -> *Recognize case* starts the existing Guided 6-face Scan; the accepted cube goes to the existing `RecognizeCase.fromCube` and result screens. `CASE_RECOGNITION` becomes GA in release and benchmark, and the corner source set and corner model are no longer composed into them.

## Boundaries & Constraints

**Always:** One matcher (`LastLayerMatcher`). Home frame white on U, so the last layer is yellow; any holding the Guided Scan accepts. `CASE_RECOGNITION` still requires `CAMERA_SCAN` above OFF. No beta label or note on *Recognize case*. Recognizing never writes the Learner's solve or lesson session. `CAMERA` stays the only runtime permission, no `INTERNET`, release below 30,000,000 bytes. Any new Learner text goes in `en.json`. `cornerR8` and `debug` keep composing the corner code.

**Never:** Delete the corner code (deferred). Weaken, skip or retune a gate or threshold. Change other features' levels or labels. Hand-edit `.memlog.md`, `_bmad/` or `.claude/skills/`. Claim device verification. Push, open PRs, touch GitHub or any physical device; adb and connected tasks only against emulator-5570. Run Gradle only with `--no-daemon` (env `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64`, `ANDROID_HOME=$HOME/Android/Sdk`) and never `./gradlew --stop`. Edit only inside `/mnt/e/Dynamic/IndFun/Cubentia-recognize-grid`; do not commit.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| OLL | solved, yellow on top, then R U R' U R U2 R', accepted as home-frame facelets | "OLL 26" (never 27); tap opens its detail, Demonstration playing | - |
| PLL | every primary PLL Case, any holding | that PLL Case | - |
| All Cases | every primary Case state | that Case, unique | - |
| Solved | solved cube, or solved up to a U turn | "Your last layer is already solved." | - |
| Not at LL | first two layers unsolved | "The first two layers aren't solved yet." | - |
| Cancel | scan closed | Library | - |
| Fallback / denial | *Enter colors instead*, camera denied | Manual Cube Editor | an input still waiting for the matcher is dropped, so a late result never replaces the editor |
| Live session | solve playback or lesson session exists | session state unchanged after a recognition | - |

</intent-contract>

## Code Map

- `app/src/main/kotlin/dev/cubentia/app/MainActivity.kt` -- `guidedScanAction(onDenied, quick, seedsEditor, onOutcome)` builds a `ScanFlowContract` launcher (CAMERA_SCAN gate, double-tap guard); `onRecognize` currently uses `CaseCaptureContract`. Use `guidedScanAction` behind `CASE_RECOGNITION`, `seedsEditor=false`, delivering to `recognizeFlow` only (never `solveFlow` or `sessionHost`).
- `app/src/main/kotlin/dev/cubentia/app/ui/recognize/RecognizeFlowViewModel.kt` -- `editorAccepted(state)` queues `Input.Manual` evaluated by `fromCube`; add `onScanOutcome(ScanOutcome)` (Accepted/Cancelled/FellBackToEditor), record `ScanDiagnostics.onRecognizeRun` as the corner path does; `edit()` must drop a pending input. Keep `onCapture` (retained corner path).
- `app/src/debug|release/kotlin/dev/cubentia/app/ScanDiagnostics.kt` -- `onCaseCaptured`/`onRecognizeRun(result, captures, captureOutcome)`.
- `app/src/main/kotlin/dev/cubentia/app/ui/shell/ShellRecognize.kt`, `AppShell.kt`, `ui/recognize/RecognizeScreen.kt` -- `onRecognize: ((Int) -> Unit)?` is a corner count; make it `(() -> Unit)?`. Result UI stays. `recognizeBeta = flags.showsBeta(CASE_RECOGNITION)` is false at GA.
- `core/application/.../usecase/RecognizeCase.kt` -- `fromCube` already complete; read-only.
- `build-logic/.../policy/FeatureFlagLevels.kt` -- add CASE_RECOGNITION to `releaseGa`; `isCornerModelEnabled`/`isLiteRtEnabled` become build-type aware (`debug`, `cornerR8`, and the flag above OFF). `FeatureFlagLevelsExtension.kt`, `ReleaseConventionPlugin.kt`, `QualityConventionPlugin.kt`, `CameraSizePolicy.kt` KDoc are the callers.
- Tests: `FeatureFlagLevelsTest`, `CameraCompositionFunctionalTest` ("real 0_11_0 release" level string; "CASE_RECOGNITION alone ships corner_keypoints" must invert for release), `CheckMergedManifestFunctionalTest`, `app/src/test/.../BuildConfigFeatureFlagsTest`, `AppShellRecognizeTest`, `AppShellAlgorithmPracticeTest`, `NarrowPortraitWordBreakTest`, `RecognizeFlowViewModelTest`, `app/src/testDebug/.../CaseRecognitionRouteTest` (Library route now starts the Guided Scan; activity-level corner tests stay), `SolveFromScanRouteTest` (pattern for a full Guided Scan route), `core/application/.../RecognizeCaseTest`.

## Tasks & Acceptance

**Execution:**
- `core/application/src/test/.../RecognizeCaseTest.kt` -- whole-cube naming for OLL (including the OLL 26 sequence), PLL, solved, not at last layer, in scan form (home-frame facelets through `CubeValidator`).
- `RecognizeFlowViewModel.kt` + test -- scan outcomes, dropped pending input.
- `MainActivity.kt`, `ShellRecognize.kt`, `AppShell.kt`, `RecognizeScreen.kt` -- wire the Guided Scan.
- `app/src/testDebug/.../CaseRecognitionRouteTest.kt` -- Library opens the Guided Scan (no case-capture extra), accepted result names the Case, session unchanged.
- `AppShellRecognizeTest.kt` and other app tests -- new callback type; GA shows no beta label.
- `build-logic` policy and tests -- levels and corner composition.
- `app/src/test/.../BuildConfigFeatureFlagsTest.kt` -- release expectation.

**Acceptance Criteria:**
- Given release or benchmark levels, when the Library opens, then *Recognize case* shows with no beta label and opens the Guided 6-face Scan.
- Given release or benchmark, when composed, then no `corner_keypoints.tflite` or corner source set is included and the privacy facts are unchanged.
- Given `cornerR8`, when assembled with its androidTest APK, then it still builds with both models.

## Spec Change Log

## Review Triage Log

### 2026-12-04 — Review pass
- verdicts: 26 findings — high 0, medium 0, low 19, false 7, maybe-false 0
- findings:
  - `[low]` `[reject]` (blind) No-fit and ambiguous copy still says "another angle" — a whole accepted cube names one Case, so these screens are a safeguard not met in everyday use; new copy adds strings.
  - `[false]` `[reject]` (blind) Closing the working screen leaves a stale start time that gives a false elapsedMs — onRecognizeRun passes the start to elapsed only when result is non-null, and the next accepted scan resets it.
  - `[low]` `[patch]` (blind) Working screen has no UI or accessibility test — added a RecognizeScreen test (text, polite live region, Close). Spoken TalkBack announcement stays unchecked on a device.
  - `[low]` `[reject]` (blind) Corner classes not asserted absent from release — kotlin and assets are added by the same condition the asset test covers; release and benchmark R8 mappings were checked by hand and name no corner class.
  - `[low]` `[reject]` (blind) Release unit tests missing from the Verification list — fix edits this spec; they were run anyway (Auto Run Result).
  - `[low]` `[reject]` (blind) Live-session test covers a lesson, not solve playback — both live in SessionHost, and the outcome is wired to recognizeFlow only.
  - `[low]` `[reject]` (blind) No end-to-end rescan or recreation test — rescan is a safeguard path, and recreation uses the same activity-result registration as the other scans.
  - `[low]` `[reject]` (blind) Recompiled epic-11 context drops older detail — it is a generated cache; its sources keep the detail and it is recompiled when they change.
  - `[low]` `[patch]` (blind) Sprint tracking inconsistent — 11-4 and epic-11 set to done; the #505 item stays open, rewritten to what remains.
  - `[low]` `[patch]` (blind) CornerDetectorModule KDoc wrong — corrected.
  - `[low]` `[reject]` (blind) cornerR8 name repeated and two-input rule — covered by the cornerR8 composition tests; restructuring adds surface.
  - `[low]` `[reject]` (blind) debug binds the corner detector while release does not — release already lacked it before this change, and Recognize no longer uses corner mode; the release-build device check is an open action item.
  - `[low]` `[reject]` (blind) *Enter colors instead* discards faces already read — existing contract: only a Solve-tab scan seeds its editor (GH #321).
  - `[low]` `[patch]` (verification-gap) Cancel and editor-fallback diagnostic records unverified on the live path — test added in ScanDiagnosticsRunLineTest.
  - `[low]` `[patch]` (verification-gap) Working screen never rendered — same test as the blind row.
  - `[low]` `[patch]` (verification-gap, other) CornerDetectorModule KDoc — same fix as the blind row.
  - `[low]` `[reject]` (intent) UI not driven by a test on a release variant — proven by the emulator run of the benchmark APK (Auto Run Result).
  - `[low]` `[reject]` (intent) PLL and holdings proven at matcher level only — the scan returns the same home-frame facelets the test builds.
  - `[low]` `[reject]` (intent) Unsolved and solved results asserted as types for a scanned cube — their screen branches are unchanged and already tested.
  - `[false]` `[reject]` (intent) Live solve session not exercised, so unchanged is unproven — MainActivity passes the outcome to recognizeFlow alone; no call reaches solveFlow or SessionHost.
  - `[false]` `[reject]` (intent) A cancel from *Scan another angle* keeps the result instead of the Library — that is the existing result-screen behaviour; the Library entry's cancel returns to the Library.
  - `[low]` `[reject]` (intent) A late result replacing the editor is tested in the view model only — the guard lives there.
  - `[low]` `[reject]` (intent) The working state was added beyond the approved plan — required by open item #505 ("fix before CASE_RECOGNITION is raised"), raised by the coordinator; reported to the product owner.
  - `[false]` `[reject]` (intent) Release-time Story 10.11 items not done — SCP section 5 lists them as owed; they are an open action item and 10-11 stays in-progress.
  - `[false]` `[reject]` (intent) Not committed at review time — commit is the finalize step.
  - `[false]` `[reject]` (intent) UX memlog change might be a hand edit — appended with `uv run _bmad/scripts/memlog.py append`.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- success
- `./gradlew --no-daemon -p build-logic test` -- success
- `./gradlew --no-daemon :app:checkPrivacyFacts :app:checkReleaseSize :app:checkCameraSize :app:assembleBenchmark` -- success
- `./gradlew --no-daemon -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest` -- success

**Manual checks (if no CLI):**
- Headless emulator-5570, benchmark APK: Library shows *Recognize case* without a beta label; it opens the Guided Scan without a crash.


## Auto Run Result

Status: done

**Summary:** Library -> *Recognize case* opens the Guided 6-face Scan; the accepted cube is named by `RecognizeCase.fromCube` and reaches only the Recognize flow. `CASE_RECOGNITION` is GA (no beta label) in release and benchmark; the corner source set and model are composed only into `debug` and `cornerR8`. For open item #505 a working line shows while the Case is found, and opening the Manual Cube Editor drops a waiting cube.

**Files changed:** `MainActivity.kt`, `RecognizeFlowViewModel.kt`, `RecognizeScreen.kt`, `AppShell.kt`, `ShellRecognize.kt` (wiring and working state); `en.json` (`msg.recognize.working`); build-logic `FeatureFlagLevels`, extension, release plugin, KDoc and keep-rule comments (levels and corner composition); `CornerDetectorModule.kt` (KDoc); app, application and build-logic tests; sprint status, SCP, epics, EXPERIENCE.md and its memlog, epic-11 context.

**Review findings:** 26; patched: working-screen UI test, cancel and fallback diagnostics test, CornerDetectorModule KDoc, sprint status (all low). Deferred: none new. Rejected rows carry their reasons in the triage log. Follow-up review recommended: false.

**Verification:** after the review patches: `spotlessCheck build`, `-p build-logic test`, `:app:checkPrivacyFacts :app:checkReleaseSize :app:checkCameraSize :app:assembleBenchmark`, `cornerR8` app and androidTest APKs, and `-Pcubentia.releaseUnitTests=true :app:testReleaseUnitTest` all succeeded. Release installed-size estimate 26,731,262 of 30,000,000 bytes (AAB 16,847,224; universal APK 13,228,754). `docs/privacy-facts.json` unchanged: no manifest, permission or SDK change. Release and benchmark ship only `sticker_centers_v2_int8.tflite`; their R8 mappings name no corner-package class. Headless emulator-5570 (GalaxyS24FE_API36, read-only), benchmark APK: Library shows *Recognize case* with no beta label; it opens the camera explanation, then Guided Scan "Face 1 of 6"; *Enter colors instead* opens the Manual Cube Editor; the crash buffer held only the emulator's Bluetooth service, nothing from Cubentia.

**Residual risks:** no real cube has been scanned through this entry point; PRD gate 6 and the FR-28 targets are unproven on a release build; the first result is not timed on a device (#505).
