---
title: 'Story 10.40 part B: free-order sessions record the reader and its decodes; decode time and device evidence'
type: 'feature'
created: '2026-12-07'
status: 'done'
route: 'dispatch'
review_loop_iteration: 1
baseline_commit: '17962edeb30058bd0f3ee5fc5a7a12df8216d053'
context:
  - '{project-root}/_bmad-output/implementation-artifacts/epic-10-context.md'
  - '{project-root}/_bmad-output/implementation-artifacts/spec-10-40-quick-scan-screen-runs-on-the-free-order-reader-debug-build.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Since part A the debug build scans with the free-order reader, but a recorded session does not say which reader ran or what it decoded, an unfinished one is saved as `LOST_TRACKING`, the debug timing line shows no decode time and counts no reads, and nothing has been measured or passed on a device.

**Approach:** The debug recording names the reader and writes every decode, so a session can be replayed and compared with what the device decoded. The timing lines show the decode time. Then the Lenovo measurements and the main-app pass on both devices are recorded as the story's evidence.

## Boundaries & Constraints

**Always:** `frames.jsonl` keeps its format. Sessions recorded before this change, and mapper sessions, read and replay as before; their manifests are written byte for byte as today. Recording never blocks the analyser. The recorder stays out of release and benchmark builds. Frames and recordings stay on the operator's device unless copied by the existing copy tool.

**Never:** No change to the reader's decode or accept rule, to the mapper, or to the screen's behaviour. No recordings added to the repository (Story 10.41). No change of the reader in release.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Free-order session, accepted | reader accepts a cube while recording | manifest: reader `free-order`, outcome `COMPLETE`; `decodes.jsonl` has every decode, the last one accepted; the saved net is the accepted cube; no `snapshots.jsonl` | N/A |
| Free-order session, stopped early | operator stops, Reset, or a cap ends it, at least one side seen | outcome `PARTIAL`; decodes written up to the stop | N/A |
| Free-order session, nothing seen | no side was ever seen | outcome `LOST_TRACKING` | N/A |
| Mapper session | recorded with `-PquickScanReader=CONTINUOUS` or by another build type | exactly as before: `snapshots.jsonl`, no `decodes.jsonl`, no reader field written | N/A |
| Old session | recorded before this change | reads with reader `continuous`; replay unchanged | N/A |
| Replay check | a recorded free-order session | replaying `frames.jsonl` through `FreeFaceReplay` gives the decodes in `decodes.jsonl`; a difference is reported with its frame | a session without `decodes.jsonl` is reported as not checkable, not as a difference |
| Timing lines | free-order scan in the debug build | window and run lines count the frames read and show the decode time (p50, p95, max, number of decodes) | N/A |

</frozen-after-approval>

## Code Map

- `core/domain/.../recognition/continuous/session/ContinuousSession.kt` -- `SessionOutcome.derive` (L52, L64) judges by the mapper snapshot; `ContinuousSessionManifest` (L145; `@EncodeDefault(NEVER)` pattern at its last field); `ContinuousSessionFormat` (file names, L512); `ContinuousSessionJson`.
- `core/domain/src/evaluation/.../evaluation/freeface/FreeFaceReplay.kt` -- `Row` and `replay(dir)`: the decode row to write; the row type must be reachable from main code (the writer) and from this replay.
- `app/src/camera/debug/.../session/ContinuousSessionWriter.kt` -- `onFreeOrderFrame` L230, `lastSnapshot`/`lastWritten` L136/L164, file writing L457-465 and L562, `save` L573-645 (`judged`, `writtenOutcome`, `netOf`).
- `app/src/camera/kotlin/.../camera/ContinuousScanEngine.kt` -- `ContinuousFrameTap.onFreeOrderFrame`; `cont/ContinuousScanPipeline.kt` -- `readFreeOrder` (L455: the `FreeFaceStep`, the fed millisecond), `mapNs` left at -1 for the free-order reader.
- `cont/ContinuousStageTimings.kt` -- `record` L45 counts reads only when `mapNs >= 0` (L108); line body L142-147 (`p50/p90/max`). `app/src/camera/debug/.../debugview/QuickScanDebugProbe.kt` L121-125.
- `app/src/camera/kotlin/.../camera/GuidedScanActivity.kt` -- `newContinuousFlow()` at start capture, start baseline, restart after a calibration saved from review.
- `tools/continuous-session-copy.py` (+ `tools/test_continuous_session_copy.py`) -- the repository copy tool; `core/domain/src/sessionFiles/.../ContinuousSessionReaders.kt` -- reads session files. Both list the files of a session by name.

