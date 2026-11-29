---
title: 'Preserve Quick Scan faces clipped by the camera frame'
type: 'bugfix'
created: '2026-11-28'
status: 'done'
baseline_revision: '058f9de9a861f1ae576d3ee5b5c419d1ca50033f'
review_loop_iteration: 0
followup_review_recommended: true
context: ['{project-root}/AGENTS.md']
warnings: []
deferred: []
---

<intent-contract>

## Intent

**Problem:** A fitted Quick Scan face can disappear when a sticker sampling region crosses the camera frame boundary. This drops visible sticker samples and interrupts tracking and attachment. The recorded detector peaks reproduce 13 fitted-face rejections across the Galaxy S24 FE and Lenovo TB128XU sessions.

**Approach:** Sample a partially visible fitted face when at least six of its nine sampling regions fit. Preserve the quad for tracking and carry unavailable cells as explicit zero-quality values through the mapper.

## Boundaries & Constraints

**Always:** Evaluate bounds in the buffer region the sampler actually reads. Keep unavailable color data out of sticker history and center-color decisions. Exclude out-of-bounds warp pixels from sharpness calculations. Retain the existing color sampling behavior for fully in-bounds inputs.

**Never:** Change the detector, lattice fitting, persisted observation shape, debug capture behavior, or release feature levels. Keep phone recordings in ignored captures.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
| --- | --- | --- | --- |
| Complete region | Nine valid sticker sampling regions | Nine samples and normal tracking | Preserve existing fully in-bounds results |
| Partial face | Six to eight valid regions in a rotated cropped YUV frame or upright RGB image | Face remains trackable with valid samples and zero quality on unavailable cells | Clamped border RGB cannot enter observations |
| Insufficient face | Fewer than six valid regions or invalid projective geometry | Reject that fitted face | Existing failure path |
| Center unavailable | A tracked or adjoining quad with a zero-quality center | Geometry can still match or attach it | Center RGB supplies no color evidence |

</intent-contract>

## Code Map

- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSampler.kt` — `sample` and `sampleRgb` share the all-or-nothing bounds guard. `summarizeWarp` gathers each cell's actual sampling region and uses `laplacianVariance` for sharpness. Preserve rotated crop mapping and projective validity checks.
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` — `matchToTracked` and `attachBySharedEdge` use center RGB and quality. `updateFragmentObservations` rotates cells, applies a positive quality floor, and writes `addObs`. Preserve absent quality through rotation and exclude it before writes.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSamplerTest.kt` — replace whole-face rejection assertions for partially usable inputs and reuse the RGB and rotated YUV fixtures.
- `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapperTest.kt` — use frame processing and existing test access to prove tracking and absence of history entries.
- `Fixtures/continuous/mapper-parity/expected-differences.json` — catalogue the intentional zero-quality behavior in concert with mapper KDoc. Keep other deviations intact.
- `docs/evidence/continuous-quick-scan-audit-2026-11-27/README.md` — finding B6 and remedy E7. The live session recorder retains detector-sized images and post-sampler observations, so the parent owns separate full-resolution clip verification.

## Tasks & Acceptance

**Execution:**
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSampler.kt` — mask each cell whose sampled pixels leave the frame, reject heavily clipped and invalid quads, and exclude out-of-bounds Laplacian samples.
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` — respect the unavailable center in geometry-driven matching/attachment and exclude unavailable cells from cell history. Document intentional behavior in KDoc.
- `Fixtures/continuous/mapper-parity/expected-differences.json` — record the change before the saved-calibration entry and update any output expectations only when supported by a measured parity change.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSamplerTest.kt` and `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapperTest.kt` — exercise partial cells, safe bounds, sharpness masking, and geometry continuity.

**Acceptance Criteria:**
- Given a Quick Scan frame with a fitted face whose one or two outer sticker regions leave the frame, when the sampler and mapper process it, then the visible stickers contribute evidence and the face can stay tracked or attach by geometry while omitted cells never enter sticker history.
- Given the complete continuous-scan stress suite and mapper parity corpus, when those fixtures are replayed, then full-cube scenarios reach 54/54 with zero wrong stickers, the twist scenario still detects a turn with zero wrong stickers, and any expected parity differences agree with recorded evidence.
- Given the four 1080p frame-edge clips from both reference devices, when the pre-change and post-change sampler see the same fitted faces and source frames, then the comparison records retained usable faces and zero-quality masked cells. The orchestrator owns this replay.

## Spec Change Log

## Review Triage Log

### 2026-11-28 — Review pass

