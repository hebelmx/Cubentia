---
title: 'GH-496: Quick Scan detector and analyzer failure follow-ups'
type: 'bugfix'
created: '2026-12-03'
status: 'done'
baseline_revision: '81e23b783fe6124604877d40bb6dd638a7dfa9b3'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: ['multiple-goals']
deferred: []
---

<intent-contract>

## Intent

**Problem:** (GH #496) A closed sticker-centre detector still hands out the last frame's model input, and a throwing session close leaves it half closed. The sampler `Error` propagation test depends on how the JVM faults on a truncated mapping, and the detector's "input could not be filled" skip path has no test. The analyzer backstop item is believed fixed already by GH #438.

**Approach:** Make `close()` drop the model input and guard the session close; make the sampler substitutable and add a small input-fill seam so both paths are tested deterministically on the JVM; verify the analyzer backstop against its item text and add only what is truly missing.

## Boundaries & Constraints

**Always:** A closed detector stays closed and reads `unavailable` (GH #404). A skipped frame returns `StickerCenterDetection.SKIPPED` and is counted once (GH #403). `Error` from sampling or the analyzer still propagates and is not counted (GH #397, GH #438). Release behaviour of a healthy detector is unchanged. Tests are plain JVM or Robolectric; no device.

**Never:** Do not touch the three items awaiting a product-owner decision: `issue-404-deferred-close-one-way-singleton` (no reopen path), `issue-390-deferred-all-frames-fail-never-unavailable` (no failed-frame threshold), `epic-10-deferred-10.32-detector-session-never-closed` (no new `close()` caller). No change to sampling or transform maths, `ScanDiagnostics` signatures, `sprint-status.yaml`, planning artifacts, `_bmad/` or `.claude/skills/`. Delete no tracked file.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Close after a good frame | `detect` or `detectRgb` succeeded, then `close()` | `copyModelInput` returns false and leaves the buffer untouched | No error expected |
| Session close throws | healthy session whose `close()` throws an `Exception` or `LinkageError` | `close()` returns, `unavailable` true, session dropped: a second `close()` does not call it again, later `detect` is EMPTY with no run | swallowed, as in `latchDisabled()` |
| Input fill yields null | healthy session, fill seam returns null | `SKIPPED`, failed count +1 (not 2), no inference, `unavailable` false, `copyModelInput` false; the next fillable frame runs | counted |
| Sampler throws Error | injected sampler throws an `Error` in the pipeline | the same `Error` instance reaches the caller; failed count 0; tap gets nothing | not caught |

</intent-contract>

## Code Map

All `continuous` sources are under `app/src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/`, tests under `app/src/testDebug/kotlin/dev/cubentia/app/camera/continuous/`.

- `LiteRtStickerCenterDetector.kt` -- `close()` (~L262-269) sets `closed`/`unavailable`, calls `session?.close()` bare, never resets `inputValid`; `latchDisabled()` (~L235) already does `runCatching { session?.close() }`. `detect()` (~L100-108) calls `StickerCenterModelTransform.fillYuvInput(...) ?: run { recordFailedFrame(); return SKIPPED }`; unreachable from tests because `detect` pre-checks the same crop bounds. Constructors: internal primary `(loadModel, openSession)`, internal `(loadModel)`, `@Inject (context)`.
- `ContinuousFaceSampler.kt` -- final class (L25), `fun sample` (L48).
- `ContinuousScanPipeline.kt` -- constructor already takes `sampler: ContinuousFaceSampler`; catches only `Exception` around sampling.
- `ContinuousScanPipelineShortFrameTest.kt` -- last test (`an Error from sampling is not a bad frame`) truncates a mapped file and uses `assumeTrue`; `CountingDetector`, `RecordingTap`, `goodFrame()`, `face` are reusable.
- `LiteRtStickerCenterDetectorFailureTest.kt` -- JUnit 5; `CountingStickerCenterSession`, `makeBlankYuv` helpers.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ScanFrameSource.kt` -- `read()` continuous branch: `try` over image access, `processFrame`, `frameDone`, `deliver`; `catch (_: Exception) { engine.countFailedFrame() }` (GH #438, commit 7d27c7e6). Satisfies the backstop item; read-only.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/CameraXFrameSourceTest.kt` -- `continuousReadGuardsThrowingImageProxyAndKeepsAnalyzerAlive`, `continuousReadGuardsThrowingProcessFrameAndPropagatesErrors`; read-only proof.

## Tasks & Acceptance

**Execution:**
- `LiteRtStickerCenterDetector.kt` -- in `close()` reset `inputValid` and guard the session close with `runCatching`; add an internal defaulted primary-constructor parameter for the YUV input fill, used by `detect()`, defaulting to `fillYuvInput` -- first two items and the seam.
- `ContinuousFaceSampler.kt` -- make the class and `sample` `open` -- lets a test inject a throwing sampler.
- `ContinuousScanPipelineShortFrameTest.kt` -- replace the mapped-file test with an injected throwing sampler; no `assumeTrue`; drop unused imports.
- `LiteRtStickerCenterDetectorFailureTest.kt` -- tests for the close and null-fill matrix rows.
- `docs/evidence/gh-496/` -- short README plus saved test output, including the analyzer backstop tests.

**Acceptance Criteria:**
- Given any supported JVM, when the sampler Error test runs, then it executes (0 skipped) without depending on memory-mapping behaviour.
- Given the GH #438 analyzer backstop, when the `CameraXFrameSourceTest` guard tests run, then an `Exception` from image access or `processFrame` is counted and the next frame is delivered, with no production change.
- Given the diff, then no reopen path, failed-frame threshold or new `close()` caller exists.

## Spec Change Log

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 24 findings — high 0, medium 0, low 16, false 8, maybe-false 0
- findings:
  - `[low]` `[reject]` Edge: a session close that throws a fatal `Error` is swallowed by `runCatching` — real, but the action item names `runCatching` and `latchDisabled()` does the same; no production caller of `close()` exists, and narrowing adds branches
  - `[low]` `[reject]` Blind: `close()` swallows more than the matrix names — same cause as the edge row; the item asks for `runCatching`
  - `[low]` `[reject]` Blind: a failed session close leaves no log — `latchDisabled()` logs nothing either; no production caller of `close()`, and the item does not ask for it
  - `[low]` `[patch]` Blind: the KDoc says the model input is dropped though the bytes stay in memory — reworded the `close()` KDoc: the input is no longer handed out
  - `[low]` `[patch]` Blind: no backstop test throws from `frameDone` — added `continuousReadGuardsThrowingFrameDoneAndDeliversTheNextFrame`
  - `[low]` `[patch]` Blind: the README does not state what the backstop leaves uncovered — README lists `applyTorch`, `analyzerStart`, `postCubeFrame`, `postExposure` with lines
  - `[low]` `[reject]` Blind: evidence ran on JDK 25, not the CI JDK 17 — the new test throws from a plain subclass and has no JVM-dependent behaviour; CI runs JDK 17 on the PR
  - `[low]` `[patch]` Blind: `build.txt` is trimmed without saying so — regenerated from the final run and labelled as filtered
  - `[false]` `[reject]` Blind: the evidence is not tied to a revision containing the change — evidence and change are committed together and the final full run was made on that tree
  - `[low]` `[patch]` Blind: the 7 skips are unexplained — README gives the `@Disabled` GH #412 reason
  - `[low]` `[reject]` Blind: the Verification section omits `compileDebugAndroidTestKotlin` — the fix is an edit to this spec; the command was run and is in the evidence
  - `[low]` `[patch]` Blind: the close-throws test has no precondition on `copyModelInput` — added the `assertTrue` before `close()`
  - `[false]` `[reject]` Blind: the sampler `Error` test does not check the next frame — an `Error` is fatal by design; no contract covers processing after it
  - `[low]` `[patch]` Blind: the class became `open` with no reason given — one KDoc line added
  - `[false]` `[reject]` Blind: `StickerCenterDetector.copyModelInput` KDoc does not cover close — its "false when there is none" already covers a closed detector
  - `[low]` `[patch]` Blind: the README does not say #496 stays open — README says the PR uses `Refs #496`
  - `[false]` `[reject]` Intent: an `Error` while reading a frame still ends the scan — the action item asks for a `catch (Exception)` backstop, and GH #397/#438 let `Error` propagate on purpose
  - `[false]` `[reject]` Intent: the catch delivers no skipped result — `countFailedFrame()` is the report; nothing is delivered, so the UI neither advances nor resets
  - `[low]` `[patch]` Intent: `frameDone` coverage rests on code structure — same added `frameDone` test
  - `[low]` `[patch]` Intent: calls outside the `try` are not covered — same README note
  - `[low]` `[reject]` Intent: `runCatching` swallows every `Throwable` — same as the edge row
  - `[false]` `[reject]` Intent: the null fill is not driven through the pipeline — `ContinuousScanPipelineSkippedFrameTest` covers the pipeline handling of `SKIPPED`
  - `[false]` `[reject]` Intent: the new `Error` test uses a substitute sampler — that is what the action item asks for
  - `[false]` `[reject]` Intent: spec and evidence files go beyond the five items — both are required by this workflow and the caller
- verification-gap layer: no findings.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL

## Auto Run Result

Status: done

**Summary:** `LiteRtStickerCenterDetector.close()` no longer hands out the last model input and survives a throwing session close. The sampler `Error` test injects a throwing sampler, and a defaulted fill seam makes the "input could not be filled" skip path testable. The analyzer backstop was already in place (GH #438, commit `7d27c7e6`); only a `frameDone` guard test was added for it.

**Files changed:**
- `LiteRtStickerCenterDetector.kt` -- guarded `close()`, input invalidated, input-fill seam.
- `ContinuousFaceSampler.kt` -- class and `sample` open for test substitution.
- `ContinuousScanPipelineShortFrameTest.kt` -- deterministic sampler `Error` test replaces the mapped-file one.
- `LiteRtStickerCenterDetectorFailureTest.kt` -- close and null-fill tests.
- `CameraXFrameSourceTest.kt` -- throwing `frameDone` guard test.
- `docs/evidence/gh-496/` -- README, build excerpt, test results.

**Review:** 10 rows patched (all low), 0 deferred; every rejected row and its reason is in the Review Triage Log.

**Follow-up review recommended:** false (patched: high 0, medium 0, low 10).

**Verification:** `./gradlew --no-daemon spotlessCheck build :app:compileDebugAndroidTestKotlin` BUILD SUCCESSFUL on the final tree; `:app:testDebugUnitTest` 1864 tests, 0 failures, 7 skipped (`ContinuousScanPipelineIntervalTest`, disabled for GH #412). No device or emulator.

**Residual risks:** a JVM `Error` from the analyzer still propagates by design; `runCatching` in `close()` also swallows an `Error` thrown by the session close. The three product-owner items stay open on GH #496.
