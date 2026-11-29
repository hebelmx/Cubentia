---
title: 'Quick Scan keeps clean bright stickers readable'
type: 'bugfix'
created: '2026-11-28'
status: 'done'
baseline_revision: 'c17916b3c97bd78186ac9ee8771e48ebd058e875'
review_loop_iteration: 0
followup_review_recommended: true
context: ['{project-root}/AGENTS.md']
warnings: []
deferred:
  - summary: >-
      Replay full-resolution phone recordings under torch-on and bright-exposure conditions.
    evidence: |-
      The requested recordings are tracked in issue #413. The sampler fixtures cover RGB and YUV input in the JVM. The synthetic mapper replays use prebuilt observations. Neither evidence set measures live phone glare or downstream completion with full-resolution phone pixels.
    location: >-
      Continuous Quick Scan phone recording replay
    severity: medium
---

<intent-contract>

## Intent

Brightness alone marks clean white, tinted white and pastel yellow stickers as glare in Continuous Quick Scan. Low observation quality can leave bright stickers unread and keep the glare cue active.

Use evidence of a specular spot within the sampled sticker pixels. Preserve the conservative rejection of fully washed-out samples near the RGB ceiling, where the sampler has lost the sticker colour.

## Boundaries & Constraints

Use the same sample classification for RGB and live YUV and for ordinary cells and the logo-tolerant center. Use the retained center corner samples without assuming a contiguous grid. Keep the sampler's existing scratch storage and the mapper's quality floor.

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Bright stickers | Clean neutral white around RGB 245, warm/cool tinted white, bright pastel yellow | No glare and cell quality at least 0.5 on a sharp frontal face | No error expected |
| Center with a logo | Bright sticker around a dark center logo | No glare, bright sticker colour and center quality at least 0.5 | Existing center sampling rejects the outlier corner |
| Localized reflection | Near-neutral bright highlight with a saturated sticker surround | Glare cue and substantially lower quality for the affected sticker | Keep other cells readable |
| Lost colour | Near-neutral channels at the RGB ceiling throughout the sample | Glare cue and low quality | Preserve the existing conservative handling |

</intent-contract>

## Code Map

- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSampler.kt` contains the shared sample summarization, existing per-cell colour statistics and quality penalties.
- `app/src/camera/kotlin/dev/cubentia/app/camera/FrameReader.kt` demonstrates the Guided Scan distinction between a specular highlight and clean white. Its grid geometry differs from the continuous sampler.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSamplerTest.kt` renders synthetic faces, converts them to YUV and exercises the public sampler paths.
- `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt` consumes sample quality and glare. It is read-only context for this issue.

## Tasks & Acceptance

**Execution**

- `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSamplerTest.kt` adds a failing regression for clean bright samples and covers localized and fully washed-out reflections.
- `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContinuousFaceSampler.kt` distinguishes localized highlights from bright uniform surfaces within the existing statistics pass.

**Acceptance criteria**

- Given the matrix inputs, when sampled through RGB and live YUV, then the sampler produces the specified quality and glare outcomes.
- Given the seven Continuous Quick Scan synthetic stress scenarios, when replayed, then completed mappings reach 54/54 with zero known wrong stickers under the existing assertions.
- Given the full-resolution phone footage from issue #413, when the torch-on and bright-exposure sessions are replayed, then verify clean bright stickers stay readable and glare remains detectable. This issue stays open pending those recordings.

## Spec Change Log

## Review Triage Log

### 2026-11-28 — Review pass

