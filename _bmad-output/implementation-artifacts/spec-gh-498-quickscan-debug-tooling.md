---
title: 'GH #498 Quick Scan debug tooling and parity-check follow-ups'
type: 'chore'
created: '2026-12-03'
status: 'done'
review_loop_iteration: 0
followup_review_recommended: true
baseline_revision: '8eeacb12fa015fb4c7579365f82c8130ea0ae94f'
context: []
warnings: ['multiple-goals', 'oversized']
deferred:
  - summary: >-
      The part (a) parity exporter still documents the unpinned uv command.
    evidence: |-
      pc_spike/export_parity_sessions.py docstring says unpinned; the file is a planning artifact this run may not edit. Fixtures/continuous/README.md pins both commands.
    location: >-
      _bmad-output/planning-artifacts/research/technical-continuous-facelet-scan-2026-11-24/pc_spike/export_parity_sessions.py
    severity: low
  - summary: >-
      Recorded real-phone sessions do not confirm the D2, D3, D4 and I401 keep verdicts and give no data for I402; a PO decision or new labelled clips are needed.
    evidence: |-
      docs/evidence/gh-498/README.md table: scored sessions better/same/worse D2 1/6/1, D3 3/7/4, D4 0/6/3, I401 2/5/1; I402 differs on none of 44; D1 has one scored session. No verdict was changed.
    location: >-
      docs/evidence/gh-498/real-session-deviations.md
    severity: medium
  - summary: >-
      The D2 keep verdict has no synthetic evidence that D2 decides on its own since I405.
    evidence: |-
      MapperParityReplayTest "only D2 changes nothing when switched alone on its evidence sessions"; a new deciding session or a verdict change is needed.
    location: >-
      Fixtures/continuous/mapper-parity/expected-differences.json
    severity: medium
  - summary: >-
      The regenerated recognition matrix no longer supports its hand-written release recommendations (guided all-device median 31.3 s MET to 60.2 s MISSED).
    evidence: |-
      commit 0df3a7e5 added logs without regenerating; the recommendations are hand-written and unchanged.
    location: >-
      docs/spikes/oq-8-recognition-matrix.md
    severity: medium
  - summary: >-
      The regenerated Kotlin sticker reads are much worse since Story 10.21 and the evaluations built on them were not re-run.
    evidence: |-
      self correct 558 to 450 of 648; all 60 held-out corner faces fail the saved-calibration match. evaluation.md and evaluation-10-20.md were not re-evaluated.
    location: >-
      docs/evidence/10-23/kotlin-reads.json
    severity: medium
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

### 2026-12-03 — Review pass
- verdicts: 36 findings — high 0, medium 10, low 19, false 7, maybe-false 0
- findings:
  - `[false]` `[reject]` Intent: test switches live in src/main — with an empty set every branch reduces to main; replays of main and branch are byte-identical (docs/evidence/gh-498/README.md).
  - `[low]` `[reject]` Intent: no automated comparison against main — existing goldens and the exact expected-difference list pin behaviour; a cross-revision test needs machinery out of proportion.
  - `[low]` `[defer]` Intent: part (a) exporter still unpinned — real; the file is a planning artifact, deferred.
  - `[low]` `[reject]` Intent: no CI staleness check for fixtures — the action item asks only for the pin.
  - `[low]` `[reject]` Intent: D2 and some D4 entries go stale only jointly — overlaps are declared in alsoCausedBy and checked, as the spec matrix allows.
  - `[false]` `[reject]` Intent: switches added beyond the named labels (I405, I432, I434, E3, E8) — each has listed differences, so a per-deviation label check needs its switch.
  - `[medium]` `[defer]` Intent: D2 solo not-worse score compares identical replays — real and pinned by test; deferred (D2 has no deciding evidence).
  - `[low]` `[reject]` Intent: 60-variant D4 search not committed — grid is described in the evidence README and the decisive session itself is committed and tested.
  - `[low]` `[reject]` Intent: real-session report is on demand and does not rerun the detector — it is recorded evidence, which the intent accepts; committed sessions carry no images.
  - `[low]` `[patch]` Intent: KDoc and catalogue verdicts omit the real-data caveat — added a not-confirmed sentence to D2, D3, D4 and I401.
  - `[false]` `[reject]` Intent: fps fixed without the 10.33 condition — the invocation intent lists the item in scope.
  - `[false]` `[reject]` Intent: one 10.35-closed item has no resolution — epic-10-context-drift was re-pointed by SCP 2026-11-26 4.5, not closed as obsolete.
  - `[medium]` `[defer]` Intent: regenerated outputs change materially and dependants were not reconciled — real; deferred.
  - `[false]` `[reject]` Edge: empty replay aborts the report — every committed session has read frames; a loud failure on other input is correct.
  - `[low]` `[reject]` Edge: wrong root silently scores nothing — the Gradle task passes the fixed root and the report header states the scored count; a guard adds a branch.
  - `[medium]` `[patch]` Edge: another switch that alone stops an entry is not detected (D3/D4 overlap) — label check now requires it in alsoCausedBy; entries updated; negative case added.
  - `[low]` `[defer]` Edge: part (a) exporter docstring unpinned — same as the intent row; deferred.
  - `[medium]` `[patch]` Blind: a joint entry label is never shown necessary — assert on all-minus-own with a negative case.
  - `[medium]` `[defer]` Blind: unconfirmed real-data verdicts have no tracked follow-up — deferred for the orchestrator; sprint-status action items may not be added here.
  - `[low]` `[patch]` Blind: verdict text overstates evidence — same caveat sentences as the intent row.
  - `[low]` `[reject]` Blind: 60-variant search not reproducible — the claim is a disclosed selection note; committing a search tool is more than a direct correction.
  - `[low]` `[patch]` Blind: new D4 manifest buildCommit predates its scenario — stated in the evidence README.
  - `[medium]` `[defer]` Blind: D2 evidence gap pinned rather than closed — deferred with the D2 entry.
  - `[low]` `[patch]` Blind: stale catalogue notes and test comments — corrected.
  - `[low]` `[reject]` Blind: report omits I434, E3, E8 — they carry no verdict and the item concerns the verdicts.
  - `[low]` `[patch]` Blind: report says columns and omits the scoring limit — wording fixed, sentence added, report regenerated.
  - `[low]` `[reject]` Blind: report has hard-coded truth and no staleness check — dated on-demand evidence; guards would add code.
  - `[low]` `[reject]` Blind: pause rule hides removed time and slightly raises fps per segment — bias is one frame interval per pause; the line format is deliberately unchanged.
  - `[false]` `[reject]` Blind: shared fixture weakens analyzer parsing — the first fixture line asserts non-zero analyzer percentiles 25/29/30.
  - `[medium]` `[defer]` Blind: regenerated matrix contradicts hand-written conclusions — deferred (PO text).
  - `[medium]` `[defer]` Blind: reader regression has no follow-up — deferred.
  - `[low]` `[reject]` Blind: deliberate deviations without switches — they have no labelled differences, so there is no label to check.
  - `[medium]` `[patch]` Gap: joint entry own label never required — same fix as the blind row.
  - `[medium]` `[patch]` Gap: D2 switch at the merge call unobserved — added MapperMergeAwbSwitchTest.
  - `[low]` `[patch]` Gap: SESSION_COUNT comment stale — corrected.
  - `[false]` `[reject]` Gap: generated data omitted from the review diff — omitted on purpose for size; the parity tests replay the new session and the reader task reproduces kotlin-reads.json.

