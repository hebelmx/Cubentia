---
title: 'GH #498 Quick Scan debug tooling and parity-check follow-ups'
type: 'chore'
created: '2026-12-03'
status: 'in-progress'
review_loop_iteration: 0
followup_review_recommended: false
baseline_revision: '8eeacb12fa015fb4c7579365f82c8130ea0ae94f'
context: []
warnings: ['multiple-goals', 'oversized']
deferred: []
---

<intent-contract>

## Intent

**Problem:** GitHub #498 carries developer-tooling gaps: the PC-versus-app mapper comparison cannot prove which deviation causes which difference or that each deviation alone is not worse, its Python versions are unpinned and its keep verdicts rest on synthetic sessions; the debug timing line and its parser can drift; fps reads low across a pause; obsolete recorder action items carry no reason; two tracked reader outputs are stale.

**Approach:** Add a test-only switch per labelled deviation and use it to check labels and score each verdict alone; add a decisive D4 synthetic session; replay the committed real-phone sessions per deviation and record what they prove and do not prove; tie the timing line to its parser; exclude analysis pauses from fps; write traceable resolutions; regenerate the two reader outputs.

## Boundaries & Constraints

**Always:** Developer tooling only: with no switch set the `ContinuousFaceletMapper` makes exactly the decisions it makes on main (every existing expected difference, golden and replay unchanged; committed real sessions replay identically on main and on this branch). Release runtime behaviour unchanged. Every Gradle command uses `--no-daemon`. Evidence under `docs/evidence/gh-498/` with a short README. Obsolete-item reasons only from commits, SCPs or documents.

**Never:** Revert or change a deviation's verdict behaviour in the mapper (a worse score is reported, not fixed). Edit planning artifacts other than `resolution:` lines of the obsolete items in `sprint-status.yaml`; edit `_bmad/` or `.claude/skills/`; delete tracked files. Out of scope: issue-411-deferred-i401-early-twist-variant, issue-409-deferred-inlier-flags-nearest-cell, issue-409-deferred-overlay-types-in-release, issue-414-deferred-double-copy-while-recording, issue-415-deferred-debug-recording-full-frame. No devices or emulators.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Switch off one deviation | Parity sessions, mapper with only X at mapper.py behaviour | X's labelled entries stop differing (any that cannot is listed explicitly with its overlapping cause and checked) | A mislabelled entry fails the test naming it |
| Score one deviation | Evidence sessions, current mapper vs mapper with only X off, labels.json truth | Current mapper has no more wrong stickers and reaches the true outcome whenever the switched mapper does | Failure names X and the session |
| Paused span | Frames, idle gap above the pause threshold, frames | fps counts analysed time only; line format unchanged | Skipped frames and slow analysis are not pauses |
| Timing line drift | Producer format changes | A test on the producer or the parser side fails | n/a |

</intent-contract>

## Code Map

- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` -- deviation sites: `CubeFragment.addObs` (I402 cap), `attachBySharedEdge` contradiction guard (D4), `updateFragmentObservations` (D1 withhold/skip; I401 `lineTwist`), `tryMergePending` (D3), `normalizeLogAwbInPlace` (D2, two callers), `filterPlausibleQuads` (I434), cue code (E3, E8); I432 is `ContinuousColorModel.whiteReferencedHueDistance`. Class has a public no-arg constructor that must stay.
- `_bmad-output/planning-artifacts/research/technical-continuous-facelet-scan-2026-11-24/pc_spike/mapper.py` -- read-only reference behaviour per switch (`_attach_by_shared_edge` ~l.498-560, `_update_fragment_observations` l.564-670, `_try_merge_pending` l.673-800, cue l.956).
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/evaluation/continuous/MapperParityReplayTest.kt` -- compares replay with `Fixtures/continuous/mapper-parity/expected-differences.json`; verdict scoring `notWorse`/`scores`; `SESSION_COUNT`, `VERDICT_DEVIATIONS`.
- `core/domain/src/evaluation/kotlin/.../evaluation/continuous/ContinuousSessionReplay.kt` -- `replay(dir)` builds the mapper; needs an injectable mapper (evaluation is a separate compilation: `internal` main symbols are visible only to `test`).
- `Fixtures/continuous/README.md` l.80-95, `tools/mapper-parity/export_deviation_sessions.py` -- unpinned `--with`; exporter of part (b) scenarios (add the D4 one here). Fixture size gate `:checkFixtureSize`.
- `docs/evidence/quick-scan-2026-12/**` -- 44 numbers-only real-phone sessions (read-only); README gives the truth net for the `R F L U R F` recordings (no labels.json there).
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousStageTimings.kt` -- `Span.body()` fps; release creates none. Tests: `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousStageTimingsTest.kt`.
- `app/src/testDebug/kotlin/dev/cubentia/app/ScanDiagnosticsTimingLineTest.kt`, `core/domain/src/evaluation/kotlin/.../quickscan/QuickScanMeasurement.kt`, `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/QuickScanMeasurementTest.kt` -- copied regex.
- `core/domain/build.gradle.kts` l.100-240 -- `exportKotlinStickerReads`, `evaluateMatrix`, `generateSyntheticSessions` (precedent for an on-demand JavaExec on the test classpath).
- `_bmad-output/implementation-artifacts/sprint-status.yaml` -- obsolete recorder items (`issue-318-*`, `issue-329-*`, `issue-330-*`, `epic-10-deferred-10.28-*recorder*`, others closed by Story 10.35) with `status: done` and no `resolution:`; `planning-artifacts/sprint-change-proposal-2026-11-26-retire-recorder.md`.

## Tasks & Acceptance

**Execution:**
- `ContinuousFaceletMapper.kt`, `ContinuousColorModel.kt` -- add an `internal` deviation-switch set (empty by default) for D1-D4, I401, I402, I432, I434, E3, E8, each restoring mapper.py behaviour at its site -- lets tests attribute and score each deviation.
- `ContinuousSessionReplay.kt`, `MapperParityReplayTest.kt` -- injectable mapper; per-switch test that labelled entries go stale; per-deviation not-worse test against truth; negative test that a wrong label is caught.
- `tools/mapper-parity/export_deviation_sessions.py`, `Fixtures/continuous/mapper-parity/`, `expected-differences.json`, mapper KDoc, `Fixtures/continuous/README.md` -- add a synthetic D4 session on which one of current/switched reaches the true outcome and the other does not; pin `opencv-python-headless==5.1.0` and `numpy==2.5.5` in both documented commands; record a pinned regeneration check.
- `core/domain` on-demand report task -- replay every committed real session with each verdict deviation switched off, report differing frames/fields and truth scores where the truth net applies; save to `docs/evidence/gh-498/` with README naming which of D1-D4, I401, I402 are exercised and confirmed and which lack real data.
- `ContinuousStageTimings.kt` + test -- exclude idle gaps above a documented pause threshold from the fps span.
- `ScanDiagnosticsTimingLineTest.kt`, `QuickScanMeasurementTest.kt` (+ one shared real-line fixture, declared as a test input) -- replace the copied regex: the producer test pins the emitted line, the parser test parses that same line.
- `sprint-status.yaml` -- add a traceable `resolution:` line to each recorder item Story 10.35 closed as obsolete.
- `docs/spikes/oq-8-recognition-matrix.md`, `docs/evidence/10-23/kotlin-reads.json` -- rerun `evaluateMatrix` and `exportKotlinStickerReads`, review the drift, commit, note its cause in evidence.

**Acceptance Criteria:**
- Given no switch, when `:core:domain:test` and the real-session comparison against main run, then mapper decisions are identical to main.
- Given the documented uv commands, when run with the pins, then regeneration of the existing parity sessions changes only `buildCommit` (or the evidence records why it could not be run).
- Given the regenerated outputs, when their commands run again, then the tree stays clean.
- Given the branch, when `./gradlew --no-daemon spotlessCheck build` runs, then it passes.

## Spec Change Log

## Review Triage Log

## Design Notes

Switches are a constructor argument rather than a test copy of the mapper, so the tested code is the shipped code. The pause rule uses idle time between one frame's end and the next frame's start, so no engine wiring is needed and slow analysis is never mistaken for a pause.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL
- `./gradlew --no-daemon :core:domain:test --tests '*MapperParityReplayTest'` -- expected: pass
- `./gradlew --no-daemon :core:domain:evaluateMatrix :core:domain:exportKotlinStickerReads` then `git status` -- expected: clean after commit
