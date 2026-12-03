# GH #497: Quick Scan test gaps, verification record

**Result: with a 60 ms schedule fuzz the scan route tests pass; the controls listed below fail when the protection they
remove is gone.** There is no such control for the net drawing test, the wait guard source scan, the `captureEnded`
camera predicate or the cap-stopped outcome.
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

## Partly anchored cube (#401)

- The new turn test (an off-reference sticker colour arriving from an unobserved face) failed against the unchanged mapper
  (48 tests, 1 failure) and passes with the fix. The matching finger probes stay rejected.
- An off-reference colour now needs at least three matching stickers spanning two observed faces. Skin on one sticker of
  each of two faces, then over a row, latched a twist under the earlier two-face-only rule and is rejected now. Skin on
  several stickers of one face is rejected, and latched when the two-face filter was removed. Skin on three stickers of
  both faces still latches: the rule cannot tell that from a real sticker colour.
- These probes use a shaded skin colour (135, 95, 78). With the brighter one used first (196, 150, 128) the two-fingertip
  probe passed even against the earlier rule: over a row of F's green the glare rule discards it before the colour check
  (inferred from that rule; the shaded skin was also added to the earlier finger probe).
- Guard-stays-on probe: logo and warm-light centres off every reference colour, a finger over a row, no twist. Its positive
  control is inside the test: with one centre magenta the guard is off and the same finger latches. The warm-light probe is
  a single warm-coloured centre, not a scene-wide colour cast.
- The physical-device confirmation of `issue-401-deferred-std-cube-offref-guard-off` (warm light, logo centre) stays open.
- `:core:domain:test` after the review fixes: 1,124 tests, 0 failures, 0 skipped, including the stress, golden and mapper parity tests, with no
  golden refresh.

## Build gates

First run at commit `9c01d81b`; `spotlessCheck build` and the build-logic tests were run again, successfully, on the code of
`214e4cfb` (after the review fixes), followed by the fuzzed route tests alone (152 tests, 0 failures, 0 skipped).

| Command | Outcome |
| --- | --- |
| `./gradlew --no-daemon spotlessCheck build` | BUILD SUCCESSFUL |
| `./gradlew --no-daemon -p build-logic test` | BUILD SUCCESSFUL |
| `./gradlew --no-daemon :app:assembleDebugAndroidTest` | BUILD SUCCESSFUL |
