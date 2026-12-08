---
title: 'Story 10.41 fix round: the free-order reader must not settle a mirror pair on weak evidence'
type: 'bugfix'
created: '2026-12-07'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '3ace2122549a1c43a017e310560bc9307f3be9b6'
context:
  - '{project-root}/_bmad-output/implementation-artifacts/epic-10-context.md'
  - '{project-root}/_bmad-output/implementation-artifacts/spec-10-41-device-recordings-and-the-po-call-for-the-free-order-reader.md'
  - '{project-root}/docs/evidence/quick-scan-2026-12/free-order-2026-12-07/README.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** On the Lenovo the reader accepted the mirror of a cube one move from solved. Two legal cubes fit the stickers; a two-face vote of 3 against 1 chose the wrong one and the cube was accepted on that single decode. The three winning votes came from dark reads of a uniform face that lay midway between red and orange (colour margins -0.4, -0.6, -1.2) and were taken for the wrong face.

**Approach:** Two rules, in the Python reference and the Kotlin reader alike. (1) A two-face frame votes only when both of its reads are clearly coloured (colour margin of the read at least 5). (2) When a decode is unique only because of votes, that is, without votes more than one legal cube fits, the same cube must come out of 3 decodes in a row before it is accepted. Then the first-round recordings are scored again with the fixed reader on the PC.

## Boundaries & Constraints

**Always:** Python and Kotlin give the same decodes: the golden file and the simulated comparison are regenerated and stay at 0 differences. A scan that does not need votes decodes and accepts exactly as before, at the same frame. The first-round recordings and their `decodes.jsonl` stay as recorded. Every number in the evidence says whether it comes from the device or from a replay on the PC.

**Never:** No tuning against the single failing recording beyond the two rules. No correction of stickers, no new cue or screen change, no change to the mapper or to which build uses which reader. No claim that the device gate passes: that needs the re-record.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| The failing recording | `20261207-124558-lenovo-tb128xu` replayed | the mirror cube is not accepted at any frame | N/A |
| Weakly coloured vote | two-face frame where either read has colour margin under 5 | the frame casts no vote | N/A |
| Unique only by votes | one legal cube with votes, more than one without | accepted on the third consecutive decode with the same cube; a different cube or a non-unique decode restarts the count | N/A |
| Unique without votes | one legal cube with or without votes | accepted as before (the two-colour rule still applies) | N/A |
| Other first-round recordings | the 17 other sessions with truth, replayed | no wrong accept; each is accepted right or not accepted within the recording | recordings end at the device's accept, so a delayed accept shows as not accepted and is reported as such |
| Older recordings | the 56 in-repo mapper-era sessions | same decodes and accepts as before the fix, unless a vote was dropped by rule 1; every change listed | N/A |

</frozen-after-approval>

## Code Map

- `tools/quick-scan-freeface-spike/freeface.py` -- the reference: touch votes and the accept rule; `export_golden.py`, `export_sim.py`, `resynth.py`, `README.md` (method and measured results).
- `core/domain/src/main/.../recognition/freeface/FreeFaceAssembler.kt` -- `touchVotes` L445-500 (`minVotes`, `VOTE_MAJORITY`), `search` L503, `FreeFaceDecode.Legal` (`alternatives`, `fixedFaces`, `colorMargin`); `FreeFaceScan.kt` -- `FreeFaceAcceptance.accept` L72-82 (streak for two-colour patterns).
- `core/domain/src/test/resources/freeface/python-decodes.jsonl`, `FreeFaceParityTest`, `FreeFaceSimulation(.Test)`, task `compareFreeFaceSimulation` -- parity guards.
- `core/domain/src/evaluation/.../freeface/FreeOrderGate.kt` -- the scoring report; it reads the device's accept from `decodes.jsonl`.
- `core/domain/src/main/.../continuous/session/ContinuousSession.kt` -- `SessionDecode` (a decode line); `FreeOrderSessionCheck` compares recorded decodes with a replay.
- Scratch investigation (not in the repository): `/tmp/claude-1000/s/804868014627/scratchpad/fix-1041/` -- variant `D` in `spike/freeface.py` (env `FFVAR`), `diag.out`, `table.out`, `simtable.out`. Use as a starting point; re-measure, do not copy numbers.

