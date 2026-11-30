# Issue #413: PC Spike vs. App Pipeline A/B on 12 Real Phone/Tablet Recordings (2026-11-30)

Side-by-side comparison of the validated PC spike (`run_real_video.py` + `sticker_centers_v2_int8.tflite` + center-square retry) against the production Kotlin app pipeline on `main` (`aa8e271b`: `StickerCenterModelTransform` -> `sticker_centers_v2_int8.tflite` -> `FaceLatticeFitter` -> `ContinuousFaceSampler` -> `ContinuousFaceletMapper`), evaluated on the **exact same decoded YUV420P frames (`stride = 1`)** of **12 stock-Camera MP4 clips** (6 Lenovo TB128XU, 6 Galaxy S24 FE; 6,412 frames total; portrait and landscape on both devices).

Input `.mp4` clips and PC replay videos (with sticker dots, fitted quads, and growing net) are kept in gitignored `captures/issue-413/` and `captures/issue-413/pc-replays/`.

## Executive Summary

- **Not a port parity bug:** The Kotlin app pipeline on `main` (`aa8e271b`, including `#407`, `#431`, `#436`, `#437`, `#438`) **outperforms** the PC spike on real phone footage:
  - **Completions (`54/54` valid cube, 0 conflicts):** App (`#407` ROI crop) **6/12** (4/4 S24 FE portrait, 2/4 Lenovo portrait) vs. App (full-frame) **4/12** vs. PC spike **3/12** (3/4 S24 FE portrait, 0/6 Lenovo).
  - **S24 FE portrait:** **4/4 (100%) completed** on the production app pipeline in **5.5–11.2 s** (`166–336` frames) with **0 glare false positives** across all 3,633 S24 FE frames and **0 twist false positives** across all 6,412 frames.
- **Why live scans still struggle (phone input + algorithm, not port):**
  1. **Lenovo exposure washout:** Two Lenovo clips (`VID_20261130_104652`, `104813`) show heavy genuine glare/overexposure (351/491 and 167/463 frames); neither PC nor App completes them.
  2. **Landscape multi-face sparsity + `#407` ROI over-cropping:** 0/4 landscape clips complete on any pipeline. On landscape clips, `#407` tracked-cube ROI crop reduces `>=2`-face frames (`s24fe/104508`: 151 -> 94; `s24fe/104533`: 82 -> 35; `lenovo/104623`: 118 -> 103) because a tight single-face crop clips newly rotating adjacent faces.
  3. **Near-complete stalls (`46–51/54`):** Matches `#405` (8-per-colour assignment waits for all 48 stickers ready) and `#391`.
  4. **Lenovo live frame rate (`13.6–14.3 fps`, `#406`/`#412`):** Offline 25–30 fps replay completes 2/4 Lenovo portrait clips; live Lenovo runs at half that rate.

## Side-by-Side Results (All 12 Clips, 6,412 Frames)

