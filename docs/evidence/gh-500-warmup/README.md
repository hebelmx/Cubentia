# GH #500 evidence: first method solve while the release warm-up still runs

Measured 2026-12-03 20:18–20:25 CST on the Lenovo TB128XU. **The Galaxy S24 FE was not measured**: it was locked
at every check, so nothing was installed or started on it.

## Question and method

The release app starts the method-solve warm-up (Story 15.4, `MethodSolveWarmUp`) once the solver is ready and never
waits for it. Earlier runs ([`../15-4/`](../15-4/README.md)) waited for it before timing. Here the same harness,
`MethodSolveBenchmarkActivity`, runs two arms:

- **join** (default, no extra): the warm-up completes, then the solves are timed;
- **overlap** (`--ez joinWarmUp false`): the warm-up is started and the first timed solve begins at once.

The overlap arm is named `nojoin` in `samples.csv` and in the `## run` headers of the raw log. An overlap sample with
a `warm-up-note` line or `warmUpRunningAtStart=false` on its first solve must be discarded; none of the 75 was.

Per sample: `am force-stop`, `logcat -c`, `am start -W --activity-multiple-task -n
com.exxerpro.cubentia/dev.cubentia.app.solver.MethodSolveBenchmarkActivity --es kind <K> --es mode cold --ei index <i>
--ei count 3 [--ez joinWarmUp false]`, wait for `done`, keep the `MethodSolveBenchmark` lines.
`--activity-multiple-task` keeps the harness in its own task, so finishing it never returns to the app's own screens.
25 processes per method and arm (150 in all), `index` 0, 10, …, 240, seed 20261127; both arms solve the same cubes,
back to back, with the arm order alternating from one index to the next, and the methods interleaved. Before each run
the device had to be awake, unlocked, and showing its launcher or the harness. Solves run without a deadline.

## Revision and build

- Base revision `8d9f6b92` plus this change to the harness (branch `chore/issue-500-warmup-overlap`); the app's
  production code is unchanged.
- `./gradlew --no-daemon spotlessCheck build :app:assembleBenchmark`: BUILD SUCCESSFUL. Any harness edit after the
  measured APK was built is comment-only (KDoc).
- Benchmark APK SHA-256
  `cd7d1e742a1c4bfc36e63094f554e27fdcb731dd214cd5ac6b57c85fd501b6bf` (R8, not debuggable), installed with
  `adb install -r`, dexopt `verify` at install (no AOT or profile).
- The debug APK that was installed before was pulled first and put back afterwards with `install -r` (same SHA-256
  on the device as before; app data kept), then the app was force-stopped.

## Devices and conditions

- Lenovo TB128XU (`HA1S28MM`), Android 13, 8 CPUs. USB powered, battery 60 % throughout, battery status 4
  (not charging), battery 28.1 → 30.3 °C, thermal status 0, power save off. About 1.1 GB memory available, about
  1.2 GB swap in use. Load average (1-minute) 0.53 before the set; during it the recorded samples ramped up from 1.05 at the first
  one to a peak of 4.94 (3.5–4.9 from `index` 50 on); 4.01 after.
- Galaxy S24 FE `SM-S721U1` (wireless adb): locked (`deviceLocked=1`, dozing) at about 20:10, before the Lenovo set,
  and at 20:25, after it, and still at 20:28. On battery, 40 %, 26.7–27.0 °C. Not measured
  ([`galaxy-s24fe-conditions.txt`](galaxy-s24fe-conditions.txt)).

## Results, Lenovo TB128XU, benchmark build (ms; p95 nearest-rank)

Every one of the 450 timed solves ended `Solved`, with the same move count in both arms (move counts are only in the
raw log, `moves=`; `samples.csv` has the outcome without them); no `warm-up-note` line.

| Method | Sample | Arm | n | Median | p95 | Max | > 3 s |
| --- | --- | --- | --- | --- | --- | --- | --- |
| BEGINNER | 1st solve | join | 25 | 120 | 205 | 241 | 0 |
| BEGINNER | 1st solve | **overlap** | 25 | 1052 | 1198 | 1290 | 0 |
| BEGINNER | 2nd solve | join | 25 | 62 | 161 | 176 | 0 |
| BEGINNER | 2nd solve | overlap | 25 | 64 | 161 | 175 | 0 |
| BEGINNER | 3rd solve | join | 25 | 68 | 180 | 276 | 0 |
| BEGINNER | 3rd solve | overlap | 25 | 68 | 177 | 268 | 0 |
| BEGINNER | warm-up itself | join | 25 | 1089 | 1104 | 1108 | 0 |
| BEGINNER | warm-up itself | overlap | 25 | 961 | 1095 | 1131 | 0 |
| TWO_LOOK | 1st solve | join | 25 | 39 | 134 | 143 | 0 |
| TWO_LOOK | 1st solve | **overlap** | 25 | 1008 | 1093 | 1110 | 0 |
| TWO_LOOK | 2nd solve | join | 25 | 35 | 124 | 128 | 0 |
| TWO_LOOK | 2nd solve | overlap | 25 | 36 | 125 | 129 | 0 |
| TWO_LOOK | 3rd solve | join | 25 | 31 | 138 | 237 | 0 |
| TWO_LOOK | 3rd solve | overlap | 25 | 31 | 140 | 234 | 0 |
| TWO_LOOK | warm-up itself | join | 25 | 1092 | 1107 | 1126 | 0 |
| TWO_LOOK | warm-up itself | overlap | 25 | 971 | 1060 | 1086 | 0 |
| FULL_OLL_PLL | 1st solve | join | 25 | 77 | 177 | 182 | 0 |
| FULL_OLL_PLL | 1st solve | **overlap** | 25 | 1028 | 1165 | 1177 | 0 |
| FULL_OLL_PLL | 2nd solve | join | 25 | 68 | 158 | 163 | 0 |
| FULL_OLL_PLL | 2nd solve | overlap | 25 | 69 | 158 | 163 | 0 |
| FULL_OLL_PLL | 3rd solve | join | 25 | 62 | 169 | 268 | 0 |
| FULL_OLL_PLL | 3rd solve | overlap | 25 | 62 | 170 | 262 | 0 |
| FULL_OLL_PLL | warm-up itself | join | 25 | 1090 | 1105 | 1113 | 0 |
| FULL_OLL_PLL | warm-up itself | overlap | 25 | 975 | 1054 | 1060 | 0 |

