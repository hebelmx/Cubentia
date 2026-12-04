# GH #507 `issue-247-deferred-in-grid-fit-overridden-outside`: measurement

Date: 2026-12-04. Code: `FrameReader.locate` and `FaceLocator` at `44e492f3`. No physical device was used.

**Result: no promoted-and-overridden frame was found among the well-framed cases that could be replayed, so the code is
unchanged. The item stays open**: the recorded black-background Guided frames it asks for do not exist.

## Method

A temporary JVM test (not committed) converted each image to full-range BT.601 YUV 4:2:0, ran `FrameReader.locate`'s
steps and counted a frame as *overridden* when an acceptable promoted in-tolerance lattice was discarded for a
higher-scoring acceptable fit outside the tolerance.

## Recorded images, read with the default drawn grid

| Images | Count | Drawn grid accepted | Located inside, not promoted | Only an outside fit | No fit | Promoted (kept or overridden) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `Fixtures/live` Guided face captures | 48 | 48 | 0 | 0 | 0 | 0 |
| `device-backups-2026-11-23` live JPEGs not in the repo | 3 | 0 | 0 | 0 | 3 | 0 |
| `device-backups-2026-11-23` other JPEGs (corner and burst captures) | 65 | 1 | 14 | 46 | 4 | 0 |
| `Fixtures/corner` JPEG and PNG | 234 | 4 | 60 | 38 | 132 | 0 |

Only the first row is made of Guided Scan captures, and its faces fill the drawn grid, so no lattice search ran.

## Same pixels, drawn grid moved around a known face (synthetic placement)

The grid was placed so the face sits at scale 0.75, 0.85, 0.95 or 1.0 with offsets of 0 or ±0.2 or ±0.4 cells on each
axis. The face square is the accepted reading for the 48 `Fixtures/live` frames, and a hand-marked outline for the 24
single-face S4 photos named in `Fixtures/labeled/photo-evaluation.json` (resized to 640×480; the file's own rectangles
sit up to about half a cell off some faces, so they were not used). "Black" keeps only the face (plus 4 %) and paints
everything else near-black. "Real" keeps the photo and skips placements whose grid leaves the image.

| Source, background | Placements | Drawn grid accepted | Drawn grid blurred (no search) | Located inside, not promoted | Only an outside fit | No fit | Promoted (kept or overridden) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| live, black | 4800 | 2447 | 118 | 2235 | 0 | 0 | 0 |
| live, real | 1632 | 1309 | 18 | 305 | 0 | 0 | 0 |
| photos, black | 2400 | 882 | 2 | 1498 | 13 | 5 | 0 |
| photos, real | 1921 | 772 | 8 | 1133 | 8 | 0 | 0 |
| **Total** | **10753** | | | | | | **0** |

The harness can reach the path: an earlier pass that wrongly used the photo file's rectangles as the face square gave
20 overridden placements. Those are not counted, because the reference face (and, on black, the painted mask) was off.

The 21 "only an outside fit" photo placements are well-framed faces that would get move coaching, but no in-tolerance
fit was accepted for them, so they are not this override.

## Device logs

Logs hold numbers only and do not record promotion or a discarded inside fit, so the override cannot be counted from
them. The one Guided Scan log with per-frame lines from a build after #247 that was found
(`Cubentia-device-session-2026-12-04/b1-guided-diag.txt`, outside the repo, Galaxy S24 FE, two cancelled runs) has 112
frame lines; 4 carry move coaching. That is only an upper bound on overrides in that log, and the face's true position
in those frames is unknown. The `Fixtures/matrix` black-background experiments predate the override.

## Still unmeasured

- Guided Scan frames (pixels) recorded on a black background on the Lenovo TB128XU or the Galaxy S24 FE with a
  well-framed, off-grid or smaller face. None were found.
- Real black backgrounds, camera noise, blur, tilt and hands: the black variant is a flat painted mask on studio frames.
- Videos and the continuous Quick Scan PNG sequences (`captures/`, `RubikXplorer-recordings`) were not replayed: they
  are not Guided Scan face frames.

To settle it, a debug diagnostic would need to log when an accepted inside fit is discarded (both lattices), on a build
used for black-background Guided scans.