## Design Notes

Switches are a constructor argument rather than a test copy of the mapper, so the tested code is the shipped code. The pause rule uses idle time between one frame's end and the next frame's start, so no engine wiring is needed and slow analysis is never mistaken for a pause.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL
- `./gradlew --no-daemon :core:domain:test --tests '*MapperParityReplayTest'` -- expected: pass
- `./gradlew --no-daemon :core:domain:evaluateMatrix :core:domain:exportKotlinStickerReads` then `git status` -- expected: clean after commit

## Auto Run Result

Status: done

**Summary:** Added test-only deviation switches with per-label and per-verdict checks, a decisive synthetic D4 session, pinned exporter versions, an on-demand real-session deviation report, a shared timing-line fixture, pause-aware debug fps, 12 obsolete-item resolutions and two regenerated reader outputs. Real-session confirmation of the keep verdicts is a gap.

**Files changed:**
- `core/domain/src/main/.../continuous/MapperDeviation.kt`, `ContinuousFaceletMapper.kt`, `ContinuousColorModel.kt` -- internal switches, none set in production; KDoc.
- `core/domain/src/evaluation/.../ContinuousSessionReplay(Main).kt` -- injectable mapper.
- `core/domain/src/test/.../MapperParityReplayTest.kt`, `MapperDeviationReplay.kt`, `MapperDeviationReportMain.kt`, `MapperMergeAwbSwitchTest.kt`, `QuickScanMeasurementTest.kt` -- checks, report, parser side of the timing fixture.
- `core/domain/build.gradle.kts`, `app/build.gradle.kts` -- report task; fixture declared as test input.
- `app/src/camera/continuous/.../ContinuousStageTimings.kt` and two testDebug files -- pause-aware fps; producer side of the timing fixture.
- `Fixtures/continuous/**`, `Fixtures/diagnostics/quick-scan-timing-run-lines.txt`, `tools/mapper-parity/export_deviation_sessions.py` -- D4 session, catalogue, pins, fixture.
- `_bmad-output/implementation-artifacts/sprint-status.yaml` -- resolution lines.
- `docs/evidence/gh-498/`, `docs/evidence/10-23/kotlin-reads.json`, `docs/spikes/oq-8-recognition-matrix.md` -- evidence and regenerated outputs.

**Review findings:** 36 findings; patched entries: 3 medium (joint-label necessity, unnamed single switch, unobserved D2 merge switch), 4 low (real-data caveats, stale text, report wording, manifest provenance). Deferred: see frontmatter. Rejected findings and reasons: see the triage log.

**Follow-up review recommended:** yes. Unverified risk: the reworked label check (`alsoCausedBy` now covers both either-of and needed-together causes) and its edited catalogue entries had no independent review.

**Verification:** after the review patches, `./gradlew --no-daemon spotlessCheck build` BUILD SUCCESSFUL; `MapperParityReplayTest` (16) and `MapperMergeAwbSwitchTest` (1) pass with `--rerun-tasks`; `evaluateMatrix`, `exportKotlinStickerReads` and `reportMapperDeviations` rerun leave the tree clean. Main-versus-branch replay identity and the pinned regeneration check were run by the implementer (docs/evidence/gh-498/README.md). No source set was added or moved, so cornerR8/release011 were not run. No devices.

**Residual risks:** real-session truth covers 20 of 44 sessions; the fps pause threshold is untested on a device.

## Second batch (2026-12-05)

Product-owner decision, 2026-12-05: fix issue-409 (inlier cells, overlay types in release), issue-414 (double copy) and
issue-415 (full frame); both issue-411 items are not planned. This supersedes the scope limits above. Issue-415 was
stopped on a conflict with AD-9 and Story 10.34 and set back to open. Record: `docs/evidence/gh-498/README.md`.
