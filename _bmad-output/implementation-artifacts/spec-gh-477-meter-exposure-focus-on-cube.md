---
title: 'GH #477: meter exposure and focus on the detected cube in continuous Quick Scan'
type: 'bugfix'
created: '2026-12-01'
status: 'done'
baseline_commit: '5496cf5c717a4657acee1d7fac055c3873997fdb'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/implementation-artifacts/epic-10-context.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Continuous Quick Scan never meters the camera, so auto exposure follows the whole frame and a dark background blows out the stickers on both devices. Recordings of 2026-12-01 (build `30b7e113`, same cube): sticker samples with a colour channel at 250 or more were 69% on the Lenovo and 62% on the Galaxy with a black background, against 26% and 11% with a white one; both black-background scans ended incomplete.

**Approach:** Meter exposure and focus on the detected cube, follow it as it moves, and release the metering when it leaves. Product owner, 2026-12-01: automatic metering first, the *Exp +* / *Exp −* buttons afterwards; exposure and focus both on the cube, white balance left alone, with a debug compile switch to compare without focus.

## Boundaries & Constraints

**Always:** Metering stays in the camera adapter (AD-9); logs carry numbers and fixed words only and no frame is stored (AD-13). Guided Scan, calibration and Case capture keep their metering (AF, AE and AWB on the grid, cancelled after 3 s). The decision of when to meter is pure code with JVM tests. `app/src/camera/kotlin` does not import the `continuous` source set.

**Never:** No white-balance metering on the cube. No exposure compensation or new buttons. No change to the detector, fitter, mapper or thresholds (the pipeline may mark observations tracking-only). No manifest, permission or Learner-text change.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| Cube appears | Not metering; fitted faces present | Meter once; colour held | N/A |
| Colour hold ends | First metering since appearing completes or fails, or 1 s passes | Observations count for colour again | N/A |
| Cube steady | Centre moved ≤ 0.5 L and L ratio ≤ 1.5, under 10 s since last | Nothing | N/A |
| Cube moved or resized | Over either limit, ≥ 3 s since last | Meter on the new region; no hold | N/A |
| Moved too soon | Over a limit, under 3 s since last | Wait | N/A |
| Refresh | Cube present, 10 s since last | Meter again | N/A |
| Brief loss | Read frames show no fitted face for under 2 s | Keep the metering | N/A |
| Cube gone | Read frames show no fitted face for 2 s | Cancel; camera back to whole-frame auto | N/A |
| Released | Reset, analysis held (dialog, completion, twist, sheet), leaving continuous, camera stop, background | Cancel at once if metering; state cleared | N/A |
| Unread frame | Frame skipped or detector unavailable | Neither counts as loss nor meters | N/A |
| Partly off frame | Region crosses the frame edge | Clamp to the frame; empty means no cube | N/A |
| Start fails | Camera refuses or use case unbound | Not metering; retry after 3 s; colour not held | Scan continues |
| Cancel fails | Cancel future fails while bound | Try again on a later frame, 1 s apart | Scan continues |
| Superseded | A newer action or a rebind replaces an older one | The older result is ignored | N/A |

L is the longer side of the cube region.

</frozen-after-approval>

## Code Map

- `app/src/camera/kotlin/dev/cubentia/app/camera/ScanFrameSource.kt` -- continuous branch of `read` never meters and skips work when `analyzing()` is false; `meterOnGrid`, `meteringAction`, `meteringFlags` serve Guided (leave unchanged); `continuousMode`, `stop`, `suspendTorch`; `applyTorch` shows how camera futures are handled.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousScanEngine.kt` -- engine seam: add the cube region in analysis-buffer pixels to `ContinuousFrame` and a colour-hold call.
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousScanPipeline.kt` -- take the region from this frame's fitted faces, not `trackedQuads` (tracking-only observations cannot start a face, so tracked quads would never appear during a hold); `StickerCenterModelTransform.uprightToFrame` maps to the buffer.
- `ContinuousScanEngineModule.kt` -- builds `ContinuousFrame` from the pipeline result.
- `core/domain/.../ContinuousFaceletMapper.kt:260-280` -- colour uses the top samples by quality, not recency, and blown-out flat patches score high; hence the hold (read only).
- `app/src/debug` and `app/src/release` `ScanDiagnostics.kt` -- compile switches and numeric log lines.
- `GuidedScanActivity.kt` -- `bindContinuous` sets the engine or null; `resetContinuous` only calls `engine.reset()`, so it needs an explicit release.

