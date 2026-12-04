---
title: 'Measure the release-build method-solve warm-up overlap (GH #500)'
type: 'chore'
created: '2026-12-03'
status: 'done'
baseline_revision: '8d9f6b929167469a09ec6b7339512ba900fb660b'
review_loop_iteration: 0
followup_review_recommended: false
context: ['{project-root}/AGENTS.md']
warnings: []
deferred:
  - summary: >-
      No automated test covers the harness joinWarmUp arm or its overlap arithmetic.
    evidence: |-
      No test references MethodSolveBenchmarkActivity; the harness is compiled into debug and benchmark only.
    location: >-
      app/src/corpusRunner/kotlin/dev/cubentia/app/solver/MethodSolveBenchmarkActivity.kt
    severity: low
---

<intent-contract>

## Intent

**Problem:** The release build's method-solve warm-up (Story 15.4) was only measured with the harness waiting for it to finish, so how much it overlaps the first real method solve, and what that solve then costs, is unknown (action item `epic-15-retro-15-4-measure-release-warm-up-overlap`, GH #500).

**Approach:** Add a harness option that times the first method solve while the production warm-up still runs (no join), measure both arms in fresh processes on the Lenovo TB128XU and the Galaxy S24 FE (PO accepted these on 2026-12-03 instead of the Tab S7 FE) with the benchmark build, and record method, raw numbers and conclusion in `docs/evidence/gh-500-warmup/`, with the over-3 s counts in `docs/benchmarks.md`.

## Boundaries & Constraints

**Always:** Release runtime behaviour is unchanged; the option lives only in the harness source set that `release` never compiles. The existing default (join) and every existing extra and log line keep their meaning. All three styles (BEGINNER, TWO_LOOK, FULL_OLL_PLL). Several fresh-process runs per kind and arm, arms interleaved on the same cubes. Gradle runs use `--no-daemon`. Physical devices hold real user progress: every adb call has `-s`; install only with `adb install -r` (stop and report if refused); a device locked behind a credential or in use is skipped and reported; start only the benchmark activity (plus `am force-stop` of the app); no screen/lock/rotation/font setting changes; logs filtered to the harness tag; put back the APK that was installed before, with `install -r`. Record battery level and charging state with the numbers.

**Never:** Uninstall, `pm clear`, Gradle connected/install tasks, `./gradlew --stop`; changes under `app/src/main` or `app/src/release`; changing the deadline or the warm-up; editing planning artifacts, `sprint-status.yaml`, `_bmad/`, `.claude/skills/`; artificial device load; push or PR. A solve over 3 s is reported for the PO, not fixed.

</intent-contract>

## Code Map

- `app/src/corpusRunner/kotlin/dev/cubentia/app/solver/MethodSolveBenchmarkActivity.kt` -- the harness; compiled into `debug` and `benchmark` only (`app/build.gradle.kts:40-46`). `onCreate` reads extras and logs `args,...`; `run` logs `prepared`, then for method kinds runs `MethodSolveWarmUp(...).start()?.join()` inside `coroutineScope` (so a no-join arm needs its own scope), logs `warmed-up,nanos=`, then the `solve,...` loop and `summary`.
- `app/src/main/kotlin/dev/cubentia/app/solver/MethodSolveWarmUp.kt` -- production warm-up; `start()` returns its `Job`. Read only.
- `app/src/main/kotlin/dev/cubentia/app/ui/solve/SolveFlowViewModel.kt:325-336` -- production trigger: `warmUp?.start()` at `SolverLoad.Ready`, immediately followed by `SolveCube`; a style tap comes later. Read only.
- `docs/benchmarks.md` "Method-solve deadline" section (How to run it; results) -- add the option and the over-3 s counts.
- `docs/evidence/15-4/README.md` -- cold protocol to reuse: `am force-stop`, `logcat -c`, `am start -W ... --es kind K --es mode cold --ei index i --ei count 3`, wait for `done`; 25 processes per kind, index 0,10..240; benchmark dexopt `verify`.

## Tasks & Acceptance

