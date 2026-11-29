---
title: 'Quick Scan shared-edge matching and corner consistency'
type: 'bugfix'
created: '2026-11-28'
status: 'done'
baseline_revision: '09472f1f60bc349ecc82ac86ee2666b369a17535'
review_loop_iteration: 0
followup_review_recommended: true
context: ['{project-root}/AGENTS.md']
warnings: []
deferred: []
---

<intent-contract>

## Intent

**Problem:** Quick Scan can miss a shared edge on a foreshortened cube face because tolerance shrinks with its unrelated short edges. With multiple visible faces, attachment accepts the first eligible neighbor even when a second neighbor contradicts the resulting cube face or rotation.

**Approach:** Use the two compared edges to scale geometric tolerance. Resolve attachment from the lowest-error geometric match and check that the other assigned neighbors independently predict the same face and rotation.

## Boundaries & Constraints

**Always:** Preserve clockwise reversed-endpoint comparison, the distinct mapper and lattice tolerance ratios, occupied-face protection, and the existing duplicate-color and confirmed-center guards.

**Never:** Change scan entry points, feature flags, color thresholds, or checked-in reference truth to suppress a regression.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|----------------------------|----------------|
| Foreshortened side | Reversed shared edges are long enough for their endpoint residual | The fitter recognizes adjacency and the mapper reports its lowest-error edge pair | An offset outside matched-edge tolerance is rejected |
| Consistent corner | Two assigned quads independently predict the same face and rotation | The new quad attaches using the agreed pose | Existing observation guards still apply |
| Contradictory corner | Two assigned quads disagree on face or rotation | The candidate is not attached by shared edges during that pass | Existing unmatched handling applies |
| One neighbor | One geometric neighbor predicts a free face | The candidate can attach with the predicted rotation | The confirmed-center and duplicate guards still apply |

</intent-contract>

## Code Map

- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ProjectiveGeometry.kt` — `sharedEdge` and `sharesEdgeWithAny` both use reverse-endpoint mean error, with 14% and 16% thresholds. The mapper needs the error score across neighbors.
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` — `attachBySharedEdge` uses `FACE_ADJACENCY`, the raw edge index, and `rollQuad` to derive the canonical result. Keeps color guards and grows from one attachment per pass.
- `Fixtures/continuous/mapper-parity/expected-differences.json` — catalog of deliberate Kotlin mapper behavior differences and exact fixture expectations. The Kotlin mapper KDoc mirrors it.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/` — place geometry and mapper regressions here. `FaceLatticeFitterTest` checks shared cube edges and `ContinuousFaceletMapperTest` exercises mapper updates.

## Tasks & Acceptance

**Execution:**

- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ProjectiveGeometry.kt` — scale both comparisons by the shorter of the two actual edges. Expose the minimum accepted error with its edge pair for mapper selection.
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` — compare the face and rotation predicted by all assigned geometric neighbors, and retain existing color and occupancy guards on the agreed result.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ProjectiveGeometryTest.kt` and `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapperTest.kt` — test the input matrix, including rejection of a contradictory corner regardless of assigned neighbor order.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/FaceLatticeFitterTest.kt` — verify that the new shared-edge bonus selects a foreshortened side over a competing grid.
- `Fixtures/continuous/mapper-parity/expected-differences.json` and `ContinuousFaceletMapper` KDoc — describe the deviation and enumerate any measured output changes with evidence.

**Acceptance Criteria:**

- Given a continuous Quick Scan of a cube corner with a foreshortened side, when a face is added through its shared edges, then the growing map uses agreeing edges and does not assign a contradictory face pose.
- Given the S1–S7 scan stress cases, mapper parity fixtures, and Story 10.34 recorded-frame fixtures, when replayed through the real mapper, then successful scans reach 54/54 without any wrong stickers, the twist case still freezes, and replay has no unexplained differences.

## Spec Change Log

## Review Triage Log

### 2026-11-28 — Review pass

- Verdicts for 11 findings include 3 medium, 5 low, 2 false, and 1 maybe-false.
- Findings
  - `low` `reject` Overlapping thin quads can match in isolation — the live fitter rejects intersections above 8% of the smaller area before sampling. The reported 80% overlap would require synthetic mapper input. An extra clipping pass in the mapper would duplicate the live guard.
  - `false` `reject` First-frame seeding can retain an earlier one-edge attachment — the issue calls for agreement with two already-assigned neighbors. The third face on that frame is checked after the first attachment supplies the second assigned neighbor.
  - `low` `reject` No single mapper test combines foreshortening and agreement — mapper tests independently catch missed foreshortened attachments and both classes of contradiction. Requiring the combined positive case would still allow an implementation that silently drops one supporting neighbor.
  - `medium` `patch` Lattice caller could use the old tolerance and retain the expected face count — added a competing-grid test that asserts the foreshortened side's exact inliers.
  - `low` `reject` Rejection tests stop after the contradictory frame — the code does not add the rejected candidate to `assigned`, and `updateFragmentObservations` only samples assigned faces. Separate tests prove the agreeing and single-neighbor paths.
  - `maybe-false` `reject` Potential stage-latency increase — no measured regression. The scorer still checks at most sixteen pairs per neighboring quad and stops at any fit match. Measuring a timing shift would require comparable device recordings and is outside this issue's verification scope.
  - `low` `reject` Overlapping thin quads can yield tied predictions — same root cause as the overlap finding. Fitter output cannot contain the proposed overlapping pair.
  - `false` `reject` Overflowing edges are a new accepted case — the old mean threshold could also overflow. The live fitter uses frame-pixel coordinates, and mapper filtering rejects nonfinite quad area.
  - `medium` `patch` Old mean tolerance substituted at lattice caller preserves all 40 previous direct tests — confirmed with an isolated mutation. The added competing-grid test checks which face the bonus selects.
  - `medium` `patch` Dropping occupied-face predictions silently loses corner consistency — confirmed with an isolated mutation. Added a mapper test where the occupied prediction vetoes the otherwise attachable third face.
  - `low` `reject` The new tests do not run live camera capture for a foreshortened third face — the issue requests JVM and recorded-frame verification. The fitter regression now starts with detected-center input and the mapper regressions check the assigned pose.

## Verification

- `./gradlew :core:domain:test` — geometry, mapper, stress, parity, and recorded-frame regression tests pass.
- `./gradlew :core:domain:replayContinuousSession` — default Story 10.34 recording fixtures replay without unexplained differences.
- `./gradlew spotlessCheck build` — repository gates pass.

## Auto Run Result

Quick Scan compares a shared edge against the shorter of the two actual edges. The mapper attaches a candidate using the lowest-error match and requires all assigned geometric neighbors to agree on the face and rotation. The duplicate-color, confirmed-center, and occupancy checks still apply.

- `ProjectiveGeometry.kt` — matched-edge scaling and scored matches.
- `ContinuousFaceletMapper.kt` — agreement across neighbors and Kotlin/Python deviation documentation.
- `expected-differences.json` — catalog entry for issue #437. No additional compared-field differences appeared in the parity fixtures.
- `ProjectiveGeometryTest.kt` — foreshortening, threshold boundaries, best match, and nonfinite inputs.
- `ContinuousFaceletMapperTest.kt` — single-edge attachment, agreeing corners, contradictory face and rotation, occupied-face predictions, and existing color guards.
- `FaceLatticeFitterTest.kt` — verifies selection of the foreshortened side over a distant competing grid.

Four independent review lenses completed. Two medium findings groups produced test changes, including the lattice caller and occupied-face consistency branch. The review log records each disposition. Follow-up integration review should replay the final branch against any widening of the foreshortened-face filter from issue #434 because this build ran before that filter merged.

`./gradlew spotlessCheck build :app:compileDebugAndroidTestKotlin :core:domain:replayContinuousSession --console=plain --max-workers=4` passed before and after review. Final domain results include 5 geometry, 6 fitter, 31 mapper, 13 stress, 10 parity, and 13 session replay tests with zero failures or skips in those suites. The complete stress cases finished with 54/54 correct and zero wrong stickers. The intentional mid-scan twist was detected with zero wrong stickers. The two default recorded-frame replays showed zero snapshot or cue differences and zero label mismatches. The complete fixture finished 54/54 and the intentionally partial fixture finished 46/54.
