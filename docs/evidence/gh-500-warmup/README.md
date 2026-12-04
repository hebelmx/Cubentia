# GH #500 evidence: first method solve while the release warm-up still runs

Measured 2026-12-03 on the Lenovo TB128XU (20:18–20:25 CST) and on the Galaxy S24 FE: without added load
(22:11–22:14 CST) and under synthetic CPU load (22:15–22:23 CST). **No solve was over 3 s in any set** (0 of 1350
timed solves, of which 0 of 225 first solves with the overlap).

Product-owner decision, 2026-12-03 (recorded on GH #500): for action item
`epic-15-retro-15-4-measure-release-warm-up-overlap` the Galaxy S24 FE is accepted in place of the Galaxy Tab S7 FE
the item names. **The Tab S7 FE remains unmeasured.** The item's "busy" Galaxy was met with synthetic CPU load, which
is not the kind of busy tablet recorded on 2026-11-27.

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
25 processes per method and arm (150 per set), `index` 0, 10, …, 240, seed 20261127; both arms solve the same cubes,
back to back, with the arm order alternating from one index to the next, and the methods interleaved. The busy set
(`measure.sh ... busy`) first starts one endless `yes > /dev/null` process per CPU (10 on the S24 FE, each bounded
by `timeout 1500`), waits 60 s, runs the same 150 processes, and then kills them. Before each run
the device had to be awake, unlocked, and showing its launcher or the harness. Solves run without a deadline.

## Revision and build

- Base revision `8d9f6b92` plus this change to the harness (branch `chore/issue-500-warmup-overlap`); the app's
  production code is unchanged.
- `./gradlew --no-daemon spotlessCheck build :app:assembleBenchmark`: BUILD SUCCESSFUL. Any harness edit after the
  measured APK was built is comment-only (KDoc).
- Benchmark APK (R8, not debuggable), installed with `adb install -r`, dexopt `verify` at install (no AOT or
  profile). Lenovo set: SHA-256 `cd7d1e742a1c4bfc36e63094f554e27fdcb731dd214cd5ac6b57c85fd501b6bf`. Both Galaxy sets:
  SHA-256 `a9f47bc85b8fe93af4b71171700554584507d7ec7337fcadc02313493b3bc1ff`, rebuilt from the same sources as the
  Lenovo one (the harness differs only by the comment edits above; it is not the byte-identical file).
- On each device the APK installed before (Lenovo: a debug build; Galaxy: a non-debuggable one) was pulled first and
  put back afterwards with `install -r` (same SHA-256 on the device as before; app data kept), then the app was
  force-stopped. Galaxy restored SHA-256: `30c017c212ad58a731faf0369c4a08eec22b8b716defac26b8fd5b6a37f4c4de`.

## Devices and conditions

- Lenovo TB128XU (`HA1S28MM`), Android 13, 8 CPUs. USB powered, battery 60 % throughout, battery status 4
  (not charging), battery 28.1 → 30.3 °C, thermal status 0, power save off. About 1.1 GB memory available, about
  1.2 GB swap in use. Load average (1-minute) 0.53 before the set; during it the recorded samples ramped up from 1.05 at the first
  one to a peak of 4.94 (3.5–4.9 from `index` 50 on); 4.01 after.
- Galaxy S24 FE `SM-S721U1` (wireless adb), Android 17 (build fingerprint in the raw logs), 10 CPUs. At the first
  attempt (about 20:10–20:28 CST) it was locked and nothing was installed or started on it
  ([`galaxy-s24fe-conditions.txt`](galaxy-s24fe-conditions.txt)). Measured later the same evening. In both sets:
  USB powered (battery status 2, charging), **power save on**, about 2.4–2.6 GB memory available.
  - `s24fe`, no added load ([conditions](s24fe-bench-conditions.txt)): battery 35 %, 28.9 → 33.7 °C, thermal
    status 0. **The 1-minute load average was about 18 even without added load** (18.2–19.0); why was not
    investigated, so this is not a verified idle device.
  - `s24fe-busy`, 10 `yes` processes ([conditions](s24fe-busy-bench-conditions.txt)): battery 34 → 32 % although on
    USB, 35.3 → **42.8 °C**, thermal status 0 in the snapshot before and **2 at the end** (as logged by the 150
    harness processes: 0 in 16, 1 in 37, 2 in 97); load average 24.5 before, 24.8–35.5 in the samples, 31.0 after.
    The driver reported 0 `yes` processes left after the set.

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

In the tables of all three sets, the BEGINNER, TWO_LOOK and FULL_OLL_PLL warm-up rows are the same warm-up (always TWO_LOOK on its fixed scramble),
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

## Results, Galaxy S24 FE, benchmark build (ms; p95 nearest-rank)

Both sets: all 150 processes reached `done`, all 450 timed solves ended `Solved` with the same move count in both
arms, no `warm-up-note` line, and the warm-up was still running at the start of all 75 overlap first solves.

### Without added load (`s24fe`)

| Method | Sample | Arm | n | Median | p95 | Max | > 3 s |
| --- | --- | --- | --- | --- | --- | --- | --- |
| BEGINNER | 1st solve | join | 25 | 28 | 49 | 58 | 0 |
| BEGINNER | 1st solve | **overlap** | 25 | 342 | 387 | 408 | 0 |
| BEGINNER | 2nd solve | join | 25 | 16 | 39 | 44 | 0 |
| BEGINNER | 2nd solve | overlap | 25 | 16 | 40 | 43 | 0 |
| BEGINNER | 3rd solve | join | 25 | 18 | 46 | 66 | 0 |
| BEGINNER | 3rd solve | overlap | 25 | 17 | 45 | 65 | 0 |
| BEGINNER | warm-up itself | join | 25 | 286 | 298 | 302 | 0 |
| BEGINNER | warm-up itself | overlap | 25 | 332 | 355 | 360 | 0 |
| TWO_LOOK | 1st solve | join | 25 | 10 | 34 | 35 | 0 |
| TWO_LOOK | 1st solve | **overlap** | 25 | 335 | 376 | 379 | 0 |
| TWO_LOOK | 2nd solve | join | 25 | 9 | 31 | 35 | 0 |
| TWO_LOOK | 2nd solve | overlap | 25 | 10 | 30 | 37 | 0 |
| TWO_LOOK | 3rd solve | join | 25 | 8 | 33 | 57 | 0 |
| TWO_LOOK | 3rd solve | overlap | 25 | 8 | 33 | 57 | 0 |
| TWO_LOOK | warm-up itself | join | 25 | 285 | 291 | 292 | 0 |
| TWO_LOOK | warm-up itself | overlap | 25 | 326 | 353 | 354 | 0 |
| FULL_OLL_PLL | 1st solve | join | 25 | 20 | 46 | 46 | 0 |
| FULL_OLL_PLL | 1st solve | **overlap** | 25 | 321 | 387 | 392 | 0 |
| FULL_OLL_PLL | 2nd solve | join | 25 | 17 | 40 | 40 | 0 |
| FULL_OLL_PLL | 2nd solve | overlap | 25 | 18 | 39 | 40 | 0 |
| FULL_OLL_PLL | 3rd solve | join | 25 | 16 | 42 | 65 | 0 |
| FULL_OLL_PLL | 3rd solve | overlap | 25 | 15 | 42 | 66 | 0 |
| FULL_OLL_PLL | warm-up itself | join | 25 | 287 | 292 | 292 | 0 |
| FULL_OLL_PLL | warm-up itself | overlap | 25 | 312 | 350 | 364 | 0 |

| Method | Ran together, median / p95 / max (ms) | Share of the 1st solve, median (min) | Warm-up still running when the 1st solve ended | 1st solve, overlap minus join on the same cube, median / max (ms) |
| --- | --- | --- | --- | --- |
| BEGINNER | 331 / 354 / 360 | 93 % (83 %) | 2 of 25 | +313 / +350 |
| TWO_LOOK | 325 / 352 / 353 | 99 % (91 %) | 8 of 25 | +317 / +346 |
| FULL_OLL_PLL | 311 / 350 / 363 | 96 % (83 %) | 1 of 25 | +303 / +360 |

Where the warm-up outlived the first solve (11 of 75) it ran into the 2nd solve by at most 6 ms. Preparation
(`prepared,nanos=`) was alike in both arms (median per method and arm 72–77 ms).

### Synthetic CPU load, one `yes` per CPU (`s24fe-busy`)

| Method | Sample | Arm | n | Median | p95 | Max | > 3 s |
| --- | --- | --- | --- | --- | --- | --- | --- |
| BEGINNER | 1st solve | join | 25 | 121 | 232 | 322 | 0 |
| BEGINNER | 1st solve | **overlap** | 25 | 840 | 1401 | 1527 | 0 |
| BEGINNER | 2nd solve | join | 25 | 72 | 168 | 209 | 0 |
| BEGINNER | 2nd solve | overlap | 25 | 68 | 251 | 864 | 0 |
| BEGINNER | 3rd solve | join | 25 | 64 | 175 | 214 | 0 |
| BEGINNER | 3rd solve | overlap | 25 | 60 | 580 | 842 | 0 |
| BEGINNER | warm-up itself | join | 25 | 850 | 1162 | 1184 | 0 |
| BEGINNER | warm-up itself | overlap | 25 | 764 | 1028 | 1076 | 0 |
| TWO_LOOK | 1st solve | join | 25 | 36 | 176 | 179 | 0 |
| TWO_LOOK | 1st solve | **overlap** | 25 | 798 | 1197 | 1643 | 0 |
| TWO_LOOK | 2nd solve | join | 25 | 28 | 135 | 144 | 0 |
| TWO_LOOK | 2nd solve | overlap | 25 | 34 | 171 | 198 | 0 |
| TWO_LOOK | 3rd solve | join | 25 | 25 | 168 | 560 | 0 |
| TWO_LOOK | 3rd solve | overlap | 25 | 31 | 464 | 738 | 0 |
| TWO_LOOK | warm-up itself | join | 25 | 862 | 1107 | 1184 | 0 |
| TWO_LOOK | warm-up itself | overlap | 25 | 788 | 1220 | 1239 | 0 |
| FULL_OLL_PLL | 1st solve | join | 25 | 62 | 178 | 183 | 0 |
| FULL_OLL_PLL | 1st solve | **overlap** | 25 | 841 | 1542 | 1575 | 0 |
| FULL_OLL_PLL | 2nd solve | join | 25 | 51 | 140 | 165 | 0 |
| FULL_OLL_PLL | 2nd solve | overlap | 25 | 55 | 286 | 311 | 0 |
| FULL_OLL_PLL | 3rd solve | join | 25 | 49 | 150 | 790 | 0 |
| FULL_OLL_PLL | 3rd solve | overlap | 25 | 72 | 574 | 781 | 0 |
| FULL_OLL_PLL | warm-up itself | join | 25 | 871 | 1122 | 1126 | 0 |
| FULL_OLL_PLL | warm-up itself | overlap | 25 | 795 | 1121 | 1132 | 0 |

| Method | Ran together, median / p95 / max (ms) | Share of the 1st solve, median (min) | Warm-up still running when the 1st solve ended | 1st solve, overlap minus join on the same cube, median / max (ms) |
| --- | --- | --- | --- | --- |
| BEGINNER | 764 / 1027 / 1075 | 89 % (59 %) | 0 of 25 | +733 / +1313 |
| TWO_LOOK | 774 / 1100 / 1219 | 99 % (61 %) | 9 of 25 | +766 / +1467 |
| FULL_OLL_PLL | 794 / 1120 / 1131 | 96 % (63 %) | 3 of 25 | +757 / +1392 |

Where the warm-up outlived the first solve (12 of 75) it ran into the 2nd solve by at most 138 ms, and in 3 processes
into the 3rd by at most 36 ms. Preparation was alike in both arms (median per method and arm 168–174 ms).

## Conclusion

First solves over 3 s, benchmark build (none of the 2nd or 3rd solves was over 3 s either):

| Set | BEGINNER overlap / join | TWO_LOOK overlap / join | FULL_OLL_PLL overlap / join | Slowest overlap 1st solve |
| --- | --- | --- | --- | --- |
| Lenovo TB128XU | 0 of 25 / 0 of 25 | 0 of 25 / 0 of 25 | 0 of 25 / 0 of 25 | 1.29 s |
| Galaxy S24 FE, no added load | 0 of 25 / 0 of 25 | 0 of 25 / 0 of 25 | 0 of 25 / 0 of 25 | 0.41 s |
| Galaxy S24 FE, synthetic CPU load | 0 of 25 / 0 of 25 | 0 of 25 / 0 of 25 | 0 of 25 / 0 of 25 | 1.64 s |

- A first method solve that starts together with the warm-up overlaps nearly all of it. Median over the 75 first
  solves, overlap against after a finished warm-up: Galaxy 335 against 21 ms without added load, 827 against 76 ms
  under synthetic load; on the Lenovo about 1.0 s against 0.04–0.12 s per method.
- The slowest solve of all three sets, 1.64 s, leaves 1.36 s under the 3 s release deadline.
- Cross-session comparison only: no session had an arm without a warm-up. On the Lenovo the overlap figures are close
  to the no-warm-up first solves measured on 2026-11-27 on another revision (medians 1.07–1.14 s, max 1.31 s,
  [`docs/benchmarks.md`](../../benchmarks.md)). That does not show how much an early tap gains or loses from the
  warm-up on one build under the same conditions.
- The warm-up itself, run beside a real solve against run alone, was somewhat faster on the Lenovo (median 961–975
  against 1089–1092 ms) and on the loaded Galaxy (764–795 against 850–871 ms), and somewhat slower on the Galaxy
  without added load (312–332 against 285–287 ms). Why was not investigated.
- No solve was over 3 s, so there is no timeout to take to the product owner from these sets.

## Limits

- One session per condition, each 3–9 minutes; all USB powered. Lenovo with power save off; Galaxy with power save on.
- The busy condition is synthetic: CPU-bound `yes` processes, which add no memory, storage or app load. It is not the
  busy tablet of 2026-11-27 and does not reproduce it. The Galaxy set without added load already showed a load average
  of about 18, and the loaded set ended hot (42.8 °C, thermal status 2), so conditions changed during that set.
- **The Galaxy Tab S7 FE, the slower tablet, is unmeasured.** There the warm-up alone took about 3.1 s on 2026-11-27,
  and a busy set without a warm-up had 22 of 75 first solves over 3 s; neither the Lenovo nor the S24 FE numbers say
  anything about it.
- Zero offset is the largest overlap the harness can make, but not necessarily the worst cost, because the
  concurrent `SolveCube` is not run. In the app the warm-up starts just before the Kociemba
  `SolveCube` and a method tap comes after Solution Playback appears, so part of the warm-up
  is already done by then. UI work during the tap is not reproduced.
- Times are the `SolveByMethod` call, not tap-to-screen. Random legal cubes, no *Learning* or *Learned* Algorithms.

## Files

- `lenovo-bench-raw.log`, `s24fe-bench-raw.log`, `s24fe-busy-bench-raw.log`: the harness's logcat lines, one `## run`
  header per process (arm, method, index).
- `lenovo-bench-conditions.txt`, `s24fe-bench-conditions.txt`, `s24fe-busy-bench-conditions.txt`: install state before,
  during and after; battery, thermal, power save, memory and load snapshots.
- `samples.csv`: every timed sample of the three sets, named `lenovo-bench`, `s24fe` and `s24fe-busy` in `set`
  (`set,arm,kind,run,index,ordinal,millis,outcome,warmup_running_at_start,warmup_running_at_end,together_millis,warmup_millis,prepared_millis`).
- `galaxy-s24fe-conditions.txt`: the **earlier attempt**, read-only observations of the then locked Galaxy S24 FE
  (about 20:10–20:29 CST), before it was measured.
- `measure.sh`: the measurement driver, `bash docs/evidence/gh-500-warmup/measure.sh <serial> <prefix> [busy]` after
  `:app:assembleBenchmark`; it writes under the git-ignored `build/gh500/`. This copy finds the repository root
  itself; the Lenovo run used the same script with the worktree path written in, and without the `busy` mode.
- `analyze.py`: raw log to `samples.csv` and the summary figures,
  `python3 -I docs/evidence/gh-500-warmup/analyze.py <raw log> <set name> <output csv>`. This copy also compares
  move counts between the arms; the CSV it writes is unchanged.
