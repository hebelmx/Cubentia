---
title: 'Smooth low-chroma transition in ContinuousColorModel.whiteReferencedHueDistance (GH #432)'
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

**Problem:** `ContinuousColorModel.whiteReferencedHueDistance` switches abruptly at `cx < 6.0 || cp < 6.0` from Euclidean `(a, b)` distance (`sqrt(0.35 * dL^2 + da^2 + db^2)`) to hue-weighted distance (`sqrt(0.25 * dL^2 + (1.80 * dHue)^2 + (0.22 * dRad)^2)`), creating a ~42-unit discontinuity for slightly tinted white stickers (`cx >= 6.0`) aligned in hue with a saturated prototype (such as yellow or blue). This drops the margin below `UnreadSlot.MIN_PER_CELL_MARGIN` (8.0) in the per-cell branch (stalling tinted white stickers as `BelowMargin`) and shrinks the squared-cost penalty in the 48-cell balanced solver (risking mislabeling white stickers as saturated colors).

**Approach:** Replace the hard `cx < 6.0 || cp < 6.0` branch with a continuous blend keyed on `min(cx, cp)` across `[6.0, 20.0]` transitioning smoothly from Euclidean `(a, b)` distance at `<= 6.0` to hue-weighted distance at `>= 20.0`, catalogue the deliberate deviation (`I432`) in `Fixtures/continuous/mapper-parity/expected-differences.json` and `ContinuousFaceletMapper` KDoc, and add JVM unit tests covering continuity and tinted-white margins.

## Boundaries & Constraints

**Always:**
- Keep `isWhiteProto == true` behavior identical: `sqrt(0.35 * dL^2 + da^2 + db^2)`.
- Keep `min(cx, cp) <= 6.0` identical to Euclidean `sqrt(0.35 * dL^2 + da^2 + db^2)` (avoiding division by zero at `cx == 0.0` or `cp == 0.0`).
- Keep `min(cx, cp) >= 20.0` identical to the existing hue-weighted formula `sqrt(0.25 * dL^2 + (1.80 * dHue)^2 + (0.22 * dRad)^2)`.
- Keep the transition over `min(cx, cp) in [6.0, 20.0]` strictly continuous (no jump at 6.0 or 20.0) and deterministic on pure JVM (`:core:domain`).
- Keep `MapperParityReplayTest` green: catalogue `I432` in `Fixtures/continuous/mapper-parity/expected-differences.json` and document `**I432**` in `ContinuousFaceletMapper` KDoc (and update `differences` only if any parity session actually shifts, verifying Kotlin is not worse against truth labels).
- Keep S1–S7 stress tests (54/54, 0 wrong), pastel cube tests, `ContinuousColorModelTest`, and `ContinuousSessionReplayTest` passing.

**Never:**
- Do not modify `StickerClassifier.deltaE` or Guided Scan color classification.
- Do not modify `UnreadSlot` thresholds or `ContinuousFaceletMapper`'s balanced/per-cell solver logic.
- Do not modify `pc_spike/mapper.py` or regenerate parity fixtures.
- Do not change behavior for saturated stickers where both `cx >= 20.0` and `cp >= 20.0`.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| White prototype | `isWhiteProto = true`, any `lab`/`proto` | `sqrt(0.35 * dL^2 + da^2 + db^2)` unchanged | No error expected |
| Zero or sub-threshold chroma | `isWhiteProto = false`, `min(cx, cp) <= 6.0` (including `cx == 0.0` or `cp == 0.0`) | Exact Euclidean `sqrt(0.35 * dL^2 + da^2 + db^2)` | No NaN / division by zero |
| Continuity across `cx = 6.0` | `whiteProto = (90,0,0)`, `yellowProto = (85,-5,60)`, `cx` steps across `5.99 -> 6.00 -> 6.01` | Distance changes smoothly by `< 0.5` across `5.99 -> 6.01` (no cliff) | No error expected |
| Continuity across `cp = 6.0` | `whiteProto = (90,0,0)`, saturated `lab`, `proto` chroma `cp` steps across `5.99 -> 6.00 -> 6.01` | Distance changes smoothly by `< 0.5` across `5.99 -> 6.01` | No error expected |
| Continuity across `min(cx, cp) = 20.0` | `min(cx, cp)` steps across `19.99 -> 20.00 -> 20.01` | Distance changes smoothly by `< 0.5` across `19.99 -> 20.01`; at `>= 20.0` matches exact hue-weighted formula | No error expected |
| Slightly warm white vs yellow | `white = (90,0,0)`, `yellow = (85,-5,60)`, `lab = (89,-0.6,7.0)` (`cx ≈ 7.03`) | `dist(YELLOW) - dist(WHITE) >= 8.0` (`UnreadSlot.MIN_PER_CELL_MARGIN`) | No error expected |
| Slightly cool white vs blue | `white = (90,0,0)`, `blue = (45,10,-55)`, `lab = (88,1.2,-7.0)` (`cx ≈ 7.10`) | `dist(BLUE) - dist(WHITE) >= 8.0` (`UnreadSlot.MIN_PER_CELL_MARGIN`) | No error expected |
| Saturated webcam Red vs Orange | `ContinuousColorModelTest` webcam glare/shadow samples (`min(cx, cp) >= 20.0` or blended) | All orange samples closer to orange than red, and vice versa | No error expected |