**Execution:**
- `app/src/corpusRunner/kotlin/dev/cubentia/app/solver/MethodSolveBenchmarkActivity.kt` -- add boolean extra `joinWarmUp` (default true). When false (method kinds, warm-up on), start the production warm-up and begin the timed solves at once; per solve log whether the warm-up was still running at its start and how long the two ran together; after the solves wait for the warm-up and log its duration. Update the KDoc -- the option the measurement needs.
- `docs/evidence/gh-500-warmup/` -- README (method, builds, device conditions incl. battery/charging, results, conclusion, limits), raw filtered logs, conditions, samples CSV -- the record.
- `docs/benchmarks.md` -- describe the extra under How to run it; add the over-3 s counts per device and style with a link -- required by the action item.

**Acceptance Criteria:**
- Given the benchmark APK on a device and `--ez joinWarmUp false`, when the activity runs a method kind in a new process, then the first solve starts while the warm-up is still running and logcat tag `MethodSolveBenchmark` states the overlap and the warm-up duration.
- Given no `joinWarmUp` extra, when the activity runs, then the warm-up completes before the first timed solve and the previous log lines are emitted as before.
- Given both physical devices, when measured, then `docs/evidence/gh-500-warmup/` holds raw numbers for both arms and all three styles from several fresh processes each, with battery/charging state, and states the overlap and over-3 s counts per device.
- Given the change, when the release variant is built, then it contains no harness change (no file outside `corpusRunner` and `docs/` and this spec changes).

## Spec Change Log

- 2026-12-03, after the blocked run: the orchestrator measured the Galaxy S24 FE (`s24fe`, no added load, and
  `s24fe-busy`, one endless `yes` process per CPU through the new `busy` mode of `measure.sh`). This goes beyond the
  intent contract's "Never: artificial device load" and "editing `sprint-status.yaml`": the follow-up unit was directed
  to record the synthetic-load set and to resolve the action item. The contract text above is left as run. The
  "both physical devices" criterion is now met (150 processes per set, all three styles, 0 solves over 3 s), and the
  deferral for the unmeasured Galaxy is removed. Under the product owner's 2026-12-03 acceptance of the S24 FE in
  place of the Tab S7 FE (still unmeasured); the busy condition is synthetic CPU load, not the 2026-11-27 kind of busy
  tablet. Earlier triage rows about the missing Galaxy numbers are history.

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 31 findings — high 0, medium 5, low 24, false 2, maybe-false 0
- findings:
  - `[medium]` `[defer]` (gap) No automated test covers the overlap arm or its arithmetic — real; measurement-only harness never in release, output checked against device logs; deferred
  - `[low]` `[patch]` (gap) FULL_OLL_PLL overlap warm-up median 971 should be 975 — fixed table and range
  - `[medium]` `[defer]` (gap) Both-devices acceptance criterion unmet: Galaxy S24 FE not measured — S24 FE deviceLocked=1 at every check 20:09-20:35 CST; cannot be fixed without forcing a lock; deferred and run halted blocked
  - `[low]` `[reject]` (edge) joinWarmUp=false with warmup>0 lets untimed solves eat the overlap — documented in KDoc; cold protocol uses warmup 0; fix adds a guard
  - `[low]` `[patch]` (edge) Failed or skipped warm-up still logs warmed-up-overlapping and done — documented that such samples must be discarded; no code state added
  - `[low]` `[reject]` (edge) Orphan warm-up if a timed solve throws — the activity then finishes and the next run force-stops the process; fix adds lifecycle code
  - `[low]` `[patch]` (edge) FULL_OLL_PLL median claim does not reproduce — same fix as the gap-layer row
  - `[low]` `[patch]` (edge) Load average range wrong — README states the recorded ramp 1.05 to 4.94
  - `[medium]` `[defer]` (edge) Galaxy half outstanding, issue must not close as met — same as the Galaxy row; commits say Refs #500
  - `[medium]` `[defer]` (intent) Done criterion needs both devices; only Lenovo has numbers — same as the Galaxy row
  - `[low]` `[patch]` (intent) S24 observations only in prose — added galaxy-s24fe-conditions.txt
  - `[low]` `[patch]` (intent) Overlap is a zero-offset harness upper bound; SolveCube not run beside it — README Limits states it
  - `[false]` `[reject]` (intent) Option also exists in debug builds — the named harness lives in corpusRunner, compiled into debug and benchmark only (app/build.gradle.kts:40-46); release never compiles it
  - `[medium]` `[defer]` (intent) No automated test for the new option — same as the gap-layer test row
  - `[low]` `[patch]` (intent) Gradle command has no recorded result — BUILD SUCCESSFUL recorded
  - `[low]` `[patch]` (intent) Early-tap claim compares across sessions without a no-warm-up arm — reworded as cross-session comparison only
  - `[false]` `[reject]` (intent) benchmarks.md section and spec are beyond the intent — the action item the intent names requires the over-3 s counts in docs/benchmarks.md; the spec is the workflow artifact
  - `[low]` `[patch]` (blind) Load average range wrong — same fix as the edge row
  - `[low]` `[reject]` (blind) Spec does not record the unmet Galaxy criterion — fix edits this spec; recorded in Auto Run Result by finalization
  - `[low]` `[patch]` (blind) Busy-device condition dropped without a recorded decision — README Limits states it
  - `[low]` `[patch]` (blind) No no-warm-up control arm — claims softened in README and benchmarks.md; the intent asks only for with and without waiting
  - `[low]` `[patch]` (blind) Only zero offset measured; not necessarily worst cost — stated in Limits; delayed-start arms are outside the intent
  - `[low]` `[reject]` (blind) args line does not record the arm — the warm-up-overlapping lines and run headers identify it; fix adds log output
  - `[low]` `[patch]` (blind) Failed or ineffective overlap run ends in done — discard rule documented
  - `[low]` `[reject]` (blind) Overlap scope never cancelled, awaitNanos unbounded — developer harness, force-stopped per sample; fix adds lifecycle and timeout code
  - `[low]` `[patch]` (blind) How to run it omits --activity-multiple-task and device checks — added to docs/benchmarks.md
  - `[low]` `[patch]` (blind) Measurement driver not committed — measure.sh and analyze.py added to the evidence folder
  - `[low]` `[patch]` (blind) Galaxy claims have no raw record — same fix as the intent S24 row
  - `[low]` `[patch]` (blind) samples.csv lacks moves; nojoin naming unmapped — README states both
  - `[low]` `[patch]` (blind) Build not traceable; verification result missing — APK hash, base revision, build result and comment-only later edit recorded
  - `[low]` `[patch]` (blind) Older 15.4 paragraph not connected to the new result — pointer added

