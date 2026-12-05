# GH #497: Quick Scan test gaps, verification record

**Result: with a 60 ms schedule fuzz the scan route tests pass; the controls listed below fail when the protection they
remove is gone.** There is no such control for the net drawing test, the wait guard source scan, the `captureEnded`
camera predicate or the cap-stopped outcome.
**The partly anchored off-reference turn (below) is closed as not planned, not fixed** (product owner,
2026-12-03). The image replay, which failed on 27 of 35
sessions on 2026-12-03, passes on every replayed session since 2026-12-05
([../10-34/image-replay-emulator.md](../10-34/image-replay-emulator.md)).

All runs 2026-12-03 on the Linux development host (JVM and Robolectric).

## Schedule fuzz

```sh
./gradlew --no-daemon :app:testDebugUnitTest --tests '*RouteTest' -Pcubentia.scheduleFuzzMs=60 --rerun
```

`ScanScheduleFuzz` (test sources only) saturates `Dispatchers.IO` with random-length sleeps and queues random sleeps on
the scan analyzer executor. Without the property nothing is delayed.

| Run | Tests | Failures | Skipped |
| --- | ---: | ---: | ---: |
| Fuzz 60 ms, runs 1-3 (before the cap-stop change) | 151 each | 0 | 0 |
| Fuzz 60 ms, at commit `9c01d81b` | 152 | 0 | 0 |
| Fuzz 60 ms, after the review fixes (route, session writer and controller, unread wiring and guard tests) | 222 | 0 | 0 |

A `-Pcubentia.scheduleFuzzMs` value that is not a non-negative integer (checked with `60ms`) fails the run.

### The old waits under the same fuzz

`issue-400-deferred-other-route-waits-unpumped` asks for the old waits to be fuzzed before they change. This was done
after the change, by temporarily restoring the seven route test classes and `ScanCameraWait.kt` as of baseline
`cc634b31`, changed only to set the scan screen up through `setupScan`, and running them against this branch's production
code. **No stall or failure was reproduced:** 3 runs, 151 tests each, 0 failures, 0 skipped. The files were then restored.

| Listed wait (line numbers as of the #400 fix, `99ad1f2a`) | Kind | Stalled or failed |
| --- | --- | --- |
| `CaseRecognitionRouteTest.kt:125` (`isFinishing`) | no pump | no, 0 of 3 runs |
| `ContinuousQuickScanRouteTest.kt:731` (phase is Review) | no pump | no, 0 of 3 runs |
| `ContinuousQuickScanRouteTest.kt:484` (calibration loaded, rationale node) | pump only | no, 0 of 3 runs |
| `QuickCheckRouteTest` `host.state` waits | no pump | no, 0 of 3 runs |
| `ScanRouteTest.kt:500` and `:538` (view model phase) | pump only | no, 0 of 3 runs |

The fuzz delays `Dispatchers.IO` and the scan analyzer executor only, so a hand-off through any other thread was not
stressed. The move to one synced wait is therefore a precaution for these waits, not a fix of a reproduced failure.

## Positive controls (each temporary change was reverted)

| Control | Outcome |
| --- | --- |
| Wait helper polls with neither looper pump nor `waitForIdle()`, fuzz 60 ms | 86 of 91 completed tests failed; the task hit a 15 minute timeout |
| Wait helper pumps the looper only (no `waitForIdle()`), no fuzz | 1 of 151 failed |
| Same, fuzz 60 ms | 30 of 151 failed |
| Coach-mark read delayed 3 s, with the new wait | passes |
| Coach-mark read delayed 3 s, without the wait | `ScanRouteTest` assertion fails |
| `PipelineEngine` given no unread slots | `ScanEngineUnreadWiringTest` fails |

## Partly anchored cube (#401): not planned

**`issue-401-deferred-partial-anchor-offref-turn` is not fixed; the product owner closed it as not planned on 2026-12-03.** The mapper
twists exactly as on `origin/main` (`cc634b31`): this branch does not change `ContinuousFaceletMapper.kt`.

What was tried, and removed after the acceptance review:

- A synthetic turn on a cube anchored on three centres, bringing an off-reference sticker colour from an unobserved face,
  was not latched by the unchanged mapper (48 tests, 1 failure). That confirms the miss. The turn test is not kept,
  because it fails on main behaviour.
- A colour fallback made it pass: an off-reference colour counted as a sticker colour once it was well supported on
  non-centre stickers of two observed faces, first with no minimum count, then with a minimum of **three stickers in total
  across the two faces** (so two on one face and one on the other were enough).
- **False-twist risk:** a holding hand on two faces meets that threshold. Its colour then counts as a sticker colour, and a
  finger covering or leaving an edge row can latch a layer twist that main rejects. A synthetic probe with skin on three
  stickers of both faces latched; a split of two and one was not probed separately. Quick Scan (BETA) ships this mapper in
  release builds and no real-device check exists, so the fallback was removed rather than tuned.

Tests kept, passing on main behaviour:

- Finger and skin negatives on a partly anchored cube: skin over an edge row, skin resting on one sticker of each of two
  faces, and skin resting on several stickers of one face, then over a row. No twist. The last two use a shaded skin colour
  (135, 95, 78); it was also added to the earlier finger probe.
- Guard-stays-on probe (`issue-401-deferred-std-cube-offref-guard-off`): logo and warm-light centres off every reference
  colour, a finger over a row, no twist. Its positive control is inside the test: with one centre magenta the guard is off
  and the same finger latches. The warm-light probe is a single warm-coloured centre, not a scene-wide colour cast. The
  physical-device confirmation (warm light, logo centre) stays open.

## Build gates

`spotlessCheck build` was run last after the colour fallback was removed: `:core:domain:test` 1,123 tests, 0 failures, 0
skipped (stress, golden and mapper parity tests included, no golden refresh); `:app:testDebugUnitTest` 1,969 tests, 0
failures, 7 skipped. The build-logic tests and the fuzzed route tests (152 tests, 0 failures) last ran on `214e4cfb`, before
the removal, and `:app:assembleDebugAndroidTest` on `9c01d81b`.

| Command | Outcome |
| --- | --- |
| `./gradlew --no-daemon spotlessCheck build` | BUILD SUCCESSFUL |
| `./gradlew --no-daemon -p build-logic test` | BUILD SUCCESSFUL |
| `./gradlew --no-daemon :app:assembleDebugAndroidTest` | BUILD SUCCESSFUL |