- verdicts: 12 findings — high 2, medium 7, low 3, false 0, maybe-false 0
- findings:
  - `high` `patch` A clipped edge could write contradictory samples when the fourth stable cell needed to detect a turn was unavailable. The mapper now withholds the contradictory cells after three stable comparisons and two strong changes on one line. It retains the current turn detection threshold.
  - `medium` `patch` An insufficiently visible face could read a short plane before being rejected. A projected-region preflight runs before camera reads, and a test supplies a short plane to the five-cell rejection case.
  - `medium` `patch` Separate sampler and mapper tests left the live handoff uncovered. The pipeline regression now checks the observation mask and persistent tracking through clipping and recovery.
  - `low` `reject` The review snapshot did not contain the four clip results. The orchestrator independently ran the comparison and provided the counts for the run result. The finding concerns only the build spec.
  - `low` `patch` The neutral observation type lacked an availability contract. Its KDoc now documents the nonpositive quality and placeholder RGB convention.
  - `medium` `patch` A regression that accepted five visible cells would pass the previous tests. The added five-cell fixture checks that boundary.
  - `low` `patch` The original fixtures omitted a perspective projection. The new trapezoid test verifies that only one expected cell is masked.
  - `high` `patch` Two strongly changed outer cells with three stable comparisons could mix post-turn evidence into the earlier history. The same clipped-line guard now withholds those samples and is covered with mature history.
  - `medium` `patch` The five-cell cutoff did not have its own fixture. The new fixture supplies four clipped regions and checks rejection in both RGB and YUV.
  - `medium` `patch` The pipeline tests accepted only fully visible faces. A scripted detector now drives the live pipeline across the frame edge and back, asserting the mask and tracker.
  - `medium` `patch` A masked placeholder could skew the brightness median used by the glare guard. The new tests supply low and high placeholder values and verify that actual clipped-line evidence is handled identically.
  - `medium` `patch` RGB image replay classified unavailable cells and used unavailable centers as references. Its comparison now leaves those cells unclassified and uses only available center indices.

## Verification

**Commands:**
- `./gradlew :app:testDebugUnitTest --tests '*ContinuousFaceSamplerTest' :core:domain:test --tests '*ContinuousFaceletMapperTest' --tests '*ContinuousStressScenariosTest' --tests '*MapperParityReplayTest'` — targeted regressions pass.
- `./gradlew spotlessCheck build :app:compileDebugAndroidTestKotlin :core:domain:replayContinuousSession` — full local gates pass.

## Auto Run Result

Quick Scan retains faces with six or more readable sticker regions at the camera frame edge. The mapper stores the available sticker samples and can track or attach the face without center color when the center is unavailable. A clipped line with strong contradictory evidence withholds those samples while retaining the existing layer-turn threshold.

- `ContinuousFaceSampler.kt` preflights sticker-region bounds before reading camera planes, skips off-frame warp pixels, and uses complete in-bounds stencils for sharpness.
- `ContinuousFaceletMapper.kt` propagates quality masks, bypasses unavailable center color, and withholds strong changes on an inconclusive clipped edge.
- `ContinuousTypes.kt` documents quality masks, and `ContinuousImageReplayDeviceTest.kt` observes them in the image replay color comparison.
- `ContinuousFaceSamplerTest.kt` and `ContinuousFaceletMapperTest.kt` cover five through nine usable regions, a perspective-projected clipped face, crop rotations, tracking and recovery, absent samples, and clipped-turn ambiguity.
- `Fixtures/continuous/mapper-parity/expected-differences.json` records the intentional masking behavior. The existing parity corpus retained its expected results.

The four review layers reported 12 findings. The review applied eight grouped patches (one high, five medium, two low) and rejected one spec-only finding. The triage log records every finding. A follow-up review should scrutinize same-frame evidence from a clipped edge and a second visible ring neighbor. The clips cover static-cube movement across the frame edge, and the clipped turn checks use synthetic observations.

The independent comparison used fixed detector peaks, the Kotlin fitter, and the Android sampler on the same decoded full-resolution YUV frames. The updated sampler recovered 124 of 124 originally rejected fitted faces across 628 source frames and 568 fits. It lost zero previously accepted faces, and the cell masks matched the independently projected region bounds.

| Recording | Frames | Fits | Before | After | Recovered |
| --- | ---: | ---: | ---: | ---: | ---: |
| Galaxy S24 FE `20261128_133716.mp4` | 197 | 167 | 116 | 167 | 51 |
| Galaxy S24 FE `20261128_133758.mp4` | 184 | 137 | 119 | 137 | 18 |
| Lenovo TB128XU `VID_20261128_133813.mp4` | 145 | 150 | 120 | 150 | 30 |
| Lenovo TB128XU `VID_20261128_133825.mp4` | 102 | 114 | 89 | 114 | 25 |

The post-review command `./gradlew spotlessCheck build :app:compileDebugAndroidTestKotlin :core:domain:replayContinuousSession --console=plain --max-workers=4` exited successfully (289 tasks). All 1,657 app and 1,099 domain tests passed, including 10 sampler, 38 mapper, 13 stress, 10 mapper parity, and 13 session replay tests. Both checked-in recording replays had zero snapshot or cue differences and zero label mismatches.
