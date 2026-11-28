---
title: 'GH-434: recover foreshortened side faces in FaceLatticeFitter and filterPlausibleQuads (B4)'
type: 'bugfix'
created: '2026-11-28'
status: 'done'
baseline_revision: '09472f1f60bc349ecc82ac86ee2666b369a17535'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: []
deferred: []
---

<intent-contract>

## Intent

**Problem:** Four coupled gates drop foreshortened side faces even when the sticker-center detector finds their 3×3 centers: (1) `FaceLatticeFitter.fitOneFace` uses a fixed `0.48 * dMed` lower neighbor bound tied to the global scale `scD`, rejecting a foreshortened face's short-axis neighbors (e.g. `16 px` when `dMed = 40 px`, `0.48 * 40 = 19.2 px`); (2) its basis-vector aspect gate (`2.3`) rejects `40 / 16 = 2.5` before `ProjectiveGeometry.isValidFaceQuad` (`3.2`) runs; (3) its 5-neighbor cap lets 2-step short-axis and cross-edge neighbors push true long-axis basis vectors out of the candidate set; and (4) `ContinuousFaceletMapper.filterPlausibleQuads` discards quads with `area < 0.28 * maxA`, silently dropping steeply foreshortened/skewed side faces after fitting.

**Approach:** In `FaceLatticeFitter.fitOneFace`, decouple the short-axis lower bound by lowering the min-neighbor ratio from `0.48` to `0.35` while keeping `1.65 * dMed` as the upper bound (never recomputing `dMed` from remaining points' `nn1` median), raise the per-point neighbor cap from `5` to `8`, and relax the basis-vector aspect gate from `2.3` to `3.0` (aligned with `isValidFaceQuad`'s `3.2`). In `ContinuousFaceletMapper.filterPlausibleQuads`, lower the relative-area cutoff from `0.28 * maxA` to `0.18 * maxA` (keeping the `2800.0` absolute floor and `quadQuality > 0.0` check) and catalogue the deliberate deviation (`I434`) under `#411` in `ContinuousFaceletMapper` KDoc and `Fixtures/continuous/mapper-parity/expected-differences.json` (refreshing Story 10.34 golden snapshots if and only if mapper replay diffs occur and remain 0-mismatch).

## Boundaries & Constraints

**Always:** Keep `1.65 * dMed` as the upper neighbor bound in `FaceLatticeFitter.fitOneFace`; keep `ProjectiveGeometry.isValidFaceQuad` (`minLen >= 1.15 * dMed`, `maxLen <= 5.4 * dMed`, `maxLen / minLen <= 3.2`) and `2800.0` absolute area floor in `filterPlausibleQuads` intact; preserve 90/90 faces and 90/90 shared edges on `corner-peaks-parity.json`, 54/54 with 0 wrong and 0 transient wrong on S1–S7, 0 label mismatches on `ContinuousSessionReplayTest`, and exact catalogued parity on `MapperParityReplayTest`.

**Never:** Do not replace `dMed` with the remaining points' `nn1` median (which shrinks `dMed` to `d_short` and rejects `d_long`); do not touch `ProjectiveGeometry.sharedEdge` / `sharesEdgeWithAny` (tracked in `#437`), detector peak decoding (`#435`), or planning artifacts / `sprint-status.yaml` / `_bmad/` / `.claude/skills/`.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Front + foreshortened side face (2 faces) | Synthetic 3×3 front face (`d = 40 px`) + adjacent foreshortened side face (`d_short = 16 px`, `d_long = 40 px`), 18 centers | `FaceLatticeFitter.fit` returns 2 valid non-overlapping CW quads sharing an edge | No error expected |
| Two front faces + foreshortened side face (3 faces, `dMed = 40`) | Two near-frontal 3×3 faces (`d = 40 px`) + one foreshortened side face (`d_short = 16 px`, `d_long = 40 px`), 27 centers so `dMed = 40` | `FaceLatticeFitter.fit` returns 3 valid non-overlapping CW quads, including the foreshortened face | No error expected |
| Foreshortened side face with skewed/cross-edge clutter pushing long-axis past rank 5 | Front face (`d = 40 px`) + skewed foreshortened side face (`d_short = 16 px`, `d_long = 40 px`, 2-step & cross-edge neighbors closer than `40 px`) | `FaceLatticeFitter.fit` returns both faces with neighbor cap `8` | No error expected |
| Aspect > 3.0 rejected | Synthetic 3×3 grid with `d_short = 12 px`, `d_long = 40 px` (aspect `3.33 > 3.0` and `minLen = 36 < 1.15 * 40`) alongside front face (`d = 40 px`) | Foreshortened degenerate grid is rejected; only front face fits | No error expected |
| Steeply foreshortened side face in `ContinuousFaceletMapper` | Front face (`14400 px²`) + skewed foreshortened side face (`~3100 px²`, `~0.215 * maxA`, `>= 2800 px²`) sharing an edge | `filterPlausibleQuads` keeps both quads (`lastPlausibleQuadCount == 2`); mapper tracks/attaches the side face | Small clutter quad (`< 2800 px²` or `< 0.18 * maxA`) still rejected |