- Verdicts: 9 findings — high 0, medium 4, low 5, false 0, maybe-false 0
- Findings:
  - `[medium]` `[patch]` A smooth bright ramp can satisfy both color ratios. The 16-column input with RGB (238,234,194) and a three-level-per-column ramp yields one highlight column and nine saturated columns. The sampler now checks highlight extent and contrast.
  - `[medium]` `[patch]` A neutral sample with 94% RGB 254 and 6% RGB 231 has standard deviation 5.46 and a washed-out median. A 90% near-ceiling threshold now catches it, with a 93.75% RGB and YUV fixture.
  - `[low]` `[defer]` Domain stress tests pass precomputed observations to the mapper. They verify mapper regressions. The separately tracked full-resolution phone replay must verify production camera input through the complete pipeline.
  - `[low]` `[reject]` A strongly different center corner can be discarded before classification. This is the existing logo-tolerant sampling contract, and a reflection in discarded pixels cannot lower the quality of the retained color. The fixture verifies glare within a retained corner.
  - `[low]` `[patch]` The clean bright fixtures checked quality but omitted color values. They now assert median RGB within five levels per channel on both paths.
  - `[medium]` `[patch]` A strong pastel ramp creates a bright band across the sample. The 16-column input with B increasing from 185 to 245 reaches the highlight threshold in two columns. The spatial check rejects bands spanning the ordinary sample or an individual retained center corner, and tests cover both.
  - `[low]` `[patch]` The bright-white fixtures lacked a negative case with a small saturated artifact. A sparse colored mark now exercises the saturated-surround gate in the RGB and YUV tests.
  - `[medium]` `[patch]` A faint pastel ramp can reach the count thresholds while its luminance spread stays below seven. The spatial check rejects the band, and the contrast check keeps compact low-contrast variations from triggering glare.
  - `[low]` `[defer]` The learner-visible readiness and glare cue depend on how the camera samples reach the mapper. The production sampler tests exercise the gate inputs. Validation on the full-resolution phone recordings remains open.

### 2026-11-28 — Independent acceptance review

- Verdicts: 1 finding — high 0, medium 1, low 0, false 0, maybe-false 0
- Findings:
  - `[medium]` `[patch]` A compact RGB 250 reflection covering 12 by 12 of a 16 by 16 sample can replace the median while aggregate contrast remains low. A strict majority of near-ceiling pixels now qualifies a compact highlight on a saturated surround. The exact input reproduces the previous failure. The RGB and YUV tests require a glare flag and quality at or below 0.12 at level 250, and a readable result at level 249.

### 2026-11-28 — Independent acceptance follow-up

- Verdicts: 1 finding — high 0, medium 1, low 0, false 0, maybe-false 0
- Findings:
  - `[medium]` `[patch]` A compact highlight can control the median just below the washout boundary. The majority check now uses the existing highlight floor of 239 within the compact, saturated-surround case. The regression exercises levels 238, 239, 249, and 250. Uniform clean white at 249 stays readable.

## Verification

- `./gradlew :app:testDebugUnitTest --tests '*ContinuousFaceSamplerTest' :core:domain:test --tests '*ContinuousStressScenariosTest' --console=plain --max-workers=4`
- `./gradlew spotlessCheck build --console=plain --max-workers=4`

## Auto Run Result

- `ContinuousFaceSampler.kt` checks for a localized near-neutral highlight on a saturated sticker. It evaluates each retained center corner separately. The classifier keeps low-contrast shading readable and penalizes washed-out samples or compact highlights that can replace the sampled color.
- `ContinuousFaceSamplerTest.kt` exercises RGB and YUV sampling. It covers warm and cool whites, bright and shaded yellow, a center logo, center-patch geometry, sparse color contamination, localized glare, and the washout and highlight boundaries.
- The internal review addressed two medium findings and two low test gaps. The independent acceptance review addressed the compact highlight's ability to replace the median, with the final regression covering both sides of the existing highlight threshold. The triage log records the retained center behavior and follow-up verification.
- The follow-up verification is the full-resolution torch-on and bright-exposure phone replay tracked in issue #413. Actual sensor exposures and camera-specific highlight shapes remain unverified.
- `./gradlew :app:testDebugUnitTest --tests '*ContinuousFaceSamplerTest' --console=plain --max-workers=4` passed with 12 tests and zero failures. The exact majority fixture remained readable at RGB 238 and was penalized at 239, 249 and 250. Uniform 249 stayed readable.
- `./gradlew :core:domain:test --tests '*ContinuousStressScenariosTest' --console=plain --max-workers=4` passed with 10 tests and zero failures. The six completed synthetic scans reached 54/54 with zero wrong stickers. The mid-scan twist stopped with zero wrong stickers.
- `./gradlew spotlessCheck build --console=plain --max-workers=4` passed on the final files.
- Independent `./gradlew spotlessCheck build :app:compileDebugAndroidTestKotlin :core:domain:replayContinuousSession --console=plain --max-workers=4` passed. Both default synthetic replay sessions had zero snapshot or cue differences and zero label mismatches.
