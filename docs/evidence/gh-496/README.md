# GH #496: Quick Scan detector and analyzer failure follow-ups (JVM evidence)

Run on 2026-12-03, JDK 25, on top of baseline `81e23b78`. No device or emulator was used.

- `build.txt`: a filtered excerpt (gate task lines and the result lines, not the full log) of `./gradlew --no-daemon spotlessCheck build :app:compileDebugAndroidTestKotlin` on the final tree, BUILD SUCCESSFUL.
- `test-results.txt`: per-test results of the classes covering the edited files, plus the `:app:testDebugUnitTest` total of the final full run.
- The 7 skips in that full run are the 7 tests of `ContinuousScanPipelineIntervalTest`, `@Disabled` at class level: "GH #412: frame-interval scaling is off (c04caa33) until validated on devices; re-enable with it".

| #496 item | Proof (test) |
|---|---|
| `issue-404-deferred-close-stale-model-input` | `close after a good frame drops the model input and leaves the buffer untouched` |
| `issue-404-deferred-close-session-runcatching` | `a session close that throws still leaves the detector fully closed` |
| `issue-403-deferred-null-fill-path-untested` | `an input that could not be filled skips the frame, counted once, and the next fillable frame runs` |
| `issue-397-deferred-error-test-jvm-dependent` | `an Error from sampling is not a bad frame - it reaches the caller and is not counted` (injected sampler, 0 skipped) |
| `issue-397-deferred-analyzer-catch-backstop` | no production change; fixed by GH #438 (commit `7d27c7e6`): `continuousReadGuardsThrowingImageProxyAndKeepsAnalyzerAlive`, `continuousReadGuardsThrowingProcessFrameAndPropagatesErrors`, and for `frameDone` the added test `continuousReadGuardsThrowingFrameDoneAndDeliversTheNextFrame`. An `Error` still propagates, on purpose. |

Limit of the backstop: in the continuous branch of `ScanFrameSource.read` (`app/src/camera/kotlin/dev/cubentia/app/camera/ScanFrameSource.kt`),
`applyTorch` (line 726) and `engine.analyzerStart()` (line 733) run before the `try` (line 734), and `postCubeFrame` (line 787) and
`postExposure` (line 788) run after it, so the `catch` (line 780) does not cover them.

Not addressed, awaiting a product-owner decision: `issue-404-deferred-close-one-way-singleton`,
`issue-390-deferred-all-frames-fail-never-unavailable`, `epic-10-deferred-10.32-detector-session-never-closed`.
These three keep GH #496 open, so the PR says `Refs #496`.
