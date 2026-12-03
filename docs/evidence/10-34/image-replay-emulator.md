# Story 10.34: image replay on the emulator (GH #497)

**Result: `epic-10-deferred-10.34-image-replay-never-run` stays open. The replay test was run, and fails as written on 27 of
35 recorded sessions; 8 pass.** The test was not weakened to make it pass. Two limits apply to this record:

- The failure causes and the per-frame counts below come from a temporary logging variant of the test that was never
  committed, so they cannot be reproduced from this repository.
- The run used a build made before the review fixes; it was not repeated.

On the 25 sessions of 2026-12-01 that variant counted the recorded number of peaks on 4,093 of 4,094 image frames.

## Run

- 2026-12-03, emulator `GalaxyS24FE_API36` (API 36, x86_64), headless, serial `emulator-5580`. No physical device.
- `ContinuousImageReplayDeviceTest`, run with `am instrument`, one pushed session per run, debug build of branch
  `test/issue-497-quickscan-test-gaps`: baseline `cc634b31` plus this issue's changes, built before they were committed
  (then committed as `9c01d81b`; later review fixes were not replayed).
- Sessions: every recorded session with images in the two local capture folders (35: 10 recorded 2026-11-28 with build
  `b7db0fe5`; 25 recorded 2026-12-01 with builds `b790ea56` and `ecb894a9`; Lenovo TB128XU and Galaxy S24 FE). The
  recordings are not in the repository. All name the bundled model (SHA-256 `d18fb2c2fe2b…`).
- No candidate model was pushed.

## Test verdict

| Recorded | Sessions | Pass | Fail | Image frames in the passing sessions | Peaks in them | Worst peak distance in them (model-input px) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 2026-12-01 | 25 | 8 | 17 | 1,176 | 18,339 | 4.0e-14 |
| 2026-11-28 | 10 | 0 | 10 | — | — | — |

## Why it fails

Counted with a temporary logging variant of the test that did not stop at the first difference (not committed).

| Cause | Sessions affected | Frames | Evidence |
| --- | --- | --- | --- |
| Per-sticker colour classes differ although the peaks are equal | 17 of the 2026-12-01 sessions | 30 of 4,093 frames with equal counts | Peaks differ by at most 4.0e-14 px and scores not at all. With both peak sets rounded to 1e-6 px, all 30 frames give identical classes. The lattice fitter's cell order flips on floating-point noise (one case checked by hand is a quarter turn of one face). |
| One extra replayed peak in the letterbox padding | `20261201-123409-sm-s721u1` (also has one colour frame) | 1 of 135 (frame 0) | The extra peak is on black padding at model-input (238, 9). Live decoding drops peaks outside the image; the replay treats the whole 256 × 256 PNG as image. |
| Fewer replayed peaks than recorded | all 10 sessions of 2026-11-28 | 895 of 1,990 (1,223 peaks) | Their build `b7db0fe5` predates `08d95086` (deduplicate heatmap plateaus in `decodePeaks`, Refs #435). Median distance of a missing peak to its nearest replayed one 1.6 px; 1,137 of 1,223 within 6 px. The 1,095 frames with equal counts match to 0 px. Per-sticker colour was not compared for these sessions. |

## Per session

| Recorded | Session | Image frames | Test | Frames with a different peak count | Frames with different colour classes |
| --- | --- | ---: | --- | ---: | ---: |
| 2026-12-01 | `20261201-142126-lenovo-tb128xu` | 200 | pass | 0 | 0 |
| 2026-12-01 | `20261201-142000-sm-s721u1` | 200 | fail | 0 | 1 |
| 2026-12-01 | `20261201-142035-sm-s721u1` | 200 | pass | 0 | 0 |
| 2026-12-01 | `20261201-142647-lenovo-tb128xu` | 88 | fail | 0 | 1 |
| 2026-12-01 | `20261201-142739-lenovo-tb128xu` | 200 | fail | 0 | 3 |
| 2026-12-01 | `20261201-142835-lenovo-tb128xu` | 200 | fail | 0 | 2 |
| 2026-12-01 | `20261201-142952-lenovo-tb128xu` | 200 | pass | 0 | 0 |
| 2026-12-01 | `20261201-143041-lenovo-tb128xu` | 200 | fail | 0 | 2 |
| 2026-12-01 | `20261201-143127-lenovo-tb128xu` | 200 | fail | 0 | 1 |
| 2026-12-01 | `20261201-123838-lenovo-tb128xu` | 200 | fail | 0 | 2 |
| 2026-12-01 | `20261201-123931-lenovo-tb128xu` | 172 | fail | 0 | 1 |
| 2026-12-01 | `20261201-124017-lenovo-tb128xu` | 200 | fail | 0 | 3 |
| 2026-12-01 | `20261201-124109-lenovo-tb128xu` | 200 | fail | 0 | 3 |
| 2026-12-01 | `20261201-124208-lenovo-tb128xu` | 200 | fail | 0 | 1 |
| 2026-12-01 | `20261201-124303-lenovo-tb128xu` | 87 | fail | 0 | 1 |
| 2026-12-01 | `20261201-124331-lenovo-tb128xu` | 200 | pass | 0 | 0 |
| 2026-12-01 | `20261201-124421-lenovo-tb128xu` | 89 | pass | 0 | 0 |
| 2026-12-01 | `20261201-123322-sm-s721u1` | 123 | pass | 0 | 0 |
| 2026-12-01 | `20261201-123351-sm-s721u1` | 77 | pass | 0 | 0 |
| 2026-12-01 | `20261201-123409-sm-s721u1` | 135 | fail | 1 | 1 |
| 2026-12-01 | `20261201-123444-sm-s721u1` | 200 | fail | 0 | 3 |
| 2026-12-01 | `20261201-123527-sm-s721u1` | 113 | fail | 0 | 1 |
| 2026-12-01 | `20261201-123550-sm-s721u1` | 87 | pass | 0 | 0 |
| 2026-12-01 | `20261201-123649-sm-s721u1` | 148 | fail | 0 | 1 |
| 2026-12-01 | `20261201-123745-sm-s721u1` | 175 | fail | 0 | 3 |
| 2026-11-28 | `20261128-141040-lenovo-tb128xu` | 200 | fail | 102 | not read |
| 2026-11-28 | `20261128-141144-lenovo-tb128xu` | 200 | fail | 92 | not read |
| 2026-11-28 | `20261128-141338-lenovo-tb128xu` | 200 | fail | 107 | not read |
| 2026-11-28 | `20261128-141452-lenovo-tb128xu` | 200 | fail | 109 | not read |
| 2026-11-28 | `20261128-131455-sm-s721u1` | 200 | fail | 73 | not read |
| 2026-11-28 | `20261128-135559-sm-s721u1` | 190 | fail | 78 | not read |
| 2026-11-28 | `20261128-135722-sm-s721u1` | 200 | fail | 86 | not read |
| 2026-11-28 | `20261128-135835-sm-s721u1` | 200 | fail | 86 | not read |
| 2026-11-28 | `20261128-140019-sm-s721u1` | 200 | fail | 78 | not read |
| 2026-11-28 | `20261128-140130-sm-s721u1` | 200 | fail | 84 | not read |

## Open

- The colour comparison needs a stable form (or the fitter a stable cell order on near ties) and the padding peak must be
  filtered before the test can pass on real recordings.
- Sessions recorded before `08d95086` cannot match the current decoder's peak count.
