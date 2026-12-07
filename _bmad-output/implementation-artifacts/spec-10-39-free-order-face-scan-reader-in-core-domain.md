---
title: 'Story 10.39: Free-order face scan reader in :core:domain'
type: 'feature'
created: '2026-12-06'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: 'be8d0d77dff4de80dc2a0d747433aeb14d694bc3'
context:
  - '{project-root}/_bmad-output/implementation-artifacts/epic-10-context.md'
  - '{project-root}/tools/quick-scan-freeface-spike/README.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Quick Scan's new reader (`FreeFaceScan`, SCP 2026-12-06 quick-scan-free-order-back-end) exists on a spike branch and equals the PC spike on real recordings, but the screen story (10.40) cannot use it yet: it reports no progress or cue, cannot be reset, was never compared on simulated cubes, and keeps one oddity copied from the Python.

**Approach:** Finish the reader in `:core:domain` without touching the app: add sides seen, a cue and `reset()`; fix the oddity in the Python and the Kotlin together; compare both on at least 500 simulated scans; merge by PR.

## Boundaries & Constraints

**Always:** Kotlin and `freeface.py` decode the same on every compared scan (kind, faces fixed, legal cubes, net, colour margin to 1e-5, accept). Pure JVM, no new dependency. Results stay sealed types, never null or exceptions for domain outcomes. Learner text only in `en.json`. Simulated-scan numbers in the README are re-measured, not carried over, if the oddity fix changes any decode.

**Never:** No change under `app/`, to `ContinuousFaceletMapper`, to the session format, or to feature flags. No sticker correction. No simulated-scan bulk data in the repository (a sample of at most 1 MB may be kept as a test resource). No glare cue and no 30 s "still not sure" cue here (Story 10.40).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Nothing read | new or reset scan | 0 sides, cue "turn to show every side (0 of 6)" | N/A |
| Some sides | 4 faces read 3+ times | 4 sides, each nine colours as read, in the order first seen; cue names 4 of 6 | N/A |
| Six sides, no single cube | none or several legal cubes, or the two-colour rule holds it back | 6 sides; cue "show two sides at once"; not accepted | N/A |
| Accepted | exactly one legal cube and the rule passes | 6 sides; cue "all verified"; `CubeState` | N/A |
| Reset | `reset()` mid-scan | as "Nothing read"; next frame starts a new scan clock and streak | N/A |
| Sides between decodes (PO decision 2026-12-07, after review) | a later decode has fewer sides, other colours, or the sides in another order | `progress.sides` never gets shorter; a side stays in its tile and rotation; a tile with no side in this decode keeps what it showed; the cue counts the tiles | N/A |
| Second grouping fails | first grouping has six faces, regrouping with named colours has fewer | touch votes use the first grouping's certain reads (oddity fixed, both languages) | N/A |

</frozen-after-approval>

## Code Map

- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/freeface/FreeFaceAssembler.kt` -- `decode()`, `group()` (returns null under six faces: change so the sides seen survive), `name()`, `sure` oddity at the `second?.sure ?: HashMap()` line, private `Read` holds Lab (add an internal Lab entry for the simulation tool).
- `.../freeface/FreeFaceScan.kt` -- frame loop, private `accept` (streak); gains `progress`, `reset()`; move the accept rule to an internal class the simulation tool can reuse.
- `.../freeface/FreeFaceTables.kt`, `FreeFaceMath.kt` -- unchanged.
- `.../recognition/continuous/ContinuousTypes.kt` -- `ContinuousScanCue.toText()` is the pattern for a cue with `Text(key, args)`; do not edit.
- `core/domain/src/main/resources/content/strings/en.json` -- `msg.quick-scan.continuous.*` at L850-861; add `msg.quick-scan.free.*` beside them. `ShippedContentTest` checks keys.
- `core/domain/src/evaluation/.../evaluation/freeface/FreeFaceReplay.kt`, `FreeFaceReplayMain.kt` -- real-session replay; unchanged format.
- `core/domain/src/test/.../freeface/FreeFaceParityTest.kt`, `src/test/resources/freeface/python-decodes.jsonl` -- re-export after the oddity fix.
- `tools/quick-scan-freeface-spike/freeface.py` -- `_group` resets `self._sure`; `decode` keeps the first grouping when the second is `None`. `resynth.py` `Source.replay` feeds Lab reads straight into the assembler and decodes when the frame changes and 1 s has passed. `export_golden.py`, `compare_golden.py` -- row format to reuse.
- `core/domain/build.gradle.kts` -- `replayFreeFace` task; `reportMapperDeviations` shows a JavaExec on the test classpath (needed to reach `internal`).

## Tasks & Acceptance

**Execution:**
- [x] `tools/quick-scan-freeface-spike/freeface.py` -- `_group` returns its certain-read map; `decode` uses the map of the grouping it keeps -- fixes the oddity.
- [x] `.../freeface/FreeFaceAssembler.kt` -- same fix; `group()` always returns its clusters; `decode()` results carry `sides: List<FreeFaceSide>` (nine `Color`s as read, clusters with `minSupport` reads, at most six, first seen first; named colours once six are seen, first-palette labels before); `NotEnoughFaces` becomes a data class with them; `reset()`; internal `addLab`.
- [x] `.../freeface/FreeFaceScan.kt` -- `FreeFaceCue` (sealed: `TurnToShowEverySide(seen)`, `ShowTwoSides`, `AllVerified`, each `toText()`), `FreeFaceProgress(sides, cue)`, `val progress`, `reset()`; accept rule in internal `FreeFaceAcceptance`.
- [x] `core/domain/src/main/resources/content/strings/en.json` -- `msg.quick-scan.free.turn-all-sides` ("Turn the cube to show every side ({count} of 6 seen)."), `.show-two-sides` ("Tilt the cube so two sides show at once."), `.all-verified` ("All 54 stickers verified.").
- [x] `tools/quick-scan-freeface-spike/export_sim.py` (new), `resynth.py` -- write simulated scans as reads plus the Python's decode rows, same job list and seeds as `resynth.py`.
- [x] `core/domain/src/test/kotlin/.../freeface/FreeFaceSimulation.kt` (new) + `compareFreeFaceSimulation` task -- replay an exported file through the Kotlin and report every differing decode.
- [x] `core/domain/src/test/kotlin/.../freeface/` -- tests for every matrix row; a simulation parity test on the in-repo sample; `python-decodes.jsonl` re-exported; `FreeFaceParityTest` green.
- [x] `tools/quick-scan-freeface-spike/README.md` -- simulated parity count, how to rerun, oddity removed; real and simulated tables re-measured if any decode changed.
- [x] `_bmad-output/implementation-artifacts/sprint-status.yaml` -- story status per the workflow.

**Acceptance Criteria:**
- Given the recordings in the repository, when `FreeFaceParityTest` runs, then every decode equals the re-exported Python file, accepted scans of the written scramble are that cube, and no session accepts two cubes.
- Given at least 500 simulated scans exported by `export_sim.py` covering all eight cube families, when `compareFreeFaceSimulation` runs, then it reports 0 differing decodes, and the count is recorded in the README.
- Given the oddity fix, when the 65 real recordings and the full simulation are re-run in Python, then the README states the new numbers or that none changed.
- Given `./gradlew spotlessCheck build`, then it passes with Kover at or above 80%.

## Implementation Notes

## Spec Change Log

- 2026-12-07, after review: the finding "sides are not stable between decodes" (intent gap) went to the owner, who decided "fix it in the reader". Added the matrix row "Sides between decodes" on that instruction and `FreeFaceTiles` (new, internal) behind `FreeFaceScan.progress`; `FreeFaceDecode.sides` stays as each decode gives it. Measured on the 56 in-repo recordings up to the first accept (563 decodes): the count dropped 5 times before, 0 times after. Not fixed, and left in `deferred-work.md`: a tile's colours still change while the reader's colours settle, and a face split in two groups can still count as two sides.

## Review Triage Log

| Layer | Finding | Verdict | Route | Evidence |
|---|---|---|---|---|
| gap | Sides order not pinned by any test | medium | patch | Fixtures make largest-first equal first-seen; removing `.sorted()` would pass. |
| gap | `reset()` clearing the pending-decode flag not observed | low | patch | Filed as defer; the fix is one assertion, so patched. |
| gap (other) | "a decode that differs is reported" only tests `same()` | low | patch | True: `compare()` difference path had no test. |
| gap (other) | Reset test name mentions the streak, which it cannot observe | false | reject | Reviewer found no reachable regression; name only. |
| blind, edge | Sides can shrink, reorder or recolour between decodes; a split face counts as two sides; six clusters can show "two sides" while a side is missing | medium | intent_gap (not looped back, see note) | Measured on the 56 in-repo recordings up to the first accept (563 decodes): count dropped 5 times in 4 sessions; duplicate centre colours before six sides in 64 decodes of 27 sessions; centre sequence changed in 119 decodes of 37 sessions. The frozen matrix covers only clean reads. KDoc now states the behaviour; the decision is with the PO before Story 10.40. |
| blind | `ShowTwoSides` covers three situations | low | patch | KDoc states them; the matrix asks for one cue. |
| blind | `progress` is a second mutable channel, not volatile | low | reject | Class is documented not thread-safe; one analyser thread writes it; changing the API is more than a direct correction. |
| blind | No terminal state after an accept | low | patch | KDoc: caller stops at the first accepted step, as the replay tools do. |
| blind | Oddity test does not pin its precondition | false | reject | The implementer restored the old behaviour and the test failed. |
| blind | `compareFreeFaceSimulation` does not enforce 500 scans; prints nine families | low | reject | It prints the counts; the README records them. Enforcing adds parameters. |
| blind | `Scan.target` unused in `compare` | low | reject | Wrong accepts are measured by `resynth.py`; the comparison is about parity. |
| blind, edge | Export ignores environment settings; no usage text; `--sample` can pick an unaccepted scan | low | patch | True by reading `export_sim.py`. |
| blind | Three sizes for the full export | low | patch | Measured: 576 scans, 78 MB. |
| blind | `epic-10-context.md`: wrong placeholder, missing `all-verified`, no tile-colour warning, dropped standing constraints | medium | patch | True; corrected in the context file (10.40-10.42 build from it). |
| blind | Spec incomplete as a record | low | reject | Fix would edit this spec. |
| blind | `freeface.py` reads `_group` result by position | low | reject | Style; parity pins behaviour. |
| blind | `NotEnoughFaces` default argument; redundant condition | low | reject | The condition mirrors the Python early return; no caller harmed. |
| edge | Seven or more clusters: `take(6)` drops the smallest | low | reject | Unchanged algorithm of the spike (parity); not introduced here. |
| edge | `addLab` and simulation parser lack input guards; missing file gives a stack trace | low | reject | Internal, test-classpath tools; failure is loud. |
| edge | Palette and grouping now run with 1 to 17 strong reads | low | reject | At most one decode a second on a handful of reads; device cost is measured in Story 10.40. |
| edge | Claim "same job list and seeds as resynth.py" holds only for a 25-per-family run | low | reject | Docstring already says so. |

Note: the intent_gap entry was not looped back with a revert. The owner had instructed "adversarial review, then commit and push"; the decode and accept behaviour are unaffected, and the open point (how stable the side tiles must be) is a display decision for Story 10.40. It is recorded in `deferred-work.md` and raised to the owner.

## Design Notes

- Sides are for progress only: before six sides are seen their colours come from the first palette and can be off; the screen (10.40) must not present them as the result. Named colours replace them once six are seen.
- The simulated comparison is an on-demand evidence run because 500 scans are about 90 MB; a small sample (one scan per cube family) is kept as a build test so nearly solved and two-colour cubes stay covered.
- `AllVerified` gets its own key so Story 10.42 can remove every `msg.quick-scan.continuous.*` string.

## Verification

**Commands:**
- `./gradlew :core:domain:test --tests 'dev.cubentia.domain.recognition.freeface.*'` -- expected: all pass.
- `python3 tools/quick-scan-freeface-spike/export_sim.py <out> <index> 16` then `./gradlew :core:domain:compareFreeFaceSimulation --args='<out>'` -- expected: at least 500 scans, 0 differences.
- `./gradlew spotlessCheck build` -- expected: BUILD SUCCESSFUL.

**Environment:** work only in the worktree `/mnt/e/Dynamic/IndFun/Cubentia-quickscan-freeface` (never the main checkout). `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`. The simulation index and the recordings outside the repository are read-only inputs at `/mnt/e/Dynamic/IndFun/Cubentia/captures/quickscan-spike-2026-12-05/` (`all-b03.jsonl` is the `<index>`; `all-v5.jsonl` holds the current real results). Write bulk output to a temp directory. No commit, no push.