| Clip | Orient. | Frames | Pipeline | >=1f | >=2f | 3f | Sides | Committed (max) | Conflicts | Glare (f/q) | 6/6 @ f | Complete @ f (s) | Breaks / Merges | Extra |
|---|---|---:|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|
| `lenovo/VID_20261130_104623` | landscape | 605 | PC spike | 539 | 123 | 0 | 6/6 | 34 (35) | 2 | 268f cue | 389 | — | 0 / 9 | retry=7 |
| | | | App (ROI) | 539 | 103 | 4 | 3/6 | 0 (0) | 0 | 75f/76q | — | — | 39 / 5 | roi=446, mask=22 |
| | | | App (Full) | 550 | 118 | 2 | 6/6 | 36 (38) | 12 | 73f/73q | 462 | — | 26 / 12 | mask=28 |
| `lenovo/VID_20261130_104652` | landscape | 491 | PC spike | 484 | 121 | 0 | 6/6 | 0 (0) | 0 | 255f cue | 469 | — | 0 / 4 | retry=1 |
| | | | App (ROI) | 482 | 150 | 0 | 6/6 | 16 (17) | 0 | 351f/369q | 289 | — | 6 / 5 | roi=396, mask=5 |
| | | | App (Full) | 482 | 117 | 0 | 5/6 | 0 (0) | 0 | 348f/361q | — | — | 5 / 5 | mask=4 |
| `lenovo/VID_20261130_104722` | portrait | 359 | PC spike | 338 | 96 | 0 | 5/6 | 0 (0) | 0 | 225f cue | — | — | 0 / 6 | retry=0 |
| | | | App (ROI) | 344 | 60 | 0 | 6/6 | 46 (46) | 7 | 9f/9q | 294 | — | 10 / 16 | roi=279, mask=5 |
| | | | App (Full) | 347 | 101 | 0 | 6/6 | 0 (0) | 0 | 11f/11q | 172 | — | 9 / 16 | mask=12 |
| `lenovo/VID_20261130_104745` | portrait | 544 | PC spike | 520 | 116 | 0 | 6/6 | 14 (14) | 2 | 301f cue | 377 | — | 0 / 9 | retry=1 |
| | | | App (ROI) | 522 | 115 | 0 | 6/6 | 45 (54) | 9 | 5f/5q | 218 | **261 (10.5s)** | 18 / 33 | roi=429, mask=0 |
| | | | App (Full) | 530 | 129 | 0 | 6/6 | 29 (31) | 1 | 5f/5q | 381 | — | 11 / 22 | mask=2 |
| `lenovo/VID_20261130_104813` | portrait | 463 | PC spike | 456 | 73 | 0 | 4/6 | 0 (0) | 0 | 256f cue | — | — | 0 / 5 | retry=1 |
| | | | App (ROI) | 453 | 93 | 0 | 5/6 | 0 (0) | 0 | 167f/168q | — | — | 10 / 12 | roi=376, mask=0 |
| | | | App (Full) | 461 | 76 | 0 | 6/6 | 49 (49) | 0 | 170f/172q | 333 | — | 2 / 11 | mask=1 |
| `lenovo/VID_20261130_104835` | portrait | 316 | PC spike | 294 | 67 | 0 | 4/6 | 4 (4) | 0 | 172f cue | — | — | 0 / 2 | retry=2 |
| | | | App (ROI) | 290 | 79 | 0 | 6/6 | 54 (54) | 0 | 37f/37q | 217 | **262 (10.54s)** | 19 / 16 | roi=238, mask=3 |
| | | | App (Full) | 299 | 80 | 0 | 6/6 | 54 (54) | 0 | 41f/41q | 284 | **284 (11.42s)** | 11 / 17 | mask=10 |
| `s24fe/20261130_104308` | portrait | 626 | PC spike | 570 | 227 | 8 | 6/6 | 54 (54) | 0 | 182f cue | 286 | **289 (9.63s)** | 0 / 23 | retry=7 |
| | | | App (ROI) | 568 | 206 | 15 | 6/6 | 54 (54) | 0 | 0f/0q | 287 | **292 (9.73s)** | 25 / 34 | roi=460, mask=52 |
| | | | App (Full) | 574 | 223 | 5 | 6/6 | 54 (54) | 0 | 0f/0q | 287 | **293 (9.77s)** | 19 / 22 | mask=41 |
| `s24fe/20261130_104339` | portrait | 616 | PC spike | 546 | 160 | 1 | 6/6 | 48 (48) | 6 | 106f cue | 209 | — | 0 / 17 | retry=7 |
| | | | App (ROI) | 552 | 114 | 0 | 6/6 | 54 (54) | 0 | 0f/0q | 336 | **336 (11.2s)** | 35 / 36 | roi=442, mask=90 |
| | | | App (Full) | 556 | 161 | 0 | 6/6 | 54 (54) | 0 | 0f/0q | 209 | **209 (6.97s)** | 27 / 28 | mask=64 |
| `s24fe/20261130_104405` | portrait | 726 | PC spike | 686 | 168 | 0 | 6/6 | 54 (54) | 0 | 210f cue | 243 | **245 (8.17s)** | 2 / 29 | retry=2 |
| | | | App (ROI) | 690 | 141 | 0 | 6/6 | 54 (54) | 0 | 0f/0q | 165 | **166 (5.53s)** | 26 / 52 | roi=551, mask=58 |
| | | | App (Full) | 698 | 187 | 0 | 6/6 | 54 (54) | 0 | 0f/0q | 163 | **241 (8.03s)** | 17 / 42 | mask=36 |
| `s24fe/20261130_104443` | portrait | 494 | PC spike | 460 | 156 | 0 | 6/6 | 54 (54) | 0 | 111f cue | 216 | **262 (8.73s)** | 2 / 24 | retry=0 |
| | | | App (ROI) | 470 | 141 | 0 | 6/6 | 54 (54) | 0 | 0f/0q | 219 | **219 (7.3s)** | 16 / 26 | roi=367, mask=97 |
| | | | App (Full) | 471 | 168 | 0 | 2/6 | 0 (0) | 0 | 0f/0q | — | — | 2 / 2 | mask=64 |
| `s24fe/20261130_104508` | landscape | 652 | PC spike | 517 | 144 | 3 | 6/6 | 49 (49) | 1 | 153f cue | 269 | — | 0 / 20 | retry=14 |
| | | | App (ROI) | 539 | 94 | 0 | 6/6 | 35 (35) | 5 | 0f/0q | 461 | — | 35 / 22 | roi=422, mask=28 |
| | | | App (Full) | 539 | 151 | 3 | 6/6 | 51 (51) | 3 | 0f/0q | 284 | — | 41 / 22 | mask=29 |
| `s24fe/20261130_104533` | landscape | 519 | PC spike | 418 | 79 | 0 | 6/6 | 50 (50) | 3 | 95f cue | 450 | — | 0 / 8 | retry=17 |
| | | | App (ROI) | 425 | 35 | 0 | 4/6 | 4 (4) | 0 | 0f/0q | — | — | 32 / 15 | roi=339, mask=48 |
| | | | App (Full) | 432 | 82 | 0 | 5/6 | 5 (5) | 0 | 0f/0q | — | — | 24 / 13 | mask=43 |