The BEGINNER, TWO_LOOK and FULL_OLL_PLL warm-up rows are the same warm-up (always TWO_LOOK on its fixed scramble),
split by the method timed in that process.

### The overlap (overlap arm, 1st solve)

The warm-up was still running at the start of all 75 first solves.

| Method | Ran together, median / p95 / max (ms) | Share of the 1st solve, median (min) | Warm-up still running when the 1st solve ended | 1st solve, overlap minus join on the same cube, median / max (ms) |
| --- | --- | --- | --- | --- |
| BEGINNER | 958 / 1088 / 1128 | 92 % (82 %) | 1 of 25 | +917 / +1092 |
| TWO_LOOK | 969 / 1058 / 1085 | 99 % (89 %) | 4 of 25 | +935 / +1051 |
| FULL_OLL_PLL | 973 / 1051 / 1058 | 96 % (85 %) | 0 of 25 | +917 / +1016 |

Where the warm-up outlived the first solve it ran into the 2nd solve by at most 25 ms (5 of 75).
Preparation (`prepared,nanos=`) was alike in both arms (median 216–257 ms).

## Conclusion

- **Over 3 s on the Lenovo TB128XU, benchmark build:** 0 of 25 first solves per method with the overlap
  (BEGINNER 0, TWO_LOOK 0, FULL_OLL_PLL 0; 0 of 75), and 0 of 75 with the join. Max 1.29 s, well inside the 3 s
  release deadline.
- **Galaxy S24 FE:** not measured, no counts.
- A first method solve that starts together with the warm-up overlaps nearly all of it and costs about 1.0 s
  (median) instead of 0.04–0.12 s after a finished warm-up.
- Cross-session comparison only: this session had no arm without a warm-up. The overlap figures are close to the
  no-warm-up first solves measured on 2026-11-27 on another revision (medians 1.07–1.14 s, max 1.31 s,
  [`docs/benchmarks.md`](../../benchmarks.md)). That does not show how much an early tap gains or loses from the
  warm-up on one build under the same conditions.
- The warm-up itself finished somewhat sooner when a real solve ran beside it (median 961–975 ms against
  1089–1092 ms). Why was not investigated.
- No solve was over 3 s, so there is nothing here to raise with the product owner on this device.

## Limits

- One device, one quiet set of about 7 minutes, USB powered, power save off.
- The action item asked for a busy Galaxy. No busy-device condition was measured, and no product-owner waiver of it
  is recorded.
- The Galaxy S24 FE is unmeasured. So is the Galaxy Tab S7 FE, the slower tablet, where the warm-up alone took about
  3.1 s on 2026-11-27 and a busy set without a warm-up had 22 of 75 first solves over 3 s; these Lenovo numbers say
  nothing about it.
- Zero offset is the largest overlap the harness can make, but not necessarily the worst cost, because the
  concurrent `SolveCube` is not run. In the app the warm-up starts just before the Kociemba
  `SolveCube` and a method tap comes after Solution Playback appears, so part of the warm-up
  is already done by then. UI work during the tap is not reproduced.
- Times are the `SolveByMethod` call, not tap-to-screen. Random legal cubes, no *Learning* or *Learned* Algorithms.

## Files

- `lenovo-bench-raw.log`: the harness's logcat lines, one `## run` header per process (arm, method, index).
- `lenovo-bench-conditions.txt`: install state before, during and after; battery, thermal, power save, memory and
  load snapshots.
- `samples.csv`: every timed sample
  (`set,arm,kind,run,index,ordinal,millis,outcome,warmup_running_at_start,warmup_running_at_end,together_millis,warmup_millis,prepared_millis`).
- `galaxy-s24fe-conditions.txt`: read-only lock and battery observations of the unmeasured Galaxy S24 FE.
- `measure.sh`: the measurement driver, `bash docs/evidence/gh-500-warmup/measure.sh <serial> <prefix>` after
  `:app:assembleBenchmark`; it writes under the git-ignored `build/gh500/`. This copy finds the repository root
  itself; the run used the same script with the worktree path written in.
- `analyze.py`: raw log to `samples.csv` and the summary figures,
  `python3 -I docs/evidence/gh-500-warmup/analyze.py <raw log> <set name> <output csv>`. This copy also compares
  move counts between the arms; the CSV it writes is unchanged.