## Tasks & Acceptance

**Execution:**
- [x] `ContinuousScanPipeline.kt`, `ContinuousScanEngine.kt`, `ContinuousScanEngineModule.kt` -- cube region (bounding box of the fitted faces, buffer pixels, clamped; null with none) and the hold (observations tracking-only).
- [x] `app/src/camera/kotlin/.../CubeMetering.kt` (new) -- pure policy: region, read or held state, camera results and time in; meter, cancel or nothing, plus the hold flag, out.
- [x] `ScanFrameSource.kt` -- policy state on the main thread only; analyzer posts carry a bind generation and stale ones are dropped; camera calls behind a small injectable interface. One point at the region centre, size 0.8 × L over the frame's longer side (CameraX applies it to width and height separately); `FLAG_AE`, plus `FLAG_AF` when the switch is on; `disableAutoCancel()`; `cancelFocusAndMetering()`.
- [x] `GuidedScanActivity.kt` -- release on Reset.
- [x] `ScanDiagnostics.kt` (both) -- `QUICK_SCAN_CUBE_METERING = true`, `QUICK_SCAN_METER_FOCUS = true`; debug logs metering, result and cancel lines with region numbers.
- [x] `tools/exposure-stats/clip_report.py` (new) -- per session: duration, outcome, committed count, wrong against a given net, share of samples with a channel ≥ 250 (overall and per sticker colour).
- [x] `app/src/testDebug/...` -- policy tests for every matrix row, region at four rotations, hold, action flags with each switch, release on Reset, held analysis and stop.

**Acceptance Criteria:**
- Given the focus switch off, when the cube is metered, then the action carries exposure only; given the metering switch off, then no action and no hold.
- Given Guided Scan or calibration after a Quick Scan, when it meters, then its flags and 3 s cancel are unchanged and no cube metering remains.
- Given the black background, 3 scans per device with metering on and 3 with it off in the same light, each stopped at completion or 18 s, then on the Lenovo the median clipped share falls by at least 20 points, on neither device do median committed stickers fall, and no committed sticker is wrong against the cube.
- Given the white background, 1 scan per device each way, then metering on completes if off completes.
- Given the Lenovo black runs repeated with focus off, then focus is kept only if focus on commits no fewer stickers, is no slower to complete, and the product owner sees no disturbing refocusing; the result is recorded either way.

## Implementation Notes

- Project root for every path is `/mnt/e/Dynamic/IndFun/RubikXplorer-issue-477` (a git worktree); never edit `/mnt/e/Dynamic/IndFun/RubikXplorer` or another worktree. Work stays local: no commit, push, GitHub change or physical-device command. Gradle: `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`, `--max-workers=4`.

## Spec Change Log

