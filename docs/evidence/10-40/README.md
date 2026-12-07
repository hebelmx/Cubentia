# Story 10.40: device evidence (2026-12-07)

Quick Scan on the free-order reader (`FreeFaceScan`) in the debug build, from the Solve tab, on the Lenovo TB128XU
(the minimum device) and the Galaxy S24 FE. One operator, one stickered cube, office light, torch off. The build was
the part B working tree on commit `17962ede`. The numbers come from the debug timing lines in logcat
(`quickScan timing window` every two seconds, `quickScan timing run` at the end of a scan).

No recording, screenshot or log is in the repository. Story 10.41 records the sessions that are kept.

## Scans

| Device | Reader | Cube | Result | Time | Decodes | Decode ms (p50 / p95 / max) |
|---|---|---|---|---|---|---|
| Galaxy S24 FE | free-order | checkerboard (U2 D2 R2 L2 F2 B2) | accepted, right cube (PO) | about 11 s from the first face read (34 s on the screen, 18 s of it with no cube in view) | 12 | 33 / 83 / 83 |
| Lenovo TB128XU | free-order | checkerboard | Scan Review with the right cube (PO) | about 18 s | 17 | 36 / 207 / 207 |
| Galaxy S24 FE | free-order | random scramble | accepted, right cube (PO) | 17 s on the screen | 12 | 16 / 32 / 32 |
| Lenovo TB128XU | continuous mapper (`-PquickScanReader=CONTINUOUS`) | same random scramble | not finished after 32 s | - | - | - |
| Lenovo TB128XU | free-order | same random scramble | Scan Review with the right cube (PO) | about 14 s | 13 | 49 / 64 / 64 |
| Lenovo TB128XU | free-order | same random scramble, recorded | accepted | 127 frames | 9 | see the replay check |
| Galaxy S24 FE | free-order | same random scramble, recorded | accepted | 177 frames | 7 | see the replay check |

The PO confirmed the checkerboard and noted that the mapper was very likely to fail that pattern. The two recorded
scans of the random scramble, one per device, accepted the same cube:
`WOWRWBGRBYWBRRROBWWWROGBGYBYGYWYOYBOBYRGOYROOOGRGBWGYG` (URFDLB net).

## Lenovo: decode time

- Random scramble: 13 decodes, 3 to 64 ms.
- Checkerboard: 17 decodes; the first ten took 4 to 43 ms, the last seven 101 to 207 ms.

The story's first limit (p95 under 100 ms) was missed on the checkerboard. **PO decision 2026-12-07:** that limit is
dropped; the decode time is measured and reported, and the frame-rate limit stays.

## Lenovo: analyser frame rate, same scramble and light

Two-second windows with the cube in view, the first (warm-up) window left out.

| Reader | Windows | Frames per second | Mean |
|---|---|---|---|
| Continuous mapper | 13 | 11.5 to 15.0 | 13.3 |
| Free-order | 6 | 12.6 to 14.0 | 13.1 |

The free-order reader is about 1.5% below the mapper; the limit is 10%. This is one scan per reader.

## Replay check of the recorded sessions

`./gradlew :core:domain:replayFreeFace --args='OUT.jsonl ROOT sessions'` on the two sessions pulled from the devices:

    20261207-114726-lenovo-tb128xu 9 decodes, 1 accepted, 114 ms, check: 0 differing of 9 decodes
    20261207-114746-sm-s721u1 7 decodes, 1 accepted, 53 ms, check: 0 differing of 7 decodes

Both manifests say reader `free-order`, outcome `COMPLETE`, not defective, 0 capture skips.

## Limits

- Few scans: three per device with the free-order reader and one with the mapper. Story 10.41 is the measured gate
  (at least 10 written-scramble scans per device).
- The random scramble was not written down. The PO compared the result with the cube on both devices and confirmed
  it; the two recorded scans also read the same cube independently.
- Decode time depends on the cube and grows during a scan.
- TalkBack was not exercised on a device.
