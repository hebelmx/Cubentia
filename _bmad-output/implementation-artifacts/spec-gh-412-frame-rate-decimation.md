---
title: 'Continuous Quick Scan frame-rate decimation (GitHub #412)'
type: 'bugfix'
created: '2026-11-30'
status: 'done'
baseline_revision: 'c2040125e6e42d012fecc39d0f16cef50aedd8d2'
review_loop_iteration: 1
followup_review_recommended: false
context: []
warnings: []
deferred: []
---

<intent-contract>

## Intent

Continuous Quick Scan used tracking thresholds calibrated at 30 frames per second. CameraX keeps the latest frame while analysis runs, so slower devices see larger movements and take longer to reach per-frame limits. Device timing in [issue #406](https://github.com/hebelmx/RubikXplorer/issues/406#issuecomment-7284490436) measured 13.6–14.3 analysed fps on Lenovo TB128XU and 29.0 fps on Galaxy S24 FE.

Compare full-rate and decimated JVM replays for tracking breaks, pending fragments and completion. If decimation hurts, use elapsed time for displacement and streak limits. Verify that the regrip recovers at the measured Lenovo rate, the clutter case preserves baseline correct readings, and timed replays commit zero wrong stickers. The layer-turn scenario must latch a twist and withhold incorrect stickers.

## Boundaries

Keep existing observation quality and centre confirmation thresholds. Use neutral observations in the pure JVM mapper. Keep CameraX wiring within the flag-gated camera source set and recordings within the debug-only writer. Legacy recordings and callers that supply no intervals retain the frame-count rules.

</intent-contract>

## Implementation

- `ContinuousFaceletMapper.kt` scales displacement from 42% to at most 90% of the tracked edge using elapsed time since that geometry was updated. The inherited timing rules use 99 ms for empty frames and master and confirmed-pending misses, and 165 ms for layer-turn evidence. A tentative fragment expires after 33 ms of misses, normally on the first miss at device rates. Matches beyond the original displacement limit require usable centre colour on both sides of the match. A matching confirmed centre can stand in for an obscured previous sample. A 250 ms gap can expire tracking immediately on a miss. Two consecutive qualifying observations are required to latch a twist.
- `ScanFrameSource.kt` and `ContinuousScanPipeline.kt` pass the sensor time through the live engine. Skipped frames do not advance the previous analysed timestamp. An invalid timestamp breaks the timestamp pair and uses a nominal interval once timing has started.
- `ContinuousSessionWriter.kt`, `ContinuousSession.kt` and `ContinuousSessionReplay.kt` store and replay the interval used by the mapper. Older recordings omit this optional value and replay with the original rules. New timed recordings require the updated replay reader.
- `ContinuousFrameRateDecimationTest.kt` scores identical neutral replay inputs at each cadence with and without time scaling. `ContinuousScanPipelineIntervalTest.kt` covers conversion, skipped frames, discontinuities and reset. The existing camera source and writer tests cover the live timestamp and recording handoffs.

## Acceptance and evidence

- Device analysis rate and per-stage timing are recorded for both models. [Timing evidence](https://github.com/hebelmx/RubikXplorer/issues/406#issuecomment-7284490436)
- The JVM replay emits the full comparison in the Gradle test report. A tracking break counts a transition from a master with tracked geometry to one without it. Pending starts count each new fragment including replacements. The replay uses the first frame of each stride as its starting phase. The 33 ms full-rate replay approximates the S24 FE. The 72 ms replay approximates the measured Lenovo cadence and takes every second frame. The 100 ms replay takes every third frame as a separate stress condition.
- The product owner clarified that universal 54-sticker completion is outside this tracking fix. The finger-occlusion and clutter sequence finishes with five correct centres at the Lenovo cadence on both decimation phases, with either mapper mode. For the first phase the four detected down-face centre qualities are 0.031, 0.107, 0.350 and 0.058. Even if all four reach the mapper, only the 0.350 sample clears its existing robust-sample floor. That falls below the 0.40 centre quality sum required to solve non-centre stickers. The phase-0 run has zero master tracking breaks or pending fragments, so widening the tracking match cannot supply the missing evidence.

Each table entry gives the baseline and scaled results as **correct stickers / wrong stickers**, followed by **tracking breaks / pending starts**. The full-rate inputs finish every scan scenario with 54 correct stickers and zero wrong in both modes.

| Scenario | Lenovo cadence, baseline → scaled | Stress cadence, baseline → scaled |
|---|---|---|
| Scrambled stickered regrip | 54/0, 1/1 → 54/0, 1/1 | 46/0, 1/1 → 46/0, 1/1 |
| Pastel stickerless colour drift | 54/0, 0/0 → 54/0, 0/0 | 0/0, 0/2 → 0/0, 0/0 |
| Logo centre and glare | 54/0, 0/1 → 54/0, 0/1 | 5/0, 0/3 → 46/0, 0/0 |
| Symmetric regrip | 38/5, 1/3 → 54/0, 1/1 | 5/0, 1/2 → 54/0, 2/2 |
| Finger occlusion and clutter | 5/0, 0/0 → 5/0, 0/0 | 4/0, 1/1 → 4/0, 1/1 |
| Start with no white visible | 54/0, 0/0 → 54/0, 0/0 | 54/0, 0/0 → 54/0, 0/0 |
| Mid-scan layer turn | Twist at source frame 86 → 82 | Twist at source frame 90 → 81 |

The mid-scan turn commits no wrong stickers and stays intentionally incomplete. The 165 ms streak sums the frame intervals associated with consecutive qualifying observations. The synthetic turn happens before the matcher can see the twist evidence.

At 100 ms, the initial wider search dropped the clutter case from four correct readings to zero and raised tracking breaks from one to two. Holding the old displacement limit while using timed expiry restored four correct readings. Scaling displacement while holding the old expiry still produced zero. The centre-colour guard recovers all four readings while preserving the 54/54 regrip result at the measured Lenovo rate. The test checks that the clutter case preserves the baseline readings and does not add tracking breaks.

## Review Triage Log

| Finding | Disposition |
|---|---|
| The replay skipped strict completion in several cases and omitted tracking and fragment metrics | Added comparative metrics and documented the occlusion limitation and the clarified scope. |
| Live recording would diverge from replay | Recorded the applied interval and added round-trip coverage for timed and legacy inputs. |
| CameraX and sampler-failure timestamp paths lacked coverage | Added assertions through the source test and the existing failed-sampler recovery test. |
| Invalid timestamps could charge already-analysed time twice or switch thresholds mid-streak | Re-anchor sensor time after invalid input and use the nominal interval in a timed scan until valid delivery resumes. |
| Rounding a very large nanosecond delta could overflow | Round quotient and remainder. |
| A merge could reset the age of old pending geometry | Carry the tracked age across the merge. |
| Timed twist signals could bridge missing or unscorable frames | Clear unsupported twist streaks in timed scans and after long gaps. Keep the omitted-timing parity path. |
| Confirmed-pending timeout lacked targeted coverage and tentative misses used a fixed frame count | Verify the confirmed timeout at 250 ms and use a 33 ms timeout for tentative fragments. |
| Report described an analyser latency percentile as a frame-rate measurement | Use the reported device cadence and label 100 ms a stress case. The measured streak latency starts with qualifying observations. |
| The low-rate crop can outrun a previous frame's region | The pipeline already forces a full-frame read after losing fitted faces. The neutral mapper benchmark cannot measure crop effects. |
| The nullable interval can box on JVM | Removed the allocation-free claim. Nominal values are cached, and the analyser needs no extra clock read. |

## Verification

Run `./gradlew spotlessCheck build`. The comparison can be reproduced with
`./gradlew :core:domain:test --tests '*ContinuousFrameRateDecimationTest*'`.

## Status note — 2026-12-01

The `done` status describes this spec's build run (PR #471). The frame-interval scaling it adds is **switched off** on `main`: commit `c04caa33` (merged in PR #478) stops the pipeline passing a frame interval to the mapper, because the 2026-11-30 session notes link it to a Galaxy regression. The seven tests in `ContinuousScanPipelineIntervalTest` are disabled. GitHub #412 stays open; follow-up `gh-412-revalidate-frame-interval-scaling` in `sprint-status.yaml`.