- 2026-12-01, product owner after device runs (renegotiates the intent above): **focus metering is off by default** in debug and release (`QUICK_SCAN_METER_FOCUS = false`); exposure only is metered on the cube and autofocus stays continuous. With focus on, a metering took a median 1.25 s on the Lenovo (0.63 s on the Galaxy) and a black-background Lenovo scan showed no stickers in 43 s; with focus off it took a median 0.17 s on the Lenovo (7 meterings in the saved log; 0.22 s over 23 meterings in an earlier pull of the log that a later pull overwrote) and 0.20 s on the Galaxy, and 6 of 7 recorded scans completed with no wrong sticker in the final net. The seventh, Lenovo `20261201-112347`, was stopped after 12.9 s with 4 correct stickers; the product owner reports a phone call interrupted it. The switch stays for comparison. Known-bad state avoided: slow, incomplete Lenovo scans. KEEP: the policy, hold, release rules and switches.
- 2026-12-01, product owner: the metering-off runs of the black-background and white-background acceptance criteria are skipped ("the behavior had already proven very effective"). The comparison rests on the 2026-12-01 baseline recordings (build `30b7e113`).
- 2026-12-01, acceptance gate findings fixed with product-owner approval: re-metering an already metered cube needs the change on 3 consecutive read frames, and no metering starts while a cancel is pending (at most 1 s). These refine the matrix rows *Cube moved or resized* and *Cube appears*. The colour hold also covers that cancel wait, so after the cube reappears it can last about 2 s in all.
- 2026-12-01 device figures from `tools/exposure-stats/clip_report.py`, Lenovo on a black background (clipped share; committed / wrong): before `20261201-100658` 68.7%, 45 / 16; focus on `20261201-105900` 44.4%, 0 / 0; focus off `20261201-113429` 38.6%, 54 / 0; `20261201-113451` 30.9%, 54 / 0; `20261201-112347` (interrupted) 40.5%, 4 / 0.
- 2026-12-01, product owner: the *Exp +* / *Exp −* exposure controls, split off to follow this change, are **deemed not needed at the moment**. GitHub #477 is closed (PR #485, `b790ea56`).

## Review Triage Log

- 2026-12-01 adversarial spec review (before approval): applied -- AF re-triggered about once a second (high: limits now 0.5 L / 1.5 / 3 s / 10 s; simulated 4-10 meterings per recorded scan instead of 9-32); acceptance passable without a fix (high); blown-out early samples preferred by the mapper (high: colour hold); Reset and held analysis unreachable (medium); failure and cancel contradiction (medium); threading and test seam (medium). Not applied -- exposure/ISO logging (medium: the recordings show brightness; add if results are unclear); region shape wording and unread-frame timing (low, folded into the rewritten rows). Not taken: default focus off (the product owner chose focus on the cube with a compare switch).

- 2026-12-01 code review (edge-case layer; blind hunter and verification gap skipped by the product owner's choice A):
  - [low, rejected] Camera closed and reopened without rebind or background leaves the policy believing it meters -- real; the 10 s refresh re-meters, needs another app taking the camera in front, and the fix adds a state branch.
  - [low, rejected] Unread time between two empty reads counts toward the 2 s loss -- real; needs a long unread stretch between empty frames and costs one early cancel; the fix adds time accumulation.
  - [maybe-false, deferred; medium if true] A clutter fit could stretch or move the metered box -- no detached or tiny second face in 1,496 face frames of the four 2026-12-01 recordings; a recording on a cluttered background would settle it.
  - [low, patched] A frame posted before analysis was held could meter under a dialog -- confirmed in `postCubeFrame`.
  - [medium, patched] A failed cube cancel retried after leaving continuous could cancel Guided or calibration metering -- confirmed in `meter`.
  - [low, rejected] The report tool aborts on a damaged session directory -- developer tool, fails loudly.
  - [low, patched] The report tool silently skipped a path with no session -- confirmed in `main`; it would skew acceptance medians.

## Design Notes

CameraX cancels an action after 5 s by default and clears its regions, which would swing exposure back to the whole frame between actions, so auto-cancel is off and the policy decides when to cancel. With focus included every action starts a new autofocus sweep and then locks the lens, hence the wide limits.

The Lenovo allows one exposure region and one focus region, hence a single point on the whole cube. The 0.8 factor keeps background at the box corners out.

## Verification

**Commands:**
- `./gradlew spotlessCheck build` -- expected: passes

**Manual checks:**
- Lenovo TB128XU and Galaxy S24 FE, debug builds with the switches, the acceptance runs above; the 2026-12-01 recordings in `captures/issue-477/before/` (local) are the first baseline.