</intent-contract>

## Code Map

- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/FaceLatticeFitter.kt` -- `fitOneFace` lines 134–144 (neighbor distance range `0.48 * dMed..1.65 * dMed` and `nb.size > 5` cap) and line 176 (basis-vector aspect gate `> 2.3`). Read-only context: `fit()` lines 54–96 (`dMed`/`p75`/`p25` multi-scale loop) and `dLoc` lines 178–180.
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ProjectiveGeometry.kt` -- read-only: `isValidFaceQuad` lines 75–112 (`minLen >= 1.15 * dMed`, `maxLen <= 5.4 * dMed`, `maxLen / minLen <= 3.2`), `quadQuality` lines 193–230 (`minLen >= 18.0`).
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` -- `filterPlausibleQuads` line 665 (`a < 2800.0 || a < 0.28 * maxA`); class KDoc lines 41–84 (catalogued `#411` deviations).
- `Fixtures/continuous/mapper-parity/expected-differences.json` -- `#411` deviation catalogue (`deviations` and `differences` arrays validated by `MapperParityReplayTest`).
- `Fixtures/continuous/synthetic-complete-v1/` and `Fixtures/continuous/synthetic-partial-v1/` -- Story 10.34 golden replay fixtures validated by `ContinuousSessionReplayTest` (contain 8 and 4 frames respectively with real foreshortened quads in `0.236..0.278 * maxA`).
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/FaceLatticeFitterTest.kt` -- unit tests including `corner-peaks-parity.json` (90/90 faces, 90/90 shared edges) and bimodal clutter fallback.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapperTest.kt` -- mapper unit tests.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousStressScenariosTest.kt` -- S1–S7 stress tests (54/54, 0 wrong).
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/evaluation/continuous/ContinuousSessionReplayTest.kt` and `MapperParityReplayTest.kt` -- golden replay and `#411` parity verification suites.

## Tasks & Acceptance

**Execution:**
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/FaceLatticeFitter.kt` -- lower min-neighbor ratio `0.48` → `0.35` (line 138), raise neighbor cap `5` → `8` (line 143), relax basis-vector aspect gate `2.3` → `3.0` (line 176) -- unblocks foreshortened side faces whose short axis is `>= 0.35 * dMed` and aspect is `<= 3.0` without shrinking `dMed`.
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` -- lower relative-area cutoff `0.28 * maxA` → `0.18 * maxA` in `filterPlausibleQuads` (line 665) and document deliberate deviation `**I434**` in class KDoc -- prevents steeply foreshortened/skewed side faces fitted by `FaceLatticeFitter` from being silently dropped downstream.
- `Fixtures/continuous/mapper-parity/expected-differences.json` -- catalogue `I434` in `deviations` and record any resulting compared-field differences in `differences` (after verifying Kotlin is not worse than `mapper.py` on every affected session) -- satisfies `#411` parity governance.
- `Fixtures/continuous/synthetic-complete-v1/` and `Fixtures/continuous/synthetic-partial-v1/` -- if `ContinuousSessionReplayTest` reports snapshot diffs from newly admitted foreshortened quads, refresh golden snapshots via `./gradlew :core:domain:replayContinuousSession --args='--refresh-golden'` and verify 0 label mismatches.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/FaceLatticeFitterTest.kt` -- add unit tests covering all fitter rows of the I/O Matrix (2-face front+foreshortened, 3-face with `dMed = 40`, skewed/cross-edge neighbor-cap > 5 case, and aspect > 3.0 rejection).
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapperTest.kt` -- add unit test verifying `filterPlausibleQuads` admits a steeply foreshortened side face (`~0.215 * maxA`, `>= 2800 px²`) while still rejecting `< 0.18 * maxA` and `< 2800 px²` clutter quads.

**Acceptance Criteria:**
- Given `corner-peaks-parity.json`, when `FaceLatticeFitterTest` runs, then 90/90 faces and 90/90 shared edges are still recovered and all new foreshortened-face tests pass.
- Given S1–S7 stress scenarios (`ContinuousStressScenariosTest`), when run after the changes, then all 7 scenarios pass (S1–S6 reach 54/54 with 0 wrong and 0 transient wrong; S7 detects twist with 0 wrong).
- Given Story 10.34 `ContinuousSessionReplayTest` and `#411` `MapperParityReplayTest`, when run after the changes, then both suites pass with 0 label mismatches and every mapper parity difference catalogued under `I434`.
- Given `./gradlew spotlessApply && ./gradlew spotlessCheck :core:domain:test --max-workers=2`, when run after all edits, then it exits 0.

## Spec Change Log

## Review Triage Log