## Tasks & Acceptance

**Execution:**
- [x] `ContinuousSession.kt` -- manifest `reader` (`continuous` by default and then not written; `free-order`), `ContinuousSessionFormat.DECODES`, a serialisable decode line (frame, kind, faces fixed, legal cubes, accepted, net, colour margin), outcome for a free-order session from accept and sides seen.
- [x] `FreeFaceReplay.kt` -- use that decode line; add a check that replays a session and compares with its `decodes.jsonl`; `replayFreeFace` (or a sibling task) prints the result per session.
- [x] `ContinuousScanEngine.kt`, `ContinuousScanPipeline.kt`, `ContinuousSessionWriter.kt` -- the tap receives each decode; the writer writes `decodes.jsonl`, the reader, the outcome and the saved net as the matrix says; cap-stopped sessions too.
- [x] `ContinuousStageTimings.kt`, `ContinuousScanPipeline.kt`, `QuickScanDebugProbe.kt` -- count read frames for the free-order reader; decode stage in window line, run line and debug view.
- [x] session copy tool(s) from the Code Map -- a copy keeps `decodes.jsonl`.
- [x] `app/src/testDebug/...`, `core/domain/src/test/...` -- a test per matrix row; a session recorded through the writer from a recorded Lenovo session replays to the same decodes, with sensor times that are not whole milliseconds; route tests that the screen stays in free-order mode after start recording, start baseline and restart after calibration.
- [x] `docs/evidence/10-40/README.md` (device session, after the code) -- Lenovo TB128XU: decode p95 and analyser frame rate with each reader; main-app pass from the Solve tab on the Lenovo and the Galaxy S24 FE; which sessions were recorded and their replay check.
- [x] `_bmad-output/implementation-artifacts/sprint-status.yaml`, `deferred-work.md` -- story status; remove the part B entry this closes.

**Acceptance Criteria:**
- Given a free-order session recorded on a device, when the replay check runs on it, then it reports 0 differing decodes.
- Given the Lenovo TB128XU, then the analyser frame rate is at most 10% below the mapper's, and the decode time (p50, p95, max) is measured; both are in the evidence file. If the frame rate misses, stop and report; do not move the decode to another thread. (PO decision 2026-12-07: the limit of 100 ms on the decode p95 is dropped; see the Spec Change Log.)
- Given the committed sessions and golden files, then every existing session test passes unchanged.
- Given `./gradlew spotlessCheck build`, then it passes with Kover at or above 80%; `:app:checkCameraSize` and `:app:checkReleaseSize` pass.
- Human gate: an operator scans a cube from the Solve tab on both devices (debug build) and the PO accepts the result.

## Implementation Notes