</intent-contract>

## Code Map

- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousColorModel.kt` (lines 94–123) -- `whiteReferencedHueDistance`: currently hard-branches on `if (cx < 6.0 || cp < 6.0)` to return Euclidean distance vs hue-weighted distance. Only production caller is `ContinuousFaceletMapper.kt:1452`.
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` (lines 41–84, 1450–1517) -- Class KDoc enumerating catalogued parity deviations (`**D1**`..`**I1037**`, verified by `MapperParityReplayTest`) and `solveGlobalColorsAndNet` calling `whiteReferencedHueDistance`.
- `Fixtures/continuous/mapper-parity/expected-differences.json` -- Catalogue of deviations from `pc_spike/mapper.py` (`deviations` array and `differences` array) enforced by `MapperParityReplayTest`.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousColorModelTest.kt` -- Unit tests for `ContinuousColorModel` including `whiteReferencedHueDistance`.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousStressScenariosTest.kt` -- S1–S7 stress scenarios and pastel cube tests.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/evaluation/continuous/MapperParityReplayTest.kt` -- Golden parity test comparing Kotlin mapper against `pc_spike/mapper.py` snapshots and checking KDoc cataloguing.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/evaluation/continuous/ContinuousSessionReplayTest.kt` -- Story 10.34 `frames.jsonl` golden replay test (`Fixtures/continuous/synthetic-complete-v1` and `synthetic-partial-v1`).

## Tasks & Acceptance

**Execution:**
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousColorModel.kt` -- Replace the hard `cx < 6.0 || cp < 6.0` branch in `whiteReferencedHueDistance` with a linear blend keyed on `min(cx, cp)` over `[6.0, 20.0]` (`LOW_CHROMA_MIN = 6.0`, `LOW_CHROMA_MAX = 20.0`), returning pure Euclidean when `cMin <= 6.0`, pure hue-weighted when `cMin >= 20.0`, and `(1.0 - w) * dEuc + w * dHueDist` with `w = (cMin - 6.0) / 14.0` in between -- Eliminates the 42-unit discontinuity at `cx/cp = 6.0` while preserving exact behavior at `<= 6.0` and `>= 20.0`.
- `Fixtures/continuous/mapper-parity/expected-differences.json` -- Catalogue deliberate deviation `I432` in `deviations` (and update `differences` if any parity session shifts) -- Keeps parity deviation tracking accurate per `#411` / `MapperParityReplayTest`.
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` -- Document `**I432**` in the class KDoc deviation list -- Required by `MapperParityReplayTest` (`catalogue ids missing from the ContinuousFaceletMapper KDoc`).
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousColorModelTest.kt` -- Add unit tests for every I/O matrix row: continuity across `cx = 6.0`, `cp = 6.0`, and `min(cx, cp) = 20.0`; zero-chroma safety; warm-tinted white vs yellow margin `>= 8.0`; cool-tinted white vs blue margin `>= 8.0`; exact match with hue-weighted formula for `min(cx, cp) >= 20.0` -- Prevents regression of the cliff and proves healthy margins for tinted white stickers.

