# Story 10.34: image replay on the emulator (GH #497)

**Result (2026-12-05): the image replay passes on all 42 replayed sessions (6,125 image frames,
95,410 peaks, worst peak distance 4.0e-14 model-input px). The other 11 recorded sessions with images are
excluded by name because their build predates a decoder fix. This closes
`epic-10-deferred-10.34-image-replay-never-run`.** The 2 px tolerance and the count and per-sticker colour assertions are
unchanged.

## Run

- 2026-12-05, emulator `GalaxyS24FE_API36` (API 36, x86_64), headless and read-only, serial `emulator-5582`. No physical
  device.
- `ContinuousImageReplayDeviceTest`, run with `am instrument`, one pushed session per run, debug build of branch
  `test/issue-497-image-replay` with this issue's changes.
- Sessions: all 53 recorded sessions with images found in the local capture folders (2026-11-28 and 2026-12-01) and in the
  local evidence archive (the 2 of 2026-11-30). The recordings are not in the repository. All name the bundled model
  (SHA-256 `d18fb2c2fe2b…`). No candidate model was pushed.
- One extra run pushed an excluded and a replayed session together: the test passed, logged the `EXCLUDED` line and
  counted `excluded=1`.

## What was wrong, and the fix

The run of 2026-12-03 failed on 27 of 35 sessions.

