---
title: 'Continuous Quick Scan: grace window for master.tracked on unmatched non-empty frames (#433)'
type: 'bugfix'
created: '2026-11-28'
status: 'done'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: []
deferred: []
baseline_revision: '09472f1f60bc349ecc82ac86ee2666b369a17535'
---

<intent-contract>

## Intent

**Problem:** In `ContinuousFaceletMapper.processFrame`, empty frames give `master.tracked` a 3-frame grace period (`emptyStreak >= 3`) and confirmed pending fragments get 3 frames of grace (`maxMiss = 3`), yet a single unmatched non-empty frame (e.g., one spurious background quad or a single motion-jump/blur frame) immediately calls `currentMaster.tracked.clear()` with zero grace and forces a full 24-SO(3) regrip merge even if the cube returns on the next frame.

**Approach:** Keep `master.tracked` alive for a 3-frame grace window (`MASTER_UNMATCHED_GRACE_FRAMES = 3`) on consecutive unmatched non-empty frames while still tracking a tentative `pending` fragment in parallel; if `master.tracked` re-matches within the grace window, cancel `pending` and resume direct master tracking without a regrip merge. Catalogue the deliberate deviation as `I433` in `Fixtures/continuous/mapper-parity/expected-differences.json` and `ContinuousFaceletMapper` KDoc.

## Boundaries & Constraints

**Always:**
- `master.tracked` survives 1 or 2 consecutive unmatched non-empty frames (`masterMissStreak < 3`) and clears on the 3rd consecutive unmatched non-empty frame (`masterMissStreak >= 3`), matching `emptyStreak >= 3`.
- A tentative `pending` fragment is still created/updated on unmatched non-empty frames so real regrips incur zero latency penalty and existing center-color continuity tests still observe `pendingFragmentFaces >= 1` on a sudden color jump.
- When `master.tracked` re-matches within the grace window, `masterMissStreak` resets to `0`, `pending` is set to `null`, `pendingMissStreak` resets to `0`, and `tryMergePending` is skipped for that frame.
- `masterMissStreak` resets to `0` on `reset()`, on `emptyStreak >= 3` clearing `master.tracked`, on `tryMergePending` merge, and on `promotePendingToMaster`.
- Catalogue `I433` in `Fixtures/continuous/mapper-parity/expected-differences.json` and document `**I433**` in `ContinuousFaceletMapper` KDoc.
- Keep all changes pure JVM in `:core:domain` and parity fixture metadata; no Android/Compose/camera changes.