**Acceptance Criteria:**
- Given a white prototype `(90, 0, 0)` and saturated yellow `(85, -5, 60)` or blue `(45, 10, -55)` prototype, when `whiteReferencedHueDistance` is evaluated across `cx` or `cp` stepping through `6.0` and `20.0`, then the distance varies continuously with no discontinuous jump and slightly warm/cool white stickers (`cx ≈ 7.0`) maintain margin `>= 8.0` to the saturated prototype.
- Given the full `:core:domain` test suite including S1–S7 stress tests, pastel cube tests, `MapperParityReplayTest`, and `ContinuousSessionReplayTest`, when `./gradlew spotlessCheck :core:domain:test` runs, then all tests pass with 0 wrong stickers and exact parity cataloguing.

## Spec Change Log

## Review Triage Log

### 2026-11-28 — Review pass
- verdicts: 6 findings — high 0, medium 1, low 5, false 0, maybe-false 0 (edge-case-hunter: 0, verification-gap: 0, blind-hunter: 6; intent-alignment: descriptive, Reading A implemented)
- findings:
  - `[medium]` `[patch]` Missing `#411` parity verdict (`verdict`/`reason`/`evidence`) for `I432` in `expected-differences.json` and missing `"I432"` in `MapperParityReplayTest.REQUIRED_DEVIATIONS` — patched by adding `"verdict": "keep"`, `"reason"`, and `"evidence": [{"session": "pyspike-d4-pastel-strong-cast-v1", "trueOutcome": "COMPLETE"}]` to `I432` and adding `"I432"` to `REQUIRED_DEVIATIONS` so automated `notWorse` and evidence-bite checks enforce it.
  - `[low]` `[patch]` Untested `cp = 20.0` boundary in `ContinuousColorModelTest.kt` — patched by adding continuity assertions for `cp` stepping across `19.99 -> 20.00 -> 20.01`.
  - `[low]` `[patch]` Interior linear blend formula and exact `cMin == 20.0` boundary not pinned in `ContinuousColorModelTest.kt` — patched by asserting exact hue-weighted equality at `cx == 20.0` and `cp == 20.0`, and exact midpoint linear blend `(0.5 * dEuc + 0.5 * dHueDist)` at `cMin = 13.0`.
  - `[low]` `[patch]` Zero-only `(whiteA, whiteB)` in new tests — patched by adding a cast-shifted `(whiteA, whiteB) = (8.0, -12.0)` case verifying midpoint blend and warm-white margin `>= UnreadSlot.MIN_PER_CELL_MARGIN`.
  - `[low]` `[patch]` Unconditional `dEuc` computation on the saturated fast path (`!isWhiteProto && cMin >= LOW_CHROMA_MAX`) — patched by deferring `weightedEuclideanLabDistance` so it is only computed when `isWhiteProto`, `cMin <= LOW_CHROMA_MIN`, or in the blend region `cMin < LOW_CHROMA_MAX`.
  - `[low]` `[patch]` Stale `ContinuousFaceletMapper` class KDoc summary (`all six are kept`) and imprecise `Euclidean (a, b) distance` wording — patched by updating the KDoc summary to include `I432` (`all seven are kept`), adding `(verdict: keep; ...)` to `**I432**`, and clarifying `weighted Euclidean Lab distance`.

## Design Notes

Linear blend over `cMin = min(cx, cp) in [6.0, 20.0]`:
```kotlin
val cMin = min(cx, cp)
if (cMin <= LOW_CHROMA_MIN) {
    return dEuc
}
val dHueDist = sqrt(0.25 * dL * dL + (1.80 * dHue) * (1.80 * dHue) + (0.22 * dRad) * (0.22 * dRad))
if (cMin >= LOW_CHROMA_MAX) {
    return dHueDist
}
val w = (cMin - LOW_CHROMA_MIN) / (LOW_CHROMA_MAX - LOW_CHROMA_MIN)
return (1.0 - w) * dEuc + w * dHueDist
```
For the issue's concrete example (`lab = (89, -0.6, 7.0)`, `cx = 7.026`, `yellowProto = (85, -5, 60)`, `cp = 60.21`):
- `dEuc ≈ 53.24`, `dHueDist ≈ 11.87`, `w = (7.026 - 6.0) / 14.0 ≈ 0.0733`.
- Blended `dist(YELLOW) ≈ 50.21`, `dist(WHITE) ≈ 7.05`, margin `≈ 43.16 >> 8.0`.
- Balanced solver squared cost delta: `50.21^2 - 7.05^2 ≈ 2471` (vs `91` before), removing the wrong-sticker reassignment hazard.

