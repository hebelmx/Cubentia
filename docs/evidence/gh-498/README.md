# GH #498: Quick Scan debug tooling evidence (2026-12-03)

Developer tooling only. Baseline for every comparison: `main` at `8eeacb12`.

## With no switch set, the mapper decides as main does

All 44 committed real-phone sessions under `docs/evidence/quick-scan-2026-12/`, the sessions in `Fixtures/continuous/` and
the nine parity sessions that exist on `main` were replayed with `:core:domain:replayContinuousSession` on `main` and on the
branch: the reports are byte-identical (the parity report apart from the section of the new D4 session). Three of the 44 real
sessions differ from their own recording, on `main` and on the branch alike (both `436-sessions`, and Lenovo
`20261201-123838` in `473-recordings-b790ea56`).

## Deviation switches

`MapperDeviation` plus the `internal` mapper constructor. `MapperParityReplayTest` checks that all switches together give
mapper.py's predictions, that every listed difference needs its labelled deviation (plus any named in `alsoCausedBy`), that a
wrong label fails by name, and that the current mapper is never worse on the synthetic evidence than the mapper with only
that deviation switched.

Findings:

- **I405 was uncatalogued.** Commit `d14b9b72` (balanced solve from 40 ready cells, mapper.py needs 48) had no deviation id.
  It is now catalogued and switchable. It is the real reason the D2 session's frame 116 differs: the entry needs D2, I405
  and I432 switched together.
- **The D2 verdict is empty on its synthetic evidence.** Switching D2 alone changes nothing there since I405.
- One D4 cue entry of `pyspike-d4-pastel-strong-cast-v1` (frames 113-119) needs I434 switched as well.
- Some entries are removed by either of two switches and name the second in `alsoCausedBy`: D4 alone also removes the
  D3-labelled entries of frames 94-95 of the D3 session, and D2 alone the two I432 entries of frame 107.

## Decisive D4 session

`pyspike-d4-regrip-red-blue-cast-v1`: the current mapper commits 54 stickers, 0 wrong, COMPLETE; with D4 switched it commits
none (PARTIAL), as mapper.py does. It was picked from 60 synthetic variants (6 base scenarios, 5 casts, 2 cast windows). It
was the only variant that decided the outcome, and none favoured the switched side. It shows that D4 can matter, not how
often it does. Its manifest records `buildCommit` `8eeacb12` although that commit's exporter lacks the scenario: it was
exported from the working tree before the change was committed.

## Recorded real-phone sessions

[real-session-deviations.md](real-session-deviations.md), regenerated with `./gradlew :core:domain:reportMapperDeviations`.
The recorded observations are replayed (the detector is not rerun). Truth scores apply only to the 20 sessions that
`docs/handoff-quick-scan-wrapup-2026-12-01.md` ties to the recorded scramble (`473-recordings-b790ea56` and
`473-exposure-runs-lenovo` without `142739` and `142835`); the other 24 only show that decisions differ.

| Deviation | Real data | Scored sessions that differ: better / same / worse for the current mapper | What it shows |
| --- | --- | --- | --- |
| D1 | exercised | 0 / 1 / 0 | Not worse, on a single scored session. In unscored `477-after` S24 FE `105708` the current mapper completes and the switched one does not. |
| D2 | exercised | 1 / 6 / 1 | **Not confirmed.** |
| D3 | exercised | 3 / 7 / 4 | **Not confirmed.** |
| D4 | exercised | 0 / 6 / 3 | **Not confirmed**; no scored session favours it. |
| I401 | exercised | 2 / 5 / 1 | **Not confirmed.** |
| I402 | **no real data** | none differ | Neither confirmed nor refuted. |
| I405 | exercised | 0 / 10 / 1 | No scored session favours it (no verdict). |
| I432 | exercised | 2 / 10 / 0 | Consistent with its keep verdict. |

Sessions where the current mapper scores worse (wrong of committed; current against switched). Reported only: #498 changes no
verdict behaviour.

| Deviation | Session | Current | Switched |
| --- | --- | --- | --- |
| D2 | S24 FE `123444` | 7 of 47 | 5 of 46 |
| D3 | Lenovo `143041` | 5 of 48 | 3 of 48 |
| D3 | Lenovo `143127` | 1 of 52 | 0 of 51 |
| D3 | Lenovo `123838` | 10 of 42 | 2 of 48 |
| D3 | Lenovo `124017` | 11 of 45 | 9 of 45 |
| D4 | Lenovo `142952` | 0 of 52, LOST_TRACKING | 0 of 54, COMPLETE |
| D4 | Lenovo `143127` | 1 of 52 | 0 of 52 |
| D4 | S24 FE `123444` | 7 of 47 | 5 of 47 |
| I401 | Lenovo `124331` | 6 of 39 | 5 of 40 |
| I405 | Lenovo `123838` | 10 of 42 | 1 of 40 |