**Never:**
- Do not tune `0.42 * edgeLen`, `emptyStreak` threshold, or `maxMiss` (out of scope; covered by #412).
- Do not modify `Fixtures/continuous/synthetic-*-v1/` golden snapshots unless strictly required (none should change).
- Do not edit `_bmad-output/planning-artifacts/` or `sprint-status.yaml`.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 1-frame spurious quad | Active `master.tracked`; 1 frame with a single unmatched distant/wrong-color quad; next frame returns to master quad | On unmatched frame: `master.tracked` stays alive (`masterMissStreak = 1`), tentative `pending` created (`pendingFragmentFaces >= 1`). On next frame: `master` re-matches directly, `pending` cancelled (`pendingFragmentFaces == 0`), `reappearanceMergeCount == 0`, no `TiltAdjacent`/`KeepTurningRealign` cue | No error expected |
| 2-frame disturbance | Active `master.tracked`; 2 consecutive unmatched non-empty frames (spurious quad or motion jump > `0.42 * edgeLen`); 3rd frame returns to master quad | `master.tracked` stays alive through both unmatched frames (`masterMissStreak = 1, 2`); 3rd frame re-matches `master` directly, cancels `pending`, `reappearanceMergeCount == 0` | No error expected |
| 3-frame unmatched (grace exhausted) | Active `master.tracked`; 3 consecutive unmatched non-empty frames; 4th frame returns to old master position | On 3rd unmatched frame: `masterMissStreak == 3` clears `master.tracked` and resets `masterMissStreak = 0`; tentative `pending` continues accumulating; 4th frame goes through `pending` path (not direct `master` match) | No error expected |
| 1 unmatched + 1–2 empty + master return | Active `master.tracked`; 1 unmatched non-empty frame, then 1–2 empty frames, then master quad returns | `emptyStreak < 3` and `masterMissStreak == 1 < 3`, so `master.tracked` remains alive; returning frame re-matches `master` directly and cancels `pending` | No error expected |
| 1 unmatched + 3 empty frames | Active `master.tracked`; 1 unmatched non-empty frame, then 3 empty frames | On 3rd empty frame `emptyStreak >= 3` clears `master.tracked` and `pending.tracked` and resets `masterMissStreak = 0` | No error expected |
| Real regrip merge during/after grace | Active `master.tracked`; cube regripped to new faces without empty frames | Tentative `pending` starts on frame 1 (zero latency regression); merges or promotes cleanly; `masterMissStreak` resets to `0` | No error expected |

</intent-contract>

## Code Map

- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` -- `MASTER_UNMATCHED_GRACE_FRAMES = 3` constant, `masterMissStreak` state field (~L300), `reset()` (~L368), `emptyStreak >= 3` clear (~L418-421), `processFrame` master/pending branch (~L445-493), `tryMergePending` merge completion (~L1276-1278), `promotePendingToMaster` (~L1291), class KDoc documenting `**I433**` (~L47-84).
- `Fixtures/continuous/mapper-parity/expected-differences.json` -- `deviations` array (~L154-159): add `I433` entry (`deliberate: true`, `summary`, `note`); update `differences` only if any parity session changes compared fields.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapperTest.kt` -- add regression tests for 1-frame spurious quad, 2-frame motion-jump/spurious disturbance, 3-frame grace exhaustion, and unmatched+empty interleaving; existing center-color lock tests (~L136, ~L410) stay passing unchanged.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousStressScenariosTest.kt` -- read-only verification (S1–S7 must remain 54/54, 0 wrong).
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/evaluation/continuous/MapperParityReplayTest.kt` -- read-only verification (`**I433**` KDoc check + exact parity diff check).
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/evaluation/continuous/ContinuousSessionReplayTest.kt` -- read-only verification (Story 10.34 `frames.jsonl` golden replay must have zero diffs).

## Tasks & Acceptance

**Execution:**
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` -- add `MASTER_UNMATCHED_GRACE_FRAMES = 3` and `masterMissStreak`, keep `master.tracked` alive for up to 2 consecutive unmatched non-empty frames while running the tentative `pending` path, cancel `pending` if `master` re-matches within the grace window, reset `masterMissStreak` on all clear/merge/promote/reset paths, and document `**I433**` in the class KDoc -- fixes the 0-frame grace asymmetry without delaying real regrips.
- `Fixtures/continuous/mapper-parity/expected-differences.json` -- catalogue deliberate deviation `I433` in `deviations` (and any affected `differences` entries if parity sessions shift) -- keeps the #411 parity ledger accurate.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapperTest.kt` -- add JVM unit tests covering every row of the I/O & Edge-Case Matrix (1-frame spurious quad, 2-frame motion jump, 3-frame grace exhaustion, unmatched+empty interleaving, and reset clearing grace state) -- prevents regression.

**Acceptance Criteria:**
- Given an active master track, when 1 or 2 unmatched non-empty frames (spurious quad or motion jump exceeding `0.42 * edgeLen`) occur and the cube returns on the next frame, then `master.tracked` resumes directly with `pendingFragmentFaces == 0` and `reappearanceMergeCount == 0`.
- Given an active master track, when 3 consecutive unmatched non-empty frames occur, then `master.tracked` clears on the 3rd frame and subsequent frames use the `pending` path.
- Given the change, when `ContinuousStressScenariosTest` (S1–S7), `MapperParityReplayTest`, and `ContinuousSessionReplayTest` run, then all pass with zero regressions.
- Given the change, when `./gradlew spotlessCheck :core:domain:test --max-workers=2` runs, then it exits 0.

## Spec Change Log

## Review Triage Log

### 2026-11-28 — Review pass
- verdicts: 13 findings — high 3, medium 2, low 6, false 2, maybe-false 0
- findings:
  - `[high]` `[patch]` (edge) `tryMergePending` runs on frame 2 while `master.tracked` is still in grace — gated `tryMergePending(frameIndex)` on `if (currentMaster.tracked.isEmpty())` so pending never merges or promotes prematurely during the 2-frame grace window.
  - `[high]` `[patch]` (edge) Claim that 2-frame motion jump resumes `master.tracked` directly fails for asymmetric or multi-face jumps due to frame-2 `tryMergePending` — same root cause as above; fixed by gating `tryMergePending(frameIndex)` on `if (currentMaster.tracked.isEmpty())`.
  - `[high]` `[patch]` (blind) `tryMergePending` can merge or promote `pending` on frame 2 of a 2-frame disturbance — same root cause as above; fixed by gating `tryMergePending(frameIndex)` on `if (currentMaster.tracked.isEmpty())`.
  - `[medium]` `[patch]` (blind) 2-frame motion-jump test used monochrome `stillGreenFace`, masking frame-2 merge via 4-fold symmetry — switched test to asymmetric patterned `stillAsymmetricGreenFace` and asserted `reappearanceMergeCount == 0` on frame 2 as well as return.
  - `[low]` `[reject]` (blind) Interleaved empty and unmatched frames stretch `master.tracked` lifetime up to 8 non-master frames — unlikely in everyday use (requires alternating 2-empty / 1-spurious cycles while returning to the exact prior pose, and re-matching still requires geometric + center-color match); changing it would contradict the spec's independent-streak matrix row and add a third combined counter.
  - `[low]` `[patch]` (blind) Post-merge `masterMissStreak` reset comment in regrip test was a no-op — clarified the comment since `tryMergePending` only runs after `master.tracked` has already cleared.
  - `[low]` `[patch]` (blind) No test for in-place center-color disturbance (same quad position, occluded/glared center) — added `one- and two-frame in-place center color flash resumes master directly without regrip merge` in `ContinuousFaceletMapperTest.kt`.
  - `[low]` `[patch]` (blind) Off-by-one wording in `MASTER_UNMATCHED_GRACE_FRAMES` KDoc ("survives before clearing") — reworded to state it is the consecutive unmatched non-empty frames required to clear `master.tracked` (surviving `MASTER_UNMATCHED_GRACE_FRAMES - 1 = 2` frames).
  - `[low]` `[patch]` (blind) Incomplete parity catalogue `note` and class KDoc summary paragraph for `I433` — updated `I433`'s `note` in `expected-differences.json` to state no existing parity session changes any compared field, and added `I433` alongside `I1037` in the `ContinuousFaceletMapper` KDoc summary paragraph.
  - `[false]` `[reject]` (blind) Immediate `TiltAdjacent`/`KeepTurningRealign` cue and unanchored overlay flicker during a 1–2 frame disturbance — Issue #433 explicitly proposed keeping `master.tracked` alive alongside a tentative `pending` fragment (Reading A) so real regrips have zero latency and existing center-color continuity tests (`pendingFragmentFaces >= 1`) remain valid.
  - `[medium]` `[patch]` (verification-gap) Missing regression check for `masterMissStreak = 0` reset on master re-match across separated disturbances — added `master rematch resets grace streak across separated disturbances` (1 spurious -> return -> 2 spurious -> return) in `ContinuousFaceletMapperTest.kt`.
  - `[low]` `[patch]` (verification-gap) Post-merge `masterMissStreak` reset not exercised by regrip test — grouped with blind-hunter row above; once `tryMergePending` is gated on `currentMaster.tracked.isEmpty()`, `masterMissStreak` is already `0` on entry, and the test comment was clarified.
  - `[false]` `[reject]` (verification-gap) Missing regression check for `masterMissStreak` reset on `promotePendingToMaster` — unreachable once `tryMergePending` is gated on `currentMaster.tracked.isEmpty()` because `masterMissStreak` is already zeroed when `master.tracked` clears (the reset in `promotePendingToMaster` is purely defensive).

## Design Notes

Keeping `master.tracked` alive *alongside* a tentative `pending` fragment (rather than suppressing `pending` during grace) gives two advantages: (1) real regrips with no empty frames start accumulating `pending` on frame 1 with zero latency penalty and preserve existing center-color lock tests (`sJump.pendingFragmentFaces >= 1`), and (2) transient 1–2 frame disturbances (spurious quad, blur, fast turn step) resume direct master tracking cleanly on the next matching frame by cancelling `pending`.

## Verification

**Commands:**
- `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk` -- required env for Gradle.
- `./gradlew spotlessApply && ./gradlew spotlessCheck :core:domain:test --max-workers=2` -- expected: BUILD SUCCESSFUL, all `:core:domain` tests (including S1–S7, `ContinuousFaceletMapperTest`, `MapperParityReplayTest`, `ContinuousSessionReplayTest`) pass.

## Auto Run Result

Status: done

- **Summary:** Added a 3-frame unmatched non-empty grace window (`MASTER_UNMATCHED_GRACE_FRAMES = 3`, `masterMissStreak`) to `ContinuousFaceletMapper.processFrame` so `master.tracked` survives 1–2 consecutive unmatched non-empty frames while a tentative `pending` fragment tracks in parallel (with `tryMergePending` gated on `currentMaster.tracked.isEmpty()` so `pending` cannot prematurely merge or promote during grace). Re-matching `master.tracked` within the grace window resets `masterMissStreak`, cancels `pending`, and resumes direct master tracking without a 24-SO(3) regrip merge. Catalogued deliberate deviation `I433` in `Fixtures/continuous/mapper-parity/expected-differences.json` and `ContinuousFaceletMapper` KDoc.
- **Files changed:**
  - `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` -- added `MASTER_UNMATCHED_GRACE_FRAMES`, `masterMissStreak`, parallel tentative `pending` with grace-gated `tryMergePending`, resets on all clear/merge/promote/reset paths, and `I433` KDoc.
  - `Fixtures/continuous/mapper-parity/expected-differences.json` -- catalogued deliberate deviation `I433` (no compared-field differences in existing parity sessions).
  - `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapperTest.kt` -- added 8 JVM unit tests covering 1-frame spurious quad, 2-frame asymmetric motion jump, separated-disturbance rematch reset, 1–2 frame in-place center-color flash, 3-frame grace exhaustion, unmatched+empty interleaving, `reset()`, and real regrip without empty frames.
- **Review findings breakdown:** Patched entries by verdict: 1 `high` (grouped `tryMergePending` grace gate), 2 `medium` (asymmetric 2-frame jump test, separated-disturbance rematch reset test), 4 `low` (KDoc wording, parity catalogue/summary, in-place center-color flash test, post-merge comment cleanup). Deferred: 0. Rejected: 3 (1 `low` interleaved empty+unmatched worst-case stretching, 1 `false` transient pending cue/overlay under Reading A, 1 `false` unreachable `promotePendingToMaster` non-zero streak after `tryMergePending` gate).
- **Follow-up review recommendation:** `false` (patched counts by verdict: high 1, medium 2, low 4; all patches were localized and fully verified by the complete `:core:domain:test` suite with no remaining unverified risk).
- **Verification:** `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk && ./gradlew spotlessCheck :core:domain:test --max-workers=2` -> `BUILD SUCCESSFUL` (exit 0); `ContinuousFaceletMapperTest`, `ContinuousStressScenariosTest` (S1–S7, 54/54, 0 wrong), `MapperParityReplayTest` (10/10), and `ContinuousSessionReplayTest` (13/13, 0 diffs) all passed.
- **Residual risks:** None identified in `:core:domain`; real-device behavior on low-FPS camera streams remains tracked separately under #412.