## Verification

**Commands:**
- `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk && ./gradlew spotlessApply && ./gradlew spotlessCheck :core:domain:test --max-workers=2` -- expected: BUILD SUCCESSFUL, all `:core:domain` tests (including `ContinuousColorModelTest`, `ContinuousStressScenariosTest`, `ContinuousSavedCalibrationTest`, `MapperParityReplayTest`, `ContinuousSessionReplayTest`) pass.

## Auto Run Result

- **Summary:** Replaced the hard `cx < 6.0 || cp < 6.0` cutoff in `ContinuousColorModel.whiteReferencedHueDistance` with a linear blend keyed on `min(cx, cp)` over `[6.0, 20.0]` (`LOW_CHROMA_MIN = 6.0`, `LOW_CHROMA_MAX = 20.0`), transitioning continuously from weighted Euclidean Lab distance to hue-weighted distance while preserving exact behavior at `<= 6.0` and `>= 20.0`. Catalogued deliberate deviation `I432` with a `#411` `keep` verdict in `expected-differences.json`, `ContinuousFaceletMapper` KDoc, and `MapperParityReplayTest.REQUIRED_DEVIATIONS`.
- **Files changed:**
  - `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousColorModel.kt` -- Smooth `[6.0, 20.0]` linear blend in `whiteReferencedHueDistance` with deferred `weightedEuclideanLabDistance`.
  - `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` -- Documented `**I432**` (`verdict: keep`) in the class KDoc deviation catalogue and updated the summary count.
  - `Fixtures/continuous/mapper-parity/expected-differences.json` -- Catalogued `I432` (`deliberate: true`, `verdict: keep`, evidence `pyspike-d4-pastel-strong-cast-v1`) and recorded the two frame-107 parity improvements (`net`, `conflictedSlots`).
  - `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousColorModelTest.kt` -- Added regression unit tests covering `isWhiteProto`, zero/boundary chroma, continuity across `cx`/`cp` at `6.0` and `20.0`, exact midpoint linear blend, cast-shifted `(whiteA, whiteB)`, and warm/cool white margins `>= 8.0`.
  - `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/evaluation/continuous/MapperParityReplayTest.kt` -- Added `"I432"` to `REQUIRED_DEVIATIONS`.
  - `_bmad-output/implementation-artifacts/spec-gh-432-white-hue-distance-cliff.md` -- Issue-keyed implementation spec and review record.
- **Review findings breakdown:** 6 findings total (0 high, 1 medium, 5 low, 0 false, 0 maybe-false); all 6 patched in place, 0 deferred, 0 rejected.
- **Follow-up review recommendation:** `false` (patched counts by verdict: 0 high, 1 medium, 5 low; below first-pass threshold of >= 1 high or >= 2 medium).
- **Verification performed:**
  - `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk && ./gradlew spotlessCheck :core:domain:test --max-workers=2 --console=plain` -- `BUILD SUCCESSFUL` (all `:core:domain` tests passed including `ContinuousColorModelTest`, `ContinuousStressScenariosTest` S1–S7 + pastel, `ContinuousSavedCalibrationTest`, `MapperParityReplayTest`, and `ContinuousSessionReplayTest`).
- **Residual risks:**
  - Only `:core:domain:test` and `spotlessCheck` were run in this worker; full-repo `./gradlew spotlessCheck build` should run before opening/merging the PR.
  - Physical-device Quick Scan lighting/tint behavior is verified indirectly via JVM unit tests, synthetic S1–S7/pastel scenarios, and parity/golden replays; live camera device verification remains an optional follow-up check.
