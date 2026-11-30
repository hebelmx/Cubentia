# Story 10.37 continuous Quick Scan performance

The acceptance target is a Lenovo TB128XU live analyzer median of **50 ms or less**. The existing instrumented pipeline test also checks **20 ms or less** on the Galaxy S24 FE. Pipeline timings below start with a prepared YUV frame and run the detector, fitter, sampler, and mapper. The live analyzer additionally includes CameraX delivery and conversion, and the test varied the input according to its own protocol.

## XNNPACK thread count

Measured on both physical devices on 2026-11-30. Each run repeated the same 720 × 1280 YUV420 frame from the Galaxy clip `20261130_104308` at 2 seconds. The instrumented test used the production pipeline and bundled model, with 18 warm-up frames, a 60-second measurement window, and 7 seconds between runs. It changed only the interpreter options for the thread comparison. Thermal service reported status 0 at the start and end of every window.

| Device | Threads | Frames | Inference p50 / p95, ms | Prepared-frame pipeline p50 / p95, ms |
|---|---:|---:|---:|---:|
| Lenovo TB128XU | 2 | 769 | **31.22 / 31.97** | 73.46 / 123.96 |
| Lenovo TB128XU | 3 | 789 | 31.29 / 32.05 | 71.68 / 121.38 |
| Lenovo TB128XU | 4 | 796 | 31.29 / 31.98 | 70.57 / 120.72 |
| Galaxy S24 FE | 2 | 2,232 | 7.67 / 7.87 | 24.36 / 47.82 |
| Galaxy S24 FE | 3 | 2,284 | 7.64 / 7.83 | 23.77 / 47.32 |
| Galaxy S24 FE | 4 | 2,288 | 7.63 / 7.82 | 23.71 / 47.26 |

Retain two threads. The Galaxy inference median varied by just 0.04 ms and the Lenovo inference median was lowest with two threads. These runs used the intermediate strong-peak-first fitter, before the shared-edge refinement was bounded. The next section tracks latency for the later build.

## Input buffer

The same YUV conversion was run with either the existing preallocated heap array and one bulk copy or a preallocated direct buffer with one indexed write per channel. Each run alternated the test order over 400 samples after 30 warm-up pairs. The two variants produced byte-identical 196,608-byte model inputs.

| Device | Heap array + bulk copy p50 / p95, ms | Direct per-channel writes p50 / p95, ms |
|---|---:|---:|
| Lenovo TB128XU | **7.70 / 8.45** | 17.88 / 18.47 |
| Galaxy S24 FE | **3.04 / 3.18** | 7.04 / 7.25 |

Retain the heap array and bulk copy. The recorder continues to copy the detector's preallocated input array.

## Pipeline acceptance

`LiteRtStickerCenterDetectorDeviceTest.endToEndPipelineMeetsPhysicalR8LatencyBudgetAndRejectsNegatives` runs 60 synthetic positive frames and 15 cube-free negatives. The 640 × 480 test produced these results on the same devices and date:

| Device | Main p50 / p90, ms | Candidate p50 / p90, ms | Budget, ms | Candidate positive frames with a face | Candidate negatives with zero faces |
|---|---:|---:|---:|---:|---:|
| Lenovo TB128XU | 88.06 / 146.49 | 89.12 / 149.36 | 50 | 60/60 | 15/15 |
| Galaxy S24 FE | 30.95 / 57.38 | 31.30 / 61.49 | 20 | 60/60 | 15/15 |

Main was built at `aa8e271b`. The initial candidate took 114.04 ms on Lenovo and 44.30 ms on Galaxy. The strong-peak-first search and bounded shared-edge refinement brought the final candidate close to current main. Both versions exceeded the device test's absolute limits. The instrumented test stopped at the first resolution after the latency assertion.

The live device gate is still open. It uses **Solve → Quick Scan** and the analyzer timing diagnostics from issue #406.

## Full-resolution clip replay

Main and the candidate ran the same 6,411 decoded YUV420 frames from the 12 [phone recordings](../issue-413-pc-vs-app-ab-2026-11-30.md) used for issue #413. FFmpeg passed through each decoded frame once at its original resolution and display orientation. A desktop runner fed the matching Kotlin `ContinuousScanPipeline` on each revision, including its production region-of-interest behavior. The runner evaluated the bundled model with desktop XNNPACK. It used the peak thresholds and limits from each revision. This replay measures pipeline behavior on recorded input. The physical performance gate uses Android timing.

The candidate completed eight clips, up from seven, and preserved every previously completed clip. Frames with two or more fitted faces increased from 1,266 to 1,487 (17.5%). Tracked-to-untracked transitions decreased from 270 to 260 (3.7%). Neither run reported a layer twist. The corpus supplies no independent sticker truth labels or per-frame face annotations, so the face counts are a recall proxy and completion means the app produced a validated cube state. The separate checked-in labeled mapper fixtures supply sticker correctness evidence.

| Clip | Frames | ≥2 fitted faces, main → candidate | Tracking breaks, main → candidate | First completion frame, main → candidate | Peak committed, main → candidate |
|---|---:|---:|---:|---:|---:|
| `lenovo/VID_20261130_104623` | 605 | 92 → 121 | 37 → 32 | — → — | 44 → 39 |
| `lenovo/VID_20261130_104652` | 491 | 149 → 169 | 6 → 5 | — → — | 21 → 0 |
| `lenovo/VID_20261130_104722` | 359 | 47 → 56 | 10 → 12 | — → 183 | 50 → 54 |
| `lenovo/VID_20261130_104745` | 544 | 118 → 131 | 21 → 20 | 261 → 261 | 54 → 54 |
| `lenovo/VID_20261130_104813` | 463 | 93 → 119 | 11 → 12 | 373 → 339 | 54 → 54 |
| `lenovo/VID_20261130_104835` | 316 | 81 → 82 | 18 → 16 | 264 → 154 | 54 → 54 |
| `s24fe/20261130_104308` | 626 | 210 → 240 | 22 → 26 | 289 → 290 | 54 → 54 |
| `s24fe/20261130_104339` | 616 | 110 → 127 | 34 → 33 | 209 → 209 | 54 → 54 |
| `s24fe/20261130_104405` | 726 | 127 → 139 | 28 → 25 | 166 → 166 | 54 → 54 |
| `s24fe/20261130_104443` | 494 | 141 → 165 | 17 → 11 | 265 → 275 | 54 → 54 |
| `s24fe/20261130_104508` | 652 | 76 → 98 | 34 → 34 | — → — | 52 → 52 |
| `s24fe/20261130_104533` | 519 | 22 → 40 | 32 → 34 | — → — | 4 → 47 |

Two already-partial Lenovo landscape clips committed fewer stickers at their peak. The second dropped from 21 to zero. Two Galaxy completions took 1 and 10 additional frames, respectively. Three Lenovo portrait clips completed earlier or reached completion for the first time.

### Live Lenovo follow-up

On 2026-11-30, the operator ran **Solve → Quick Scan** on the Lenovo TB128XU with debug revision `7219fbdd5330e2204ce444ebf95896f3fc751fe5`. From 16:44:03 through 16:44:11 CST, five two-second windows covered 114 analyzed frames and 126 face observations. The analyzer medians were 116.5, 91.4, 79.3, 70.4, and 72.2 ms. Every window exceeded 50 ms. Once the cube left view, zero-face windows returned to about 49 ms. The screen showed 0/6 sides mapped when checked afterward. The live acceptance gate remains open.