### 2026-11-28 — Self-review pass
- verdicts: 2 findings — high 0, medium 0, low 1, false 1, maybe-false 0
- findings:
  - `[low]` `[defer]` Pre-existing 7-point 45°-rotated rhombus artifact on an ultra-thin aspect-3.33 grid (`12 × 40`) at `minInliers = 6` — uses `41.76 px` diagonal basis vectors already admitted before #434 (`[0.48 * 40, 1.65 * 40]`), rejected downstream by `sharedEdge`/`attachBySharedEdge`, and rejected by `isValidFaceQuad` at `d_short = 9` (`sinTh < 0.32`).
  - `[false]` `[reject]` Lowering `0.28 * maxA` to `0.18 * maxA` in `filterPlausibleQuads` might admit S5 false quads or regress parity sessions — disproven: S5 false quads are `~2276 px² < 2800.0` (S5 stays 54/54, 0 wrong, 0 transient wrong), and across all 9 `pyspike-*` parity sessions only 1 compared-field diff occurs (`pyspike-d3-regrip-cast-drift-v1` frame 84 cue `TiltAdjacent` → `KeepTurningRealign`, final outcome unchanged: 0 wrong / COMPLETE), catalogued as `I434`.

## Design Notes

- `0.35 * dMed` aligns with `ProjectiveGeometry.isValidFaceQuad`'s `minLen >= 1.15 * dMed` (`1.15 / 3.0 = 0.383`) with a small margin for perspective taper and peak jitter on individual grid steps, while still rejecting tight `9 px` clutter when `dMed = 40 px` (`0.35 * 40 = 14.0 > 9.0`).
- `0.18 * maxA` aligns with the maximum aspect `3.0` combined with realistic 3D corner skew (`sin(theta) >= 0.54`, giving `(1/3.0) * 0.54 = 0.18`), while `a >= 2800.0` continues to reject small background false quads (e.g. S5's ~2276 px² clutter quad).

## Verification

**Commands:**
- `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk && ./gradlew spotlessApply && ./gradlew spotlessCheck :core:domain:test --max-workers=2` -- expected: BUILD SUCCESSFUL, 0 failures (covering `FaceLatticeFitterTest`, `ContinuousFaceletMapperTest`, `ContinuousStressScenariosTest` S1–S7, `ContinuousSessionReplayTest`, `MapperParityReplayTest`).

## Auto Run Result

Status: done

**Summary:** Relaxed the four coupled scale/aspect/neighbor/area gates that dropped foreshortened side faces in `FaceLatticeFitter` (`0.48` → `0.35` min-neighbor ratio keeping `1.65 * dMed` upper bound, `5` → `8` neighbor cap, `2.3` → `3.0` basis-vector aspect gate) and `ContinuousFaceletMapper.filterPlausibleQuads` (`0.28 * maxA` → `0.18 * maxA`, catalogued under `#411` as `I434`). Added unit tests covering every I/O matrix row and refreshed Story 10.34 golden snapshots for the newly admitted foreshortened quads (0 label mismatches).

**Files changed:**
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/FaceLatticeFitter.kt` -- min-neighbor ratio `0.48` → `0.35`, neighbor cap `5` → `8`, basis-vector aspect gate `2.3` → `3.0`.
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` -- relative-area cutoff `0.28 * maxA` → `0.18 * maxA` in `filterPlausibleQuads` and `I434` KDoc entry.
- `Fixtures/continuous/mapper-parity/expected-differences.json` -- catalogued `I434` and the single compared-field diff (`pyspike-d3-regrip-cast-drift-v1` frame 84 cue).
- `Fixtures/continuous/synthetic-complete-v1/{manifest.json,snapshots.jsonl}` and `Fixtures/continuous/synthetic-partial-v1/{manifest.json,snapshots.jsonl}` -- refreshed Story 10.34 golden snapshots (0 label mismatches).
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/FaceLatticeFitterTest.kt` -- added 4 foreshortened-face and aspect-rejection regression tests.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapperTest.kt` -- added `filterPlausibleQuads` foreshortened-area regression test.

**Review findings:** 2 self-review findings (0 high, 0 medium, 1 low deferred pre-existing 7-point rhombus artifact, 1 false rejected). Follow-up review recommended: false (patched counts by verdict: high 0, medium 0, low 0).

**Verification:**
- `./gradlew :core:domain:replayContinuousSession --args='--refresh-golden' --max-workers=2` -- BUILD SUCCESSFUL (`synthetic-complete-v1`: 6/6 faces, 54/54 committed, 0 diffs, 0 label mismatches; `synthetic-partial-v1`: 5/6 faces, 46/54 committed, 0 diffs, 0 label mismatches).
- `./gradlew spotlessApply --max-workers=2 && ./gradlew spotlessCheck :core:domain:test --max-workers=2` -- BUILD SUCCESSFUL (all `:core:domain` tests passed, including `FaceLatticeFitterTest` 90/90 faces & 90/90 shared edges, S1–S7 54/54 with 0 wrong, `ContinuousSessionReplayTest`, and `MapperParityReplayTest`).

**Residual risks:** Pre-existing 7-point diagonal rhombus fit on ultra-thin aspect-3.33 synthetic grids at `minInliers = 6` (rejected downstream by shared-edge checks); real-device foreshortened side-face recall remains to be validated on physical clips alongside `#435`/`#437` and Story 10.37.