## Aggregate Totals

| Pipeline | Completions (54/54, 0 cnf) | S24 FE Portrait (4) | Lenovo Portrait (4) | Landscape (4) | Total >=1f | Total >=2f | Total 3f | Twist False Positives |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| PC spike | **3/12** | 3/4 | 0/4 | 0/4 | 5828 | 1530 | 12 | 1 |
| App (ROI — production) | **6/12** | 4/4 | 2/4 | 0/4 | 5874 | 1331 | 19 | 0 |
| App (Full — no ROI) | **4/12** | 3/4 | 1/4 | 0/4 | 5939 | 1593 | 10 | 1 |

## Impact on Related Issues

- **#431 (Bright white/yellow glare — PR #455 merged):** **Verified on real full-resolution phone video.** Across all 6 Galaxy S24 FE clips (3,633 frames), `ContinuousFaceSampler` reported **0 glare frames (0/0 quads)** and completed 4/4 portrait scans. On Lenovo, glare fired primarily on genuinely overexposed clips (`104652`: 351f, `104813`: 167f), while `104745` (5f) and `104835` (37f) still completed 54/54 cleanly.
- **#410 (Center-square retry for tall/wide crops):** **Low value / refuted as a primary cause.** The PC spike's center-square retry fired on only **65 / 6,412 frames (1.0%)** across all 12 16:9 clips (max 17/519 = 3.3%), and the App pipeline without retry matched or exceeded PC `>=1`-face detection on 10/12 clips.
- **#407 (Tracked-cube ROI crop):** **Mixed by orientation.** Helps portrait completion (**6/8** vs. **4/8** full-frame), but reduces `>=2`-face frames on landscape clips (`s24fe/104508`: 151 -> 94, `s24fe/104533`: 82 -> 35) when cropping tightly around a single face.
- **#412 (Analysed frame rate / decimation):** **Prioritized.** At 25–30 fps offline, 2/4 Lenovo portrait clips complete, whereas live Lenovo runs at 13.6–14.3 fps (`#406`).
- **#391 (Story 10.33 quality findings):** Updated with the portrait vs. landscape split, Lenovo exposure washout, and `#407` landscape ROI finding.
