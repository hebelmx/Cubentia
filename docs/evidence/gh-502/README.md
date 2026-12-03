# GH-502 evidence: Manual Cube Editor and Solve tab follow-ups

Code: commit `f9e80b09` on `fix/issue-502-color-editor`. Baseline ("before"): `0e15d6bd`. Date: 2026-12-02.

## Tests

`./gradlew --no-daemon spotlessCheck build :app:compileDebugAndroidTestKotlin :app:assembleBenchmark` passed.
Results and the test names of the touched classes are in [test-output.txt](test-output.txt).

| #502 item | Proof |
|---|---|
| Draft selection and face tab across a tab switch | `AppShellSolveTest.theSelectedStickerAndShownFaceSurviveATabSwitch`, `SolveFlowViewModelTest.theEditorReopensWhereItWasAfterATabSwitch` |
| Turned note across a tab switch | `AppShellSolveTest.theTurnedNoteSurvivesATabSwitch`, `aTabSwitchWhileTheTurnSearchIsPendingSearchesAgainOnReturn` |
| Compact update cue replay | `ManualCubeEditorCompactTest`: "a cue set on a face the view moved away from never plays on return" |
| Paint tests, compact and 200% | `ManualCubeEditorCompactTest`: "paint mode sets the shown face's stickers and keeps going across faces", "a locked swatch with its glyph keeps its check inside it at 200 percent" |
| Swatch duplicate action | `ManualCubeEditorTest`: "a swatch offers TalkBack the lock action once" (semantics; not listened to with TalkBack) |
| Cue-ring pixels, tab-dot pixels | `ManualCubeEditorColorPixelTest` (Robolectric native graphics) |
| Saveable keys include the initial set (both items) | `ManualCubeEditorTest`: "a changed initial set alone starts the editor over with paint mode off" |
| Turn search off the main thread | `ManualCubeEditorStateTest` and `ManualCubeEditorTest` held-dispatcher tests, "the turn search runs on the default dispatcher unless one is provided"; Lenovo timing below |

## Lenovo frame timing (turn-search paint)

Lenovo TB128XU, Android 13, `benchmark` build (release-like), installed with `adb install -r`, driven by adb taps in
the Solve tab's colour editor. Cube `R U F' D2 L B' R2 U'` entered with Up turned 180 degrees, so the 48th paint runs the
search and turns Up. Each run: fresh editor, then `dumpsys gfxinfo reset`, one action, 1.5 s, `dumpsys gfxinfo framestats`
(idle: no tap; mid: the 21st paint; search: the 48th paint). 15 runs per build, in the order before 10, after 10,
before 5, after 5. No cube was accepted; each entry was closed with *Discard*.

Median (range) over 15 runs:

| Window | Build | Worst frame, ms | Worst frame up to sync (UI thread), ms | p99, ms | Janky frames, % | Slow UI thread frames |
|---|---|---|---|---|---|---|
| search paint | before | 77.9 (59.6-120.5) | 57.5 (39.1-97.7) | 73 (38-121) | 6.0 (3.0-14.4) | 5 (2-9) |
| search paint | after | 53.9 (41.0-71.0) | 34.9 (21.8-52.2) | 53 (40-69) | 6.0 (2.0-9.6) | 4 (1-8) |
| mid-entry paint | before | 48.5 (37.2-58.3) | 33.8 (22.3-41.1) | 46 (32-57) | 4.0 (2.0-8.4) | 3 (1-6) |
| mid-entry paint | after | 44.1 (30.8-56.5) | 25.9 (17.2-39.8) | 40 (30-53) | 4.0 (0-9.2) | 2 (0-5) |
| idle | before | 29.9 (25.6-43.3) | 9.3 (7.4-25.1) | 29 (25-42) | 0 (0-5.3) | 0 (0-1) |
| idle | after | 30.4 (26.2-49.4) | 10.4 (6.7-27.7) | 29 (24-44) | 0 (0-59.0, one outlier window) | 0 (0-13) |

Reading: moving the search off the main thread cut the search paint's worst frame by about 24 ms (median) and its
UI-thread part by about 23 ms. **The paint still drops frames**: so does every ordinary paint on this tablet, on both
builds, and the janky-frame share did not change. The search paint's worst frame stays somewhat above a mid-entry
paint's (it also redraws the turned face, the note and *Accept*; that cause was not profiled).

Against [release-device-session 6.8](../release-device-session/README.md) (2026-11-24, **debug** build: search paint
18-27% janky, p99 65-113 ms, 9-22 slow UI-thread frames; mid paint 10.6%, p99 53 ms): those figures are from a debug
build, so compare the before and after rows above with each other, not with 6.8.

Raw numbers: [gfx/lenovo-runs.json](gfx/lenovo-runs.json); the median run's dump per build:
[before](gfx/lenovo-before-median-search-paint.txt), [after](gfx/lenovo-after-median-search-paint.txt).

## Screen behaviour

| Shot | What it shows |
|---|---|
| [emu-compact-after-tab-switch](shots/emu-compact-after-tab-switch.png) | Emulator `GalaxyS24FE_API36` (450 dpi, as the phone): selection, face tab and turned note after Learn and back |
| [emu-compact-200pct-after-resume](shots/emu-compact-200pct-after-resume.png) | The same editor at 200% font |
| [emu-compact-200pct-paint-mode](shots/emu-compact-200pct-paint-mode.png) | Paint mode at 200% font: locked swatch outline and check |
| [lenovo-after-tab-switch](shots/lenovo-after-tab-switch.png) | Lenovo, committed build: selection and turned note after Library and back |
| [galaxy-after-tab-switch](shots/galaxy-after-tab-switch.png) | Galaxy S24 FE, committed build: the same on the compact layout |

Status and system bars are cropped. Devices after the session: Lenovo `font_scale` 1.0, `accelerometer_rotation` 0,
`user_rotation` 0; Galaxy 1.0, 1, 0 (all unchanged). Screen timeout and lock were not touched; no app data was cleared,
no cube accepted, no solve or lesson started. Both devices now have the committed `benchmark` build installed.