| Cause | Fix |
| --- | --- |
| Per-sticker colour classes differed although the peaks matched to 4e-14 px. The peaks come from a quantised heatmap, so in `FaceLatticeFitter` neighbour distances, and the errors of different grids over the same peaks, often tie exactly. Rounding then decided the search order and which sticker became cell 0. A recorded peak has been through a model input → upright → model input round trip; a replayed one has not. | App code: the fitter snaps peak coordinates to a 2^-20 px grid (offset by a third of a step) before fitting, so copies that differ by rounding noise are bit-identical. |
| One extra replayed peak in the letterbox padding (`20261201-123409-sm-s721u1`, frame 0). The replay treated the whole 256 × 256 PNG as image. | Test path: the stored model input is decoded like a live frame (`ContinuousImageReplay`), so a peak outside the letterboxed image is dropped before it counts toward the peak cap. The recording does not say which frames were tracked-cube regions (GH #407), which fill the input, so the padding is applied only when all of its pixels are black. |
| Fewer replayed peaks on the sessions of build `b7db0fe5`, which predates `08d95086` (one peak per heatmap plateau, Refs #435). | These sessions are not replayed. The test logs `EXCLUDED <session>: <reason>` for each, and reports a skip when nothing else was pushed. |

Control: with the new replay path but the fitter as on `origin/main` (`cc0ddec8`), 27 of the 42 replayed sessions still
fail, each first on the per-sticker colour assertion. The fitter change is therefore needed.

## Does a scan result change?

The fitter is app code, so live scans are affected.

- **State replay** (`:core:domain:replayContinuousSession`, 53 recorded sessions, before and after the change): the two
  reports are identical. 41 sessions have no snapshot difference; 12 differ from their recorded snapshots in the same way
  both times. This replay feeds recorded observations to the mapper and does not rerun the fitter.
- **Refit of the recorded peaks** (a temporary JVM harness, not committed): the live fitter input was rebuilt from the
  recorded peaks, session geometry and previous tracked quads, and reproduced the recorded observations on 24,855 of
  24,916 frames of those 53 sessions. Between the old and new fitter, 5,299 of those frames differ in a face's cell order
  or in the faces found; on 35 of them the difference is more than cell order.
- **Mapper on the refitted observations:** the recorded cell colours were reordered to the new cell order and replayed
  through the mapper. Net, state, cue, snapshot kind, committed count and conflicts are identical on every frame of all
  53 sessions. 9,660 snapshots differ only in `trackedQuads` (the order of a tracked quad's corners or the local face
  names). The final exports of 3 sessions that committed no sticker hold the same face contents under other local face
  names or rotations.
- **Not covered:** the 35 frames with more than a cell-order difference kept their recorded observation (their colours
  cannot be sampled again without the full frames), and the 61 frames that were not reproduced were not compared. No
  physical-device scan was run with the change.

Which sticker is cell 0 is still arbitrary: it is now the same for the same peaks, not stable across real frame-to-frame
movement, as before.

## Per session

| Recorded | Session | Build | Image frames | Peaks | Test |
| --- | --- | --- | ---: | ---: | --- |
| 2026-11-28 | `20261128-131455-sm-s721u1` | `b7db0fe5` | — | — | excluded |
| 2026-11-28 | `20261128-131526-lenovo-tb128xu` | `b7db0fe5` | — | — | excluded |
| 2026-11-28 | `20261128-135559-sm-s721u1` | `b7db0fe5` | — | — | excluded |
| 2026-11-28 | `20261128-135722-sm-s721u1` | `b7db0fe5` | — | — | excluded |
| 2026-11-28 | `20261128-135835-sm-s721u1` | `b7db0fe5` | — | — | excluded |
| 2026-11-28 | `20261128-140019-sm-s721u1` | `b7db0fe5` | — | — | excluded |
| 2026-11-28 | `20261128-140130-sm-s721u1` | `b7db0fe5` | — | — | excluded |
| 2026-11-28 | `20261128-141040-lenovo-tb128xu` | `b7db0fe5` | — | — | excluded |
| 2026-11-28 | `20261128-141144-lenovo-tb128xu` | `b7db0fe5` | — | — | excluded |
| 2026-11-28 | `20261128-141338-lenovo-tb128xu` | `b7db0fe5` | — | — | excluded |
| 2026-11-28 | `20261128-141452-lenovo-tb128xu` | `b7db0fe5` | — | — | excluded |
| 2026-11-30 | `20261130-161232-lenovo-tb128xu` | `85e59b28` | 200 | 2546 | pass |
| 2026-11-30 | `20261130-161337-sm-s721u1` | `85e59b28` | 200 | 2671 | pass |
| 2026-12-01 | `20261201-100441-lenovo-tb128xu` | `30b7e113` | 46 | 837 | pass |
| 2026-12-01 | `20261201-100513-sm-s721u1` | `30b7e113` | 121 | 1829 | pass |
| 2026-12-01 | `20261201-100628-sm-s721u1` | `30b7e113` | 200 | 3475 | pass |
| 2026-12-01 | `20261201-100658-lenovo-tb128xu` | `30b7e113` | 184 | 3264 | pass |
| 2026-12-01 | `20261201-105708-sm-s721u1` | `97e2c085` | 92 | 1395 | pass |
| 2026-12-01 | `20261201-105729-sm-s721u1` | `97e2c085` | 200 | 3112 | pass |
| 2026-12-01 | `20261201-105827-lenovo-tb128xu` | `97e2c085` | 99 | 1695 | pass |
| 2026-12-01 | `20261201-105900-lenovo-tb128xu` | `97e2c085` | 200 | 3226 | pass |
| 2026-12-01 | `20261201-111526-sm-s721u1` | `b808305b` | 68 | 1129 | pass |
| 2026-12-01 | `20261201-111609-sm-s721u1` | `b808305b` | 58 | 974 | pass |
| 2026-12-01 | `20261201-112000-lenovo-tb128xu` | `b808305b` | 30 | 604 | pass |
| 2026-12-01 | `20261201-112105-sm-s721u1` | `b808305b` | 83 | 1356 | pass |
| 2026-12-01 | `20261201-112347-lenovo-tb128xu` | `b808305b` | 60 | 1033 | pass |
| 2026-12-01 | `20261201-113429-lenovo-tb128xu` | `b808305b` | 50 | 877 | pass |
| 2026-12-01 | `20261201-113451-lenovo-tb128xu` | `b808305b` | 140 | 2332 | pass |
| 2026-12-01 | `20261201-123322-sm-s721u1` | `b790ea56` | 123 | 2050 | pass |
| 2026-12-01 | `20261201-123351-sm-s721u1` | `b790ea56` | 77 | 1058 | pass |
| 2026-12-01 | `20261201-123409-sm-s721u1` | `b790ea56` | 135 | 2099 | pass |
| 2026-12-01 | `20261201-123444-sm-s721u1` | `b790ea56` | 200 | 2974 | pass |
| 2026-12-01 | `20261201-123527-sm-s721u1` | `b790ea56` | 113 | 1861 | pass |
| 2026-12-01 | `20261201-123550-sm-s721u1` | `b790ea56` | 87 | 1272 | pass |
| 2026-12-01 | `20261201-123649-sm-s721u1` | `b790ea56` | 148 | 2214 | pass |
| 2026-12-01 | `20261201-123745-sm-s721u1` | `b790ea56` | 175 | 2746 | pass |
| 2026-12-01 | `20261201-123838-lenovo-tb128xu` | `b790ea56` | 200 | 3002 | pass |
| 2026-12-01 | `20261201-123931-lenovo-tb128xu` | `b790ea56` | 172 | 2446 | pass |
| 2026-12-01 | `20261201-124017-lenovo-tb128xu` | `b790ea56` | 200 | 2963 | pass |
| 2026-12-01 | `20261201-124109-lenovo-tb128xu` | `b790ea56` | 200 | 2995 | pass |
| 2026-12-01 | `20261201-124208-lenovo-tb128xu` | `b790ea56` | 200 | 3201 | pass |
| 2026-12-01 | `20261201-124303-lenovo-tb128xu` | `b790ea56` | 87 | 1345 | pass |
| 2026-12-01 | `20261201-124331-lenovo-tb128xu` | `b790ea56` | 200 | 2852 | pass |
| 2026-12-01 | `20261201-124421-lenovo-tb128xu` | `b790ea56` | 89 | 1443 | pass |
| 2026-12-01 | `20261201-142000-sm-s721u1` | `ecb894a9` | 200 | 3265 | pass |
| 2026-12-01 | `20261201-142035-sm-s721u1` | `ecb894a9` | 200 | 3278 | pass |
| 2026-12-01 | `20261201-142126-lenovo-tb128xu` | `ecb894a9` | 200 | 3203 | pass |
| 2026-12-01 | `20261201-142647-lenovo-tb128xu` | `ecb894a9` | 88 | 1448 | pass |
| 2026-12-01 | `20261201-142739-lenovo-tb128xu` | `ecb894a9` | 200 | 3192 | pass |
| 2026-12-01 | `20261201-142835-lenovo-tb128xu` | `ecb894a9` | 200 | 3366 | pass |
| 2026-12-01 | `20261201-142952-lenovo-tb128xu` | `ecb894a9` | 200 | 3183 | pass |
| 2026-12-01 | `20261201-143041-lenovo-tb128xu` | `ecb894a9` | 200 | 2570 | pass |
| 2026-12-01 | `20261201-143127-lenovo-tb128xu` | `ecb894a9` | 200 | 3029 | pass |
