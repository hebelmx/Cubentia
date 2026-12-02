# Continuous Quick Scan: wrap-up and decision input (2026-12-01)

Written when the product owner paused Quick Scan work to decide between three paths:
ship it to the beta as it is and collect feedback, squash it, or design a new Quick Scan.
It records what was built, what the evidence shows, what is still open, and where the
recordings are. Numbers come from the recordings listed below; none of them is a benchmark
(3 to 16 scans per condition).

## Bottom line

- Continuous Quick Scan now works on both test devices under some conditions, and it is
  slower than Guided Scan.
- The biggest gains came from camera work, not from the colour classifier:
  metering exposure on the detected cube (#477) and switching focus metering off.
- What still stops scans: wrong stickers that come in swaps (white and yellow, red and orange),
  and conflicts that keep reopening stickers until the recording's time cap.
- A darker exposure (about -1 EV) cuts blown-out colour readings in half on the Lenovo, but
  did not make scans finish in 40 s. It is a debug-only experiment (PR #489), not a feature.

## What was built (merged)

| Change | Issue / PR | Effect seen |
|---|---|---|
| Peak points shown in debug builds, limited to the cube outlines | #480, PR #483 | Stray dots gone; easier to judge detector behaviour |
| Exposure metered on the detected cube; re-meter policy `CubeMetering` | #477, PR #485 | Galaxy improved first; Lenovo improved only after focus metering was turned off |
| Focus metering off by default (`QUICK_SCAN_METER_FOCUS=false`) | #477 | Product owner judged the Lenovo result better with it off |
| Partial balanced solve from 40 or more ready cells | #405 (open) | Near-complete scans commit; on one recording it adds wrong stickers, kept by decision |
| Crop scripts for evidence images and videos | #482, PR #486 | `tools/crop-images.py`, `tools/crop-videos.py` |

Open and not merged: PR #489 (debug exposure offset, CI green).

## Evidence

All recordings below used the scramble `R F L U R F` unless noted. Truth net, URFDLB order:
`BBROWGYOGOWWGRBYRYOWWYGRBBRRRGGYWYYOWGGOORBYWGOOWBYBBR`. Cube ids: stla = GAN logo,
stlb = QiYi, stka = brand-logo cube, stkb = plain with no logo.

- 16 recordings, 4 cubes, black and white backgrounds, on each device: most scans end with
  the right stickers and a few wrong ones; the black background is the hardest; Lenovo
  yellow/white and red/orange are the main confusions.
- Exposure offset, Lenovo, white background, 6 recordings:

| Setting | Blown-out readings | "Colour too far" flags | Complete |
|---|---|---|---|
| 0 | about 19% | frequent | 2 of 4 |
| -0.5 EV | 16.5% | 91 and 153 in two scans | 1 of 3 |
| -1 EV | 9.4% | 0, 0 and 7 | 0 of 3 (52/0, 48/5, 52/1 stickers read/wrong at the 40 s cap) |

  Two of the -0.5 recordings differ from the scramble by 24 and 13 stickers (different cube
  state); treat them as unscorable. The cube per recording was not noted.
- Per-sample colour classifier experiment and the cubie-invariant resolver spike (#451): the
  resolver helped little with wrong stickers and may help when a few stickers are missing.

## Lessons

1. Fix the input before the classifier: exposure and focus changes moved results more than
   any threshold change.
2. Wrong stickers come in swaps. A legal-cube check (never force a label, reopen the weakest
   sticker) is a better next step for #405 than another threshold.
3. Recording needs a rule: record every scan, write down cube, background and setting, and
   keep the device log running. Several scans in this work could not be scored for lack of it.
4. A 40 s recording cap makes slow scans look like failures; time to finish without the cap
   was never measured for the -1 EV setting.
5. Synthetic data will be needed for any learned colour model (see #473); manual collection
   does not scale.

## Open issues to carry

#473 (colour confusion plan and ideas), #405 (partial solve; step 3 legal-cube snap),
#451 (resolver, kept open), #488 (progress indication while the net is empty),
#412 (frame-rate limits), #449 (mid-scan layer turns), #391.

## Where the recordings are

- In the repository: numbers of 44 sessions (`docs/evidence/quick-scan-2026-12/`) and 25 cropped
  videos (`docs/evidence/quick-scan-2026-12-videos/`).
- Full set (about 1 GB of images and 1.1 GB of videos) is outside the repository, in
  `RubikXplorer-evidence-archive/` next to the repo (compressed archives of `captures/`,
  `RubikXplorer-recordings/` and the 11-30 device sessions).
- Images and videos show hands and rooms. They go into the repository only after cropping with
  `tools/crop-images.py` and `tools/crop-videos.py` (#482).
- Every session folder has `manifest.json`, `frames.jsonl`, `snapshots.jsonl` and `images/`.
  The first three are numbers and text and are small (about 48 MB for all 40 sessions).

## Decision the product owner is weighing

| Option | For | Against |
|---|---|---|
| Ship to beta as it is | Real feedback from real cubes and lighting | Slower than Guided Scan; low-saturation cubes often incomplete |
| Squash it | Smaller app, one scan path | Loses the camera gains (#477); not tested whether Guided Scan would benefit |
| New Quick Scan later | Can start from the recordings and a synthetic-data plan | No user-visible gain soon |

Not tested: whether the camera metering (#477) would also help Guided Scan.