## Pinned regeneration check

Both exporters were rerun into a directory under `build/` with `--with opencv-python-headless==5.1.0.95 --with numpy==2.5.5`
(cv2 reports 5.1.0; PyPI has no `5.1.0` release, so the pin names the package version). All 40 files of the ten sessions match
with line endings ignored, except the `buildCommit` line of the nine manifests that existed before this change.

## Debug timing line

`Fixtures/diagnostics/quick-scan-timing-run-lines.txt` is shared: `ScanDiagnosticsTimingLineTest` (`:app`) requires the lines
`ContinuousStageTimings` and `ScanDiagnostics` produce to equal it up to the device, and `QuickScanMeasurementTest`
(`:core:domain`) parses it. fps now leaves out idle gaps above 1 s between a frame's end and the next frame's start.

## Regenerated reader outputs

Both were stale; neither drift comes from this change.

- `docs/spikes/oq-8-recognition-matrix.md`: commit `0df3a7e5` (2026-11-20) added ten logs to `Fixtures/matrix` without
  regenerating the report (seven guided cells and three `experiment*` logs the tool lists as skipped). Run on the logs of
  `915ebdff`, today's tool reproduces the old report exactly. Guided runs go from 9 to 24; the new cells have no truth, so
  the sticker accuracy figures are unchanged, while the all-device guided accepted median goes from 31.3 s (MET) to 60.2 s
  (MISSED). The report's hand-written release recommendations are unchanged and describe the earlier data.
- `docs/evidence/10-23/kotlin-reads.json`: the committed file is byte-identical to an export at `44ef3e8f` (2026-11-23). It
  changes with Story 10.21 (`21b10311`, then `c2ffa83e`; later commits leave the output as it is today), which uses a saved
  calibration only when the captured centres match it. All 60 held-out corner faces now fail that match and are read without
  it (`secondRead` `cal` to `norm`); 2 of the 12 live faces changed too. Over 648 stickers the `self` read goes from 558 to
  450 correct (confident and wrong: 46 to 144), and `gated` from 558 to 450 (23 to 135).
  `docs/evidence/10-23/evaluation.md` and `evaluation-10-20.md` were computed from earlier reads and were not re-evaluated.
  This drift is in the two-corner reader that only the evaluation tools call; shipped Quick Scan is
  `ContinuousFaceletMapper`, which takes only a threshold constant from `QuickScanClassification`. The `self` read
  changes because an unmatched saved calibration is no longer used to fill colors missing from the first hold
  (Story 10.21). `evaluation.md` and `evaluation-10-20.md` predate the regenerated reads and were not re-run.

## Second batch (2026-12-05)

Product-owner decision 2026-12-05: fix the four items left from #409, #414 and #415; the two #411 items
(`issue-411-deferred-real-clip-confirmation`, `issue-411-deferred-i401-early-twist-variant`) are not planned. Baseline:
`main` at `6d14e5a5`. JVM and Robolectric on the Linux development host; no device or emulator run.

| Item | Outcome | Proof |
| --- | --- | --- |
| `issue-409-deferred-inlier-flags-nearest-cell` | Fixed. The fitter reports the matched cells (`FittedFace.inlierCells`) in all three of its matching paths; the overlay marks those. The fit itself is unchanged. | `FaceLatticeFitterTest` (90 parity faces, the temporal prior, one missing sticker); `ContinuousScanPipelineDebugViewTest`: an inlier peak lying nearest cell 1 but matched to cell 0 marks cell 0. |
| `issue-409-deferred-overlay-types-in-release` | Fixed. See below. | Class listing, `DebugViewPolicyTest`, `FixtureWriterCompositionFunctionalTest`, `ContinuousSessionWriterBindingTest`. |
| `issue-414-deferred-double-copy-while-recording` | Fixed. The recording tap's buffer is filled once; the debug view reads it on the analyzer thread before the frame ends (the tap reuses it no earlier than its next `modelInputBuffer`). | `ContinuousScanPipelineModelInputTest`: one copy on a recorded frame with the view on, same bytes in the file buffer and the thumbnail; one copy on a frame with no recorded image. |
| `issue-415-deferred-debug-recording-full-frame` | Not fixed in this batch; decided and fixed in the third batch below. | |

