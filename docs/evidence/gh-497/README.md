# GH #497: Quick Scan test gaps, verification record

**Result: with a 60 ms schedule fuzz the scan route tests pass; the new guards fail when the thing they guard is removed.**
Image replay on the emulator is recorded in [../10-34/image-replay-emulator.md](../10-34/image-replay-emulator.md) (it
fails as written on 27 of 35 sessions).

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
| Fuzz 60 ms, final code | 152 | 0 | 0 |

## Positive controls (each temporary change was reverted)

| Control | Outcome |
| --- | --- |
| Wait helper polls with neither looper pump nor `waitForIdle()`, fuzz 60 ms | 86 of 91 completed tests failed; the task hit a 15 minute timeout |
| Wait helper pumps the looper only (no `waitForIdle()`), no fuzz | 1 of 151 failed |
| Same, fuzz 60 ms | 30 of 151 failed |
| Coach-mark read delayed 3 s, with the new wait | passes |
| Coach-mark read delayed 3 s, without the wait | `ScanRouteTest` assertion fails |
| `PipelineEngine` given no unread slots | `ScanEngineUnreadWiringTest` fails |

## Partly anchored cube (#401)

- The new turn test (an off-reference sticker colour arriving from an unobserved face) failed against the unchanged mapper
  (48 tests, 1 failure) and passes with the fix. The matching finger probes stay rejected.
- Guard-stays-on probe: logo and warm-light centres off every reference colour, a finger over a row, no twist. Its positive
  control is inside the test: with one centre magenta the guard is off and the same finger latches.
- `:core:domain:test`: 1,122 tests, 0 failures, 0 skipped, including the stress, golden and mapper parity tests, with no
  golden refresh.

## Build gates

| Command | Outcome |
| --- | --- |
| `./gradlew --no-daemon spotlessCheck build` | BUILD SUCCESSFUL |
| `./gradlew --no-daemon -p build-logic test` | BUILD SUCCESSFUL |
| `./gradlew --no-daemon :app:assembleDebugAndroidTest` | BUILD SUCCESSFUL |