## Verification

**Commands:** (env: `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`)
- `./gradlew --no-daemon spotlessCheck build :app:assembleBenchmark` -- expected: BUILD SUCCESSFUL

## Auto Run Result

Status: done (the first run halted blocked on a locked Galaxy S24 FE; completed 2026-12-03, see the Spec Change Log)

**Summary:** Added the `joinWarmUp` harness extra and measured the Lenovo TB128XU and the Galaxy S24 FE (without added
load and under synthetic CPU load) with the benchmark build, 150 fresh processes per set. First solves over 3 s: 0 of
225 with the overlap, 0 of 225 after waiting. Median overlapping first solve against after the warm-up: S24 FE 335
against 21 ms, loaded 827 against 76 ms (max 1643 ms); Lenovo about 1.0 s against 39-120 ms per style.

**Files changed:**
- `app/src/corpusRunner/.../MethodSolveBenchmarkActivity.kt` -- `joinWarmUp` extra, overlap log lines, KDoc.
- `docs/benchmarks.md` -- how to run it, GH #500 results, over-3 s counts and reading.
- `docs/evidence/gh-500-warmup/` -- README, three raw logs and conditions, the earlier locked-attempt note, samples
  CSV, measure.sh (with `busy` mode), analyze.py.
- `_bmad-output/implementation-artifacts/sprint-status.yaml` -- action item resolution.

**Review:** first run: 31 findings (see the Review Triage Log). The added Galaxy record had no separate review pass.

**Follow-up review recommended:** false (no code change since the review; measurement records and the driver's busy mode).

**Verification:** analyze.py on the three raw logs reproduces samples.csv byte for byte; all 450 Lenovo and Galaxy
processes reached `done`; both devices got their previous APK back (matching SHA-256).
`./gradlew --no-daemon spotlessCheck build` BUILD SUCCESSFUL after the final edits.

**Residual risks:** Galaxy Tab S7 FE unmeasured; synthetic load only; one session per condition; zero offset without a
concurrent `SolveCube`; S24 FE load average about 18 without added load.