- The reader is known when the recording starts (`ContinuousSessionSetup.reader`, from the screen's engine), so a free-order session opens `decodes.jsonl` and never `snapshots.jsonl`, also when no frame was read.
- A free-order session is always judged by what it wrote (as a cap-stopped mapper session is): `COMPLETE` only when it holds the accepted decode, and the saved net is that cube. The engine's export is not used for it.
- The replay check (`FreeOrderSessionCheck`, beside the session readers so the app's debug tests run it too; `FreeFaceReplay.check` and `replayFreeFace` call it) feeds the reader as the device does: skipped frames are not fed and nothing is fed after the first accept. `FreeFaceReplay.replay` keeps the Python spike's order for the parity test. The colour margin may differ by 1e-9.
- Timing lines: for the free-order reader the body ends with `decodeMs=p50/p95/max decodes=N`; a mapper line is unchanged. The debug view shows the last decode's time as `decodeMs=` in place of `mapMs=`.
- A frame without a sensor timestamp is read on the fallback clock but recorded with the sensor value, so such a session would not replay to its decodes. CameraX gives timestamps on both devices.
- Device session and human gate: done on 2026-12-07 (`docs/evidence/10-40/README.md`); the PO confirmed the cube on both devices. Sprint status is `review`.
- After review: the replay check reports a session as not checkable, with the reason, when frames the reader read are not recorded (`captureSkips` or a gap in the frame indices) or when a frame was read without a sensor time.

## Spec Change Log

- 2026-12-07, review (three reviewers): 6 findings fixed, 1 deferred, 9 rejected; see the Review Triage Log. No change to the frozen intent.
- 2026-12-07, device session: on the Lenovo the first scan (checkerboard, accepted in about 18 s) had 17 decodes, 4 to 43 ms for the first ten and 101 to 207 ms for the last seven, so the p95 limit of 100 ms was missed, while the frame rate stayed at 12.7 to 13.4 per second. The owner chose "relax the target": the decode time is measured and reported, not gated; the frame-rate criterion (at most 10% below the mapper) stays. The owner also confirmed the cube was the checkerboard, a pattern the mapper was very likely to fail.

## Review Triage Log

| Layer | Finding | Verdict | Route | Evidence |
|---|---|---|---|---|
| blind, edge, gap | Replay check reports differences (exit 1) for a session whose recorder skipped frames the reader read | medium | patch | True by reading; the mapper replay has such a guard. Now `not checkable` with the count. Both device sessions had 0 capture skips. |
| edge, gap | A session with frames lacking a sensor time fails the check as differences | low | patch | True; now `not checkable` with the reason. |
| gap | The sides-seen value passed to the recorder was asserted as 0 = 0 | medium | patch | True (a side needs 3 reads); the test now feeds a recorded scan and compares a value of at least 2. |
| gap | No test for a size cap that drops the accepting frame | low | patch | Test added: outcome `PARTIAL`, net unknown, no accepted decode, not checkable. |
| gap | Free-order timing line not parsed by the real `QuickScanMeasurement` in any test | low | patch | Test added; the parser accepts it unchanged. |
| blind, edge, gap | Accepting decode on a frame the recorder skipped: saved `PARTIAL`, stop reason `COMPLETE`, no net | low | reject | By design (Implementation Notes: judged by what it wrote, as GH #497); the session is also marked defective and is now not checkable. |
| blind, edge, gap | Mapper replay, `--refresh-golden`, `evaluate.py`, `clip_report.py` and the all-sessions tests treat a free-order session as a mapper session | medium | defer | True; no such session is in the repository until Story 10.41. Entry in `deferred-work.md`. |
| edge | Check pairs decodes by position, so one extra decode shifts the rest | low | reject | The first reported difference names the frame where it starts; exact sessions are unaffected. |
| edge | A truncated line in a defective session aborts the whole replay run | low | reject | Same behaviour as the existing session readers; a write failure already marks the session defective. |
| edge | No decode during a long colour hold or glare gives `LOST_TRACKING` | low | reject | As the matrix says: no side was seen. |
| edge | The run line's decode figures cover the engine's life across resets | low | reject | The run line's design predates this story; the evidence states its source. |
| blind | Sheet outcome can be read before the last frame counts as in flight | low | reject | A window of a few instructions; the saved manifest is right. |
| blind | A checkout from before this change cannot read a free-order manifest | low | reject | Expected for a new field; no consumer reads new sessions with old code. |
| gap | `replayFreeFace` exit code and printed line have no test | low | reject | The check behind them is tested; the line was exercised on the two device sessions. |
| gap | Route test does not assert the capture's reader | low | reject | Controller test covers the setup; no path found where the engine differs. |
| gap | Spec status, sprint status and the unticked-task instruction disagreed | low | patch | Set at the end of the build: spec `done`, sprint status `review`. |

## Design Notes

- The device task is not for the implementation worker: the build session runs it over adb with a person holding the cube, after the code passes the gate.
- The frame-rate comparison needs two debug installs (default, and `-PquickScanReader=CONTINUOUS`) scanning the same cube in the same light.

## Verification

**Commands:**
- `./gradlew :core:domain:test :app:testDebugUnitTest --tests '*Session*' --tests '*FreeOrder*' --tests '*StageTimings*' --tests '*QuickScanRoute*'` -- expected: all pass.
- `./gradlew spotlessCheck build :app:checkCameraSize :app:checkReleaseSize` -- expected: BUILD SUCCESSFUL.

**Environment:** work only in the worktree `/mnt/e/Dynamic/IndFun/Cubentia-10-40`. `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`. Do not touch connected devices. Leave the `docs/evidence/10-40/README.md` task unticked. No commit, no push.