## Tasks & Acceptance

**Execution:**
- [x] `freeface.py` -- rule 1 (per-read colour margin, threshold 5, as one named constant) and rule 2 (the decode reports whether it is unique without votes; 3 consecutive equal decodes), README updated with the rules and re-measured results.
- [x] `FreeFaceAssembler.kt`, `FreeFaceScan.kt` -- the same two rules; `FreeFaceDecode.Legal` carries what rule 2 needs; unit tests per matrix row.
- [x] `python-decodes.jsonl`, `FreeFaceParityTest`, `compareFreeFaceSimulation` -- regenerated; 0 differences on the in-repo sessions and on at least 500 simulated scans, near-solved cubes included.
- [x] `FreeOrderGate.kt` (+ tests) -- beside the device's result, a column for the current reader replayed on the same frames (accepted right, wrong, or not within the recording), and the replay check labelled as expected to differ for sessions recorded before a reader change.
- [x] `docs/evidence/quick-scan-2026-12/free-order-2026-12-07/README.md` -- a dated section: the fix, the replayed scores, the simulated cost, and what is not proven.
- [x] `deferred-work.md` -- what the fix does not cover (see Design Notes).

**Acceptance Criteria:**
- Given the failing recording, when it is replayed through Python and Kotlin, then neither accepts the mirror cube.
- Given the 18 first-round sessions with truth, when replayed, then 0 are accepted wrong.
- Given the simulated near-solved scans, then wrong accepts do not rise against the baseline and the accepted count and median time are reported beside the baseline.
- Given `./gradlew spotlessCheck build :app:checkCameraSize :app:checkReleaseSize`, then it passes with Kover at or above 80%.
- Human gate: a short re-record on both devices after merge (near-solved cubes first); the PO then makes the 10.41 call.

## Design Notes

- Measured before the spec, on the Python reference (to be confirmed by the worker): rule 1 alone removes the failing accept at almost no cost (1 accept lost in 850 simulated near-solved scans, none delayed) but leaves 3 simulated wrong accepts; rule 2 removes those. Both together: 0 wrong in 850; accepts within the recording 715 to 639; near-solved median time 8.9 s to 11.0 s. Scrambled cubes do not use votes and are unchanged.
- Not proven: that the failing scan, or the three right scans that now need more decodes, accept the right cube when scanning goes on; recordings end at the device's accept. Only the re-record shows it.
- Not covered: wrong votes that are stable and well coloured; the threshold 5 rests on three reads of one session.

## Review Triage Log

Three reviewers (blind, edge case, verification gap) on the diff since the baseline, 2026-12-07. 12 patched, 13 rejected, 0 deferred.