### Debug views out of release

The overlay types, the model-input thumbnail, the runtime toggle, the code that builds and draws them and their Hilt
binding moved to `app/src/camera/debug`, package `dev.cubentia.app.camera.debugview`. Shipped code keeps a data-free port
(`ContinuousFrameProbe`, `ContinuousFrameLayer`), bound optionally as the Story 10.34 session recording is. The release
constants `QUICK_SCAN_DEBUG_VIEW` and `QUICK_SCAN_PEAK_POINTS` are gone.

`compileReleaseKotlin` on `6d14e5a5` emitted `ContinuousDebugOverlay` (and its `Companion`), `DebugLattice`, `DebugPeak`,
`ModelInputThumbnail` and `QuickScanDebugView` under `dev/cubentia/app/camera/`. On this change it emits none of them.

Gate: `check<Variant>FixtureWriter` (part of `check` for every non-debuggable variant; CI runs it for `cornerR8` and
`release011`) now also applies `DebugViewPolicy`: no class in `dev/cubentia/app/camera/debugview/`, and none of the debug
view class names in any other package. It reads compiled classes before R8, so it does not depend on shrinking.

### Debug recording and the area outside the preview

Not changed. Removing that area from what a recording keeps conflicts with:

- AD-9 (Frames) and Story 10.34: the session keeps the ordered **detector inputs** of the same pipeline a Learner uses,
  and `ContinuousImageReplayDeviceTest` requires the stored input to give the recorded sticker-center count, each center
  within 2 px, and the same per-sticker colours.
- GH #415: in continuous mode the detector reads the whole analysis frame (or a square around the tracked cube), not the
  preview crop. `ContinuousFullFrameReadTest` reads and tracks a face lying wholly outside the preview.

So a stored input with that area blanked would lose recorded peaks (and the network's output near the blanked border may
change too), and image replay would fail or compare something the live scan did not see. Options, each a product-owner
decision:

1. **Recommended:** keep the exact input on the operator's device, record the preview region in the session manifest, and
   have the step that copies a session into `Fixtures/continuous` blank the outside area or refuse the images. Replay of
   the original stays exact; the repository never gets the area. It narrows the item to what is committed.
2. Blank the area at recording time, and amend AD-9 and Story 10.34 so image replay compares only peaks well inside the
   preview.
3. Record no images when the preview crops the frame (state replay unaffected; image replay lost for those sessions).

The product owner accepted the current behaviour on 2026-11-28; until the choice is made the earlier advice holds: check
curated frames before committing them.

### Behaviour

Release, benchmark, `cornerR8` and `release011`: no visible change. Debug: the same overlay, peak points and thumbnail; a
filled lattice dot now means the fitter matched a peak to that cell.

### Verification

All on this change, `--no-daemon`, JDK 25.

| Command | Outcome |
| --- | --- |
| `./gradlew spotlessCheck build` | BUILD SUCCESSFUL; `:app:testDebugUnitTest` 2,129 tests, 0 failures, 7 skipped; `:core:domain:test` 1,141, 0 failures |
| `./gradlew :app:assembleDebugAndroidTest` | BUILD SUCCESSFUL |
| `./gradlew -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest :app:checkCornerR8ShadowReader :app:checkCornerR8FixtureWriter` | BUILD SUCCESSFUL |
| `release011` gates, as the CI job "R8 and release011 guards" runs them | BUILD SUCCESSFUL |
| `./gradlew -p build-logic test` | BUILD SUCCESSFUL, 227 tests, 0 failures |

Release proof: the compiled classes of `release`, `benchmark`, `cornerR8` and `release011` hold no debug view class (the
`debug` build holds 11), and the `dex` files of the release, benchmark and `cornerR8` APKs hold no
`camera/debugview` or `quickScan:debug` string (the debug APK holds 41 lines).

## Third batch (2026-12-05): repository copies keep only the preview

Product-owner decision 2026-12-05, option 1 above ("protect the repo"):
`sprint-change-proposal-2026-12-05-po-protect-repo-frames.md`. Baseline: `main` at `0a21147b`. JVM, Robolectric and
Python on the Linux development host; **no device or emulator run**.

