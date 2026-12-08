---
title: 'Story 10.41: device recordings and the PO call for the free-order reader'
type: 'feature'
created: '2026-12-07'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: 'cf1b585857d22f2260fb76af3b4766222183400c'
context:
  - '{project-root}/_bmad-output/implementation-artifacts/epic-10-context.md'
  - '{project-root}/_bmad-output/implementation-artifacts/spec-10-40b-free-order-sessions-record-the-reader-and-its-decodes.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The free-order reader runs in the debug build and passed a short device check, but there is no measured evidence that it never accepts a wrong cube and finishes more scans than the current mapper. Without it the PO cannot decide whether release switches to it (Story 10.42).

**Approach:** Record at least 10 scans per device with the scramble written down, keep the sessions (numbers only) in the repository, and score them with a tool that knows each scan's true cube: accepted or not, right or wrong, time to accept, and what the current mapper does with the same frames. The report gives the pass line per device; the PO then makes the call.

## Boundaries & Constraints

**Always:** Truth comes from the written scramble, never from what a reader decoded. Sessions enter the repository only through `tools/continuous-session-copy.py`, without images. Every recorded scan is reported, including failed, defective and unscorable ones; none is dropped to improve a number. The pass line is the story's: per device 0 wrong accepted scans, more scans finished than the mapper on the same recordings, median time to accept under 15 s; a scan with a layer turned must not be accepted as a cube that is neither its state before nor after the turn.

**Never:** No change to the reader's decode or accept rule, to the mapper, or to the screen in this story; a fix round, if the gate fails, is separate work the PO orders. No image, video or log in the repository. No change of the reader in release. `prd.md` and its memlog are not edited by hand.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Accepted, right | free-order session whose accepted net equals the scramble's net | counted accepted and right; time to accept from the first frame with a face read to the accepting frame | N/A |
| Accepted, wrong | accepted net differs from the truth | counted as a wrong accepted scan; the gate fails for that device | N/A |
| Not accepted | session ends without an accepted decode | counted not finished; never wrong | N/A |
| Layer turned | truth lists the state before and after the turn | right if the accepted net equals either state; wrong otherwise; reported in its own row | N/A |
| Mapper on the same frames | `frames.jsonl` of the session replayed through `ContinuousFaceletMapper` | finished or not, and right or wrong against the same truth | a mapper result on a session with frames not recorded is marked as inexact |
| Session without truth, or defective | no entry in the truth file, or manifest `defective` | listed as unscorable with the reason; excluded from the counts and named in the report | a truth entry whose scramble does not parse fails the run |
| Existing mapper tools and tests | a free-order session under `docs/evidence/` | `replayContinuousSession`, its golden refresh and the all-sessions tests skip it or treat it by its reader; none fails or writes into it | N/A |

</frozen-after-approval>

## Code Map

- `core/domain/src/evaluation/.../evaluation/freeface/FreeFaceReplay.kt`, `FreeFaceReplayMain.kt` -- `sessionsUnder`, the replay and `FreeOrderSessionCheck`; the place for the scoring entry point (new task beside `replayFreeFace` in `core/domain/build.gradle.kts` L196).
- `core/domain/src/evaluation/.../evaluation/continuous/ContinuousSessionReplay.kt` -- `replay(dir)` L88-150 runs the mapper over any session and reads a missing `snapshots.jsonl` as empty; `Report.outcome`, `net`, `exactlyReplayable` are what the comparison needs. `ContinuousSessionReplayMain.kt` -- `--refresh-golden`.
- `core/domain/src/main/.../continuous/session/ContinuousSession.kt` -- `ContinuousSessionManifest.reader`, `cube`, `lighting`, `SessionDecode` (`accepted`, `net` in URFDLB), `SessionReader`.
- `core/domain/src/test/.../session/FreeOrderSessionTest.kt` L60-76 and `.../evaluation/continuous/ContinuousSessionReplayTest.kt` L40-50 -- assume every committed session is a mapper session.
- `tools/quick-scan-freeface-spike/evaluate.py` L57, `tools/exposure-stats/clip_report.py` L191 -- open `snapshots.jsonl` unconditionally.
- `tools/continuous-session-copy.py` -- `copy SESSION DEST --without-images`; `check`.
- `app/src/camera/debug/.../session/QuickScanSessionModule.kt` L79 -- adb trigger `RECORDER_SESSION` (`start|stop|save|discard`, `--es cube/lighting/label`); sessions land in the app's `files/continuous-sessions/`.
- `docs/evidence/quick-scan-2026-12/README.md` -- the folder's index; cube ids. `build-logic/.../policy/FixtureSizePolicy.kt` -- size limits to respect.
- Domain cube model (`CubeState`, move application, `toFacelets()`) -- to turn a written scramble into its URFDLB net; reuse, do not write a second cube model.

## Tasks & Acceptance