| # | Finding | Verdict | Route | Evidence |
|---|---------|---------|-------|----------|
| 1 | Writer's `readerRevision` stamp has no test (gap; blind) | medium | patch | Filed evidence: deleting the writer line passed every test. Assertion added in `ContinuousSessionWriterTest`. |
| 2 | `replayFreeFace` exit decision runs in no test (gap) | medium | patch | Moved to `FreeFaceReplay.failingDifferences`, three cases asserted. |
| 3 | "0 differing ... (expected to differ)" contradicts itself (edge) | low | patch | Seen in the report on 11 sessions; wording fixed. |
| 4 | Parity streak assertion fails on a vote-unique two-colour pattern with negative margin (edge; blind) | medium | patch | The assertion demanded acceptance at 3 where the two-colour rule holds to 4; relaxed, and a scan test added for the combined case. |
| 5 | Inexact sessions counted in the PC replay like exact ones (edge) | low | patch | Cell and section now say inexact. |
| 6 | A wrong accept in the PC replay is not prominent (blind) | low | patch | Bold line at the head of the report; exit code stays on the device result. |
| 7 | README does not say what rule 1 adds over rule 2 (blind) | medium | patch | Every table gives rule 2 alone the same result as both; reason written, marked as not proven. |
| 8 | Rule 2's three decodes are not independent evidence (blind) | medium | patch | True: reads accumulate, so the rule is close to a delay; written into both READMEs and `deferred-work.md`. |
| 9 | Fixed faces going up under rule 1 left unexamined (blind) | medium | patch | Examined: dropping weak votes lets the rest reach the majority; in one older session a face is then probably fixed wrongly, and in the failing recording rule 1 drops three right votes at one decode. No accept changes. Written as a limit. |
| 10 | 34 against 36 simulation sources unexplained (blind) | low | patch | Explained; which two are missing was not established and the README says so. |
| 11 | Evidence README table hand-shaped (blind) | low | patch | Regenerated report pasted as printed. |
| 12 | `deferred-work.md` cited an app test that did not exist (blind) | low | patch | Now names the test added in row 1. |
| 13 | Earlier-revision sessions exempt from the replay check; pin their difference counts (edge x2; blind) | false | reject | The current reader's decodes on all 19 first-round sessions are pinned by `python-decodes.jsonl` through `FreeFaceParityTest`; an unintended change fails there. |
| 14 | A session of a newer revision is treated as an earlier one (edge) | low | reject | Only an older checkout reading newer evidence; the label says "another revision". |
| 15 | Alternating vote-unique cubes never accept (edge) | false | reject | Not accepting is the safe outcome the intent asks for; the cue is a known limit in `deferred-work.md`. |
| 16 | NaN colour margin still votes (edge) | false | reject | No path was shown that gives a non-finite Lab value. |
| 17 | Stale seven-column SCANS file gives an index error (edge) | low | reject | Developer-only, fixed by regenerating; a guard adds a branch. |
| 18 | Stale golden file gives an index error (edge) | low | reject | Same as 17. |
| 19 | `export_sim.py --sample` on an old export (edge) | low | reject | Same as 17. |
| 20 | `compare_golden.py` reads a missing eighth field as 0 (blind) | low | reject | The Kotlin side is strict and is the guard in the build. |
| 21 | Python applies rule 1 only with named colours (edge; gap) | low | reject | Named colours are the reference configuration and the only one parity covers; the other switch is a spike leftover. |
| 22 | Nothing forces `REVISION` to go up with a rule change (blind) | low | reject | A missed bump fails `FreeOrderSessionTest` loudly on recordings of that revision. |
| 23 | Rule-alone numbers not reproducible from the repository; scratch path in the spec (blind) | low | reject | The fix is to edit this spec or add a switch to the reference for one measurement. |
| 24 | Require new two-face frames between counted decodes (blind) | maybe-false | reject | A new accept rule, outside the approved two; the limit is recorded (row 8) for the PO. |
| 25 | Re-record checklist lacks the cue and the 15 s check (blind) | low | reject | The re-record is the human gate; both points go into the request to the operator. |

## Verification

**Commands:**
- `./gradlew :core:domain:test --tests '*FreeFace*' --tests '*FreeOrder*'` -- expected: all pass.
- `./gradlew :core:domain:compareFreeFaceSimulation --args='SCANS.jsonl'` -- expected: 0 differences.
- `./gradlew spotlessCheck build :app:checkCameraSize :app:checkReleaseSize` -- expected: BUILD SUCCESSFUL.

**Environment:** work only in the worktree `/mnt/e/Dynamic/IndFun/Cubentia-10-41` (branch `fix/10-41-mirror-pair-accept`). `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`. Do not touch connected devices. No commit, no push.