| Requirement | How | Proof |
| --- | --- | --- |
| The device recording keeps the exact detector input | The writer stores the same bytes as before. | `ContinuousSessionWriterTest`: a pixel outside the region is in the stored PNG. |
| The session records the preview region | `frames.jsonl` `preview`, per stored image, since the tracked-cube square changes the input from frame to frame. Computed from the viewport crop, the preview's size and the input's letterbox, 3 upright pixels inside the edge; absent when the preview size is unknown. | `StickerCenterPreviewRegionTest`: at four rotations, three pane shapes, full and tracked-square reads, two frames that differ only outside the shown area give identical input bytes everywhere inside the region. `ContinuousScanPipelineModelInputTest`, `ContinuousSessionWriterTest`. |
| A repository copy is blanked, or its images refused | `tools/continuous-session-copy.py copy`; all images are read and blanked before anything is written. | `tools/test_continuous_session_copy.py`. |
| A gate for committed images | `continuous-session-copy.py check`: CI Tier 1 (a `docs/evidence` change skips Tier 3) and `:checkContinuousFrames` in `check`. | Same tests; `CiWorkflowTest`, `CheckFixtureSizeTaskTest`. |
| A blanked copy claims no exact replay | Manifest `imagesBlankedOutsidePreview`; image replay excludes it by name; the state replay report says so. | `ContinuousImageReplayTest`, `ContinuousSessionJsonTest`. |

Committed sessions at this change: 56 (12 under `Fixtures/continuous/`, 44 under `docs/evidence/quick-scan-2026-12/`),
all numbers only; **0 image files, 0 gate failures**. Nothing was deleted or rewritten. Their `frames.jsonl` still name
images that are not committed, as before; the originals, which have no recorded region, can only be copied without images.

Limits: the gate sees files, not intent. A session image renamed and moved out of its session outside
`Fixtures/continuous/`, or packed in an archive or a video, is not recognised. The region is trusted as recorded.

Gate limits narrowed (2026-12-07, Story 12.18 desk item `issue-498-deferred-copy-gate-limits`):

- `copy` writes `blankedRegionsSha256` (the image names with their regions) into the manifest; `check` fails when the
  regions in `frames.jsonl` no longer match it, so a region widened after the copy (a full-frame region, say) fails.
  Still trusted: a region edited on the device copy before `copy` runs, or regions and digest edited together.
- `check` also fails on any file outside a session that is a 256 x 256 8-bit RGB PNG by its header, whatever its name
  or folder. Still not recognised: an image re-encoded to another format or size, or packed in an archive or a video.
  The repository held no such PNG when this was added.
- Inside a git work tree a failing `git ls-files` (git missing, an unsafe-directory refusal) is an error (exit 2), not a
  walk of every file; the walk, which reads ignored raw pulls under `captures/`, is kept only for a root outside any work
  tree (the tests).
- `:checkContinuousFrames` fails with a message naming python3 when it is not on PATH.

Checked: `python3 tools/test_continuous_session_copy.py` 12 tests OK; `check` on `main` at `d3a26a9d`: 103 sessions,
0 image files, 0 problems; `./gradlew --no-daemon spotlessCheck :checkContinuousFrames` and the build-logic
`CiWorkflowTest` and fixture tests pass. The python3-missing message was not exercised on a machine without python3.

### Verification

All on this change, `--no-daemon`, JDK 25.

| Command | Outcome |
| --- | --- |
| `./gradlew spotlessCheck build` (includes `:checkContinuousFrames`) | BUILD SUCCESSFUL; `:app:testDebugUnitTest` 2,135 tests, 0 failures, 7 skipped; `:core:domain:test` 1,142, 0 failures |
| `./gradlew :app:assembleDebugAndroidTest` | BUILD SUCCESSFUL |
| `./gradlew -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest :app:checkCornerR8ShadowReader :app:checkCornerR8FixtureWriter` | BUILD SUCCESSFUL |
| `release011` gates, as the CI job "R8 and release011 guards" runs them | BUILD SUCCESSFUL |
| `./gradlew -p build-logic test` | BUILD SUCCESSFUL, 227 tests, 0 failures |
| `python3 tools/test_continuous_session_copy.py`; `continuous-session-copy.py check` | 8 tests OK; 56 sessions, 0 image files, 0 problems |

Not run: any device or emulator test, including `ContinuousImageReplayDeviceTest` (compiled only). Open action item
`issue-498-device-protected-copy`.