**Execution:**
- [x] `ContinuousSessionReplay.kt`, `ContinuousSessionReplayMain.kt`, the two tests and the two Python tools from the Code Map -- a session whose manifest says `free-order` is skipped by mapper golden comparison and refresh (reported as such), and the tests hold with such a session present; closes the entry in `deferred-work.md`.
- [x] `core/domain/src/evaluation/.../freeface/` (new `FreeOrderGate` + main), `core/domain/build.gradle.kts` -- task `scoreFreeOrderSessions --args='ROOT TRUTH.json'`: reads the truth file (per session id: scramble, optional turn move for layer-turned scans, tags `near-solved`, `new-lighting`, `new-brand`, `layer-turned`), scores every session as the matrix says, prints a Markdown table per device and the pass line, exits 1 when a device fails. Tests per matrix row on small made-up sessions.
- [x] Device session, first round, short of the counts (see Spec Change Log) (build session with the operator, not the implementation worker) -- at least 10 scans per device on the Lenovo TB128XU and Galaxy S24 FE, recorded over adb with cube, lighting and a label naming the scramble; of them per device at least 3 one to three moves from solved, 3 in a lighting not used before, 2 with a layer turned during the scan, and one cube brand not used before.
- [x] `docs/evidence/quick-scan-2026-12/free-order-2026-12-07/` -- the copied sessions (no images), `truth.json`, and `README.md` with the tool's tables, the conditions, the replay check per session and the limits; add the folder to the index README.
- [x] PO call (first round: fix and re-record, 2026-12-07; appended to the PRD memlog with `_bmad/scripts/memlog.py`) -- presented with the report; recorded in the PRD memlog through the PRD workflow (`bmad-prd`), not by hand; `sprint-status.yaml` updated.

**Acceptance Criteria:**
- Given the recorded sessions and the truth file, when `scoreFreeOrderSessions` runs, then it reports per device: scans, accepted, wrong accepted, median and range of time to accept, mapper finished and mapper wrong on the same frames, and pass or fail.
- Given a session set with one wrong accepted scan, then the task exits 1 and names the session.
- Given the new sessions in the repository, then `./gradlew spotlessCheck build :app:checkCameraSize :app:checkReleaseSize` and `python3 tools/continuous-session-copy.py check` pass.
- Human gate: the PO reads the report and makes the call (switch release, fix and re-record, or stop).

## Spec Change Log

- 2026-12-07, first round: 19 sessions recorded (8 Lenovo, 11 Galaxy). The operator could not record more, so the round is short of the story's counts: 8 scored scans on the Lenovo, new lighting on one state only, one turned-layer scan with known truth, no new cube brand. Result: the gate fails on the Lenovo (1 wrong accepted scan, the mirror of a cube one move from solved); the Galaxy passes. PO call: fix and re-record. The fix round is separate work; this story stays in progress until the re-record.
- 2026-12-07, second round (after the fix, reader revision 2): 28 sessions in `docs/evidence/quick-scan-2026-12/free-order-2026-12-07-rerecord/` (16 Lenovo, 12 Galaxy), four cubes, states `R`, `R U`, `R U F'` and `R U F' M2 E2 S2`. 0 wrong accepted on both devices; Galaxy 10 of 12 accepted, median 9.7 s, pass; Lenovo 14 of 16, median 16.0 s, which misses the 15 s line. PO call: the Lenovo time is accepted as the minimal device; switch (Story 10.42). The round is not a full round by the story's counts (no turned layer, no new lighting).
- Scoring rules the worker settled and the PO was told: turned-layer scans count only toward wrong accepted scans; a round with nothing scored fails; a session without truth is unscorable.
- Outside the Code Map: `FreeFaceParityTest` and `MapperDeviationReportMain` also had to learn to skip free-order sessions.

## Design Notes

- The reader names colours from the scan's own centres, so its net is in the fixed centre frame; a scramble applied to the solved cube gives the comparable net without any orientation search. The worker confirms this on the two 10.40 device sessions' nets before relying on it.
- Time to accept uses the frames' sensor times, from the first frame with a face read, so the seconds before the cube enters the view do not count. The report says so.
- The mapper comparison is an offline replay; it is not the mapper running live with its own cues. The report says so.
- If the gate fails, this story stops at the report: the fix round and the re-record are the PO's decision.

## Verification

**Commands:**
- `./gradlew :core:domain:test --tests '*FreeOrder*' --tests '*ContinuousSessionReplay*'` -- expected: all pass.
- `./gradlew spotlessCheck build :app:checkCameraSize :app:checkReleaseSize` -- expected: BUILD SUCCESSFUL.
- `python3 tools/continuous-session-copy.py check` -- expected: exit 0.

**Environment:** work only in the worktree `/mnt/e/Dynamic/IndFun/Cubentia-10-41`. `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`. The implementation worker does not touch connected devices and leaves the device, evidence and PO tasks unticked. No commit, no push.
