---
title: 'GH #473 step 2: debug-only exposure offset for continuous Quick Scan'
type: 'feature'
created: '2026-12-01'
status: 'done'
baseline_commit: 'c09f6b38c61472a2b3b1e9ef64a294da2ecaf83d'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/implementation-artifacts/epic-10-context.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Even with exposure metered on the cube (#477), many colour readings on the Lenovo TB128XU clip, even on a white background (58–69% of orange readings, and 59% of white readings on black, have a channel at 250 or more), and yellow/white and red/orange are the main confusions (issue #473). A lower exposure may help. Trying one needs a rebuild and reinstall per setting.

**Approach:** In debug builds only, an exposure offset in EV, set at run time with an adb broadcast and applied as the camera's exposure compensation while the continuous Quick Scan is shown. It defaults to 0 (today's behaviour), is restored to 0 when the scan screen is left, and does not exist in release builds. The product owner then compares about −0.5 and −1 EV with 0 on both devices.

## Boundaries & Constraints

**Always:** Camera code stays in `app/src/camera/`; the adb receiver sits in `app/src/camera/debug` like `QuickScanDebugViewReceiver` (DUMP permission, registered only while a Quick Scan screen lives). The EV-to-index mapping is pure code with JVM tests. Logs carry numbers and fixed words only (AD-13). Guided Scan, calibration and Case capture never see the offset.

**Never:** No Learner-visible control or text. No release code path: the release switch is a `const false`. No change to the metering policy (`CubeMetering`), detector, fitter or mapper. No persistence beyond the process.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| Set offset | `ev = −0.5`, camera step 1/6 EV, range ±12 | Index −3 (nearest step) applied once the camera is bound and the continuous scan is shown; one log line | N/A |
| Beyond range | `ev = −5` | Clamped to the range's end; the log shows the clamped index | N/A |
| Zero | `ev = 0` | Index 0 applied (or none if already 0) | N/A |
| Unsupported | Camera reports no exposure compensation | Nothing applied; one log line "unsupported" | N/A |
| Rebind | Camera rebound (rotation, resume) | Offset applied again on the new camera | N/A |
| Leave the scan | Hand-over to Guided Scan, close, camera stop, background | Index 0 restored if an offset was applied; the offset value is kept for the next continuous scan | N/A |
| Kept | Value set, then a later continuous scan starts | Applied again | N/A |
| Release build | Any | No receiver, no camera call (`const false`) | N/A |
| Camera refuses | The set call fails | Not marked applied; retried on a later frame, at most once per second | Scan continues |

</frozen-after-approval>

## Code Map

- `app/src/camera/kotlin/dev/cubentia/app/camera/ScanFrameSource.kt` -- `CubeMeteringCamera` / `BoundCubeMeteringCamera` (add exposure state and set call), continuous branch of `read`, `continuousMode`, `releaseMetering`, `stop`, bind (`rebindCubeMetering`), `mainHandler`; the camera calls stay on the main thread.
- `app/src/camera/kotlin/dev/cubentia/app/camera/QuickScanDebugView.kt` -- the pattern of a process-wide debug holder.
- `app/src/camera/debug/kotlin/dev/cubentia/app/camera/session/QuickScanDebugViewReceiver.kt` and `QuickScanSessionModule.kt:69` -- receiver pattern and where it is registered and released.
- `app/src/debug` and `app/src/release` `ScanDiagnostics.kt` -- compile switch and numeric log line.
- `app/src/testDebug/.../CubeMeteringSourceTest.kt`, `QuickScanDebugViewReceiverTest.kt` -- fake camera and receiver test patterns.
- CameraX 1.6.2: `CameraControl.setExposureCompensationIndex(int)` (future fails when out of range), `CameraInfo.getExposureState()` (`isExposureCompensationSupported`, `exposureCompensationRange`, `exposureCompensationStep`). Measured: Lenovo ±12 steps of 1/6 EV, Galaxy ±20 steps of 0.1 EV.

## Tasks & Acceptance

**Execution:**
- [ ] `ExposureOffset` holder and the pure index mapping (nearest step, clamped) in `app/src/camera/kotlin/.../`.
- [ ] `ScanFrameSource.kt` -- extend the camera interface; apply the wanted index from the main thread when it differs from the applied one (checked per continuous frame, retried at most once per second after a failure); reset to 0 on leaving continuous, stop, background and bind.
- [ ] `QuickScanExposureReceiver` in `app/src/camera/debug` (`dev.cubentia.debug.QUICK_SCAN_EXPOSURE`, `--ef ev <value>`), registered with the debug view receiver.
- [ ] `ScanDiagnostics.kt` (both) -- `QUICK_SCAN_EXPOSURE_OFFSET` true in debug, false in release; debug log line `quickScan exposure ev= index= range= step=`.
- [ ] One line documenting the adb command next to the other adb switches in `Fixtures/continuous/README.md`.
- [ ] Tests for every matrix row, including release (switch false means no call).

**Acceptance Criteria:**
- Given the debug build with the offset at 0, when a continuous scan runs, then no exposure compensation call is made.
- Given `ev = −0.5` on a camera with step 1/6 EV, then index −3 is set and logged.
- Given Guided Scan opened after a continuous scan with an offset, then index 0 is in force there.

## Implementation Notes

- Project root for every path is `/mnt/e/Dynamic/IndFun/RubikXplorer-473-exposure` (a git worktree); never edit `/mnt/e/Dynamic/IndFun/RubikXplorer` or another worktree. Work stays local: no commit, push, GitHub change or physical-device command (no adb). Gradle: `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`, `--max-workers=4`.

## Spec Change Log

## Review Triage Log

- 2026-12-01 code review (edge-case layer; blind hunter and verification gap skipped by the product owner's choice A), 9 findings:
  - [low, patched] The release switch was only a runtime var, so the code shipped in release -- every use now tests the const first.
  - [low, patched] `--ei ev 0` or `--es ev -0.5` was ignored as unusable -- the receiver accepts any number or a numeric string.
  - [low, rejected] A main-thread post and a state read on every continuous frame while an offset is set; and the same forever when the camera has no exposure compensation -- debug only, tiny cost.
  - [low, rejected] The log may show an older value when the offset changes during a call -- cosmetic.
  - [low, rejected] An in-flight set can land after a restore was skipped on camera stop -- the camera is being released.
  - [low, rejected] A rebind to the same camera is assumed to start at 0 -- the offset is restored on every leave while the camera is bound.
  - [low, rejected] The restore on release paths does not hold the once-per-second limit -- debug only.
  - [low, rejected] The offset may apply behind a host dialog -- the screen is still the continuous scan.

## Design Notes

The offset is polled per continuous frame and applied from the main thread rather than pushed by the receiver, so it also takes effect when the camera binds after the broadcast and survives rebinds. Exposure compensation biases auto exposure; it does not replace the metering on the cube.

## Verification

**Commands:**
- `./gradlew spotlessCheck build` -- expected: passes

**Manual checks:**
- Lenovo and Galaxy, debug build: `adb shell am broadcast -a dev.cubentia.debug.QUICK_SCAN_EXPOSURE --ef ev -0.5 -p com.exxerpro.cubentia` while Quick Scan is open; the `CubentiaScanDiag` log shows the applied index and the preview gets darker.
