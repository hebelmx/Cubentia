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
