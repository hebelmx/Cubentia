---
title: 'GH-507: fix the Lenovo playback benchmark and lesson process-death harness failures'
type: 'bugfix'
created: '2026-12-04'
status: 'done'
baseline_revision: '44e492f3b45b127aa8f71a9f684575f8d26eb37a'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: []
deferred:
  - summary: >-
      A transport button found by UI Automator could still go stale between find and click in rewindPlayback or the measured Step forward taps.
    evidence: |-
      Unverified. The Lenovo StaleObjectException surfaced at the rewind click, after the endless loop proven here. No stale failure in the emulator runs. A full run of solutionPlaybackSteps on the Lenovo TB128XU would settle it.
    location: >-
      macrobenchmark/src/main/kotlin/dev/cubentia/macrobenchmark/SolutionPlaybackNavigation.kt (rewindPlayback)
    severity: medium (unverified)
---

<intent-contract>

## Intent

**Problem:** On the Lenovo TB128XU run of 2026-12-02, `Cube3DFrameBenchmark.solutionPlaybackSteps` ran 1 h 35 m and ended in a `StaleObjectException`, and `LessonProcessDeathTest` failed with "Required value was null" (GitHub #507, item `epic-12-deferred-12.14-device-render-sync-bench-talkback`). Both must be fixed at root cause in the test harness.

**Approach:** Rewind and step the transport through its real button nodes (resource id `playback:*`, whose enabled state is true to the app) with a bounded loop, and let the process-death test leave the Welcome screen that its own `pm clear` produces.

## Boundaries & Constraints

**Always:** Test code in `:macrobenchmark` only. Verification only on emulator serial `emulator-5580`.

**Never:** Run any `connected*AndroidTest` task or an `adb` command without `-s emulator-5580`; run `./gradlew --stop` or Gradle without `--no-daemon`; edit outside this worktree; commit, push or write to GitHub; change app behaviour, frame-rate targets, metrics or iteration counts; touch a physical device; close or tick the GitHub item.

</intent-contract>

## Code Map

- `macrobenchmark/src/main/kotlin/dev/cubentia/macrobenchmark/Cube3DFrameBenchmark.kt` -- `solutionPlaybackSteps`: the `while` rewind loop selects `By.desc("Step back").enabled(true)`; measured block selects "Step forward" the same way.
- `macrobenchmark/src/main/kotlin/dev/cubentia/macrobenchmark/SolutionPlaybackNavigation.kt` -- shared navigation and `requireObject`; already notes that a text child reports enabled while its button is disabled.
- `macrobenchmark/src/main/kotlin/dev/cubentia/macrobenchmark/LessonProcessDeathTest.kt` -- line 24 waits for the first lesson right after `pm clear`; the app is then on Welcome ("I'm new").
- `app/src/main/kotlin/dev/cubentia/app/ui/playback/PlaybackTransport.kt` (read-only) -- `TransportButton` puts tag `playback:back`/`playback:forward` and `enabled` on the TextButton; the content description surfaces on a child node. `SolvePlaybackScreen.kt` exposes tags as resource ids; counter text is "position / size".
- Evidence: emulator UI dump at boundary "0 / 21": node `resource-id="playback:back"` has `enabled="false"`, its child `content-desc="Step back"` has `enabled="true"`, so the loop never ends. `docs/evidence/12-18/pass2/macrobenchmark/lenovo-tb128xu/` holds the Lenovo failures.

## Tasks & Acceptance

**Execution:**
- `macrobenchmark/src/main/kotlin/dev/cubentia/macrobenchmark/SolutionPlaybackNavigation.kt` -- add a bounded `rewindPlayback()` and an enabled-transport-button selector by resource id -- one place for the transport.
- `macrobenchmark/src/main/kotlin/dev/cubentia/macrobenchmark/Cube3DFrameBenchmark.kt` -- use them in setup and in the measured block -- removes the endless loop.
- `macrobenchmark/src/main/kotlin/dev/cubentia/macrobenchmark/LessonProcessDeathTest.kt` -- tap "I'm new" after the first launch -- matches the cleared-app start screen.

**Acceptance Criteria:**
- Given the benchmark APKs on emulator-5580, when `solutionPlaybackSteps` runs, then it finishes all iterations and passes.
- Given the same, when `LessonProcessDeathTest` runs, then it passes.

## Spec Change Log

- 2026-12-04, implementation: two further harness defects surfaced on emulator-5580 once the listed ones were cleared, and were fixed in test code: `readFaces` read a cached accessibility node (stale faces) and waited 10 s on a read the app had reset; `editorObject` scrolled one way only and lost stickers behind the viewport.

## Review Triage Log

### 2026-12-04 — Review pass
- verdicts: 16 findings — high 0, medium 0, low 11, false 3, maybe-false 2
- findings:
  - `[low]` `[reject]` Blind: editorObject's last wait sits at the far end after two misses — needs a target enabled late during the first scroll; Accept's state is synchronous with the last paint, and a retry loop adds complexity; failure would be loud.
  - `[low]` `[patch]` Blind: Restart and Play still used the vacuous content-description enabled filter — switched to the `playback:*` button nodes in both benchmarks.
  - `[maybe-false]` `[defer]` Blind: rewind and Step forward can still go stale between find and click — settle with a Lenovo run.
  - `[low]` `[reject]` Blind: rewind bound comment and message — the bound exceeds any position (about 21 Moves); a richer message adds code for an unseen state.
  - `[low]` `[reject]` Blind: readFaces null reasons are indistinct — diagnostics only; fix adds state.
  - `[false]` `[reject]` Blind: the "Read summary" branch lacks the prefix check — action label and description come from one refreshed node, and that label is offered only while the description is the reading.
  - `[low]` `[patch]` Blind: first-lesson lookup had no failure message — added.
  - `[low]` `[reject]` Blind: no verification or docs in the diff — results are recorded below; no benchmark baseline changed.
  - `[false]` `[reject]` Edge: rewind may start before Pause and see Step back disabled — `PlaybackController.replay` is already at position 1, and `stepBack` itself pauses.
  - `[maybe-false]` `[defer]` Edge: transport recomposes between find and click — same deferred entry.
  - `[low]` `[patch]` Verification gap: Restart and Play selectors not converted — same patch as above.
  - `[low]` `[reject]` Intent: readFaces and editorObject changes go past the two recorded failures — needed for the tests to pass; recorded in the change log.
  - `[low]` `[patch]` Intent: Restart, Play, Pause still selected by description — Restart and Play patched; Pause has no enabled filter.
  - `[low]` `[reject]` Intent: frame-target determination and wipe statement absent from the diff — they are report items, recorded below.
  - `[false]` `[reject]` Intent: spec records no results — Auto Run Result below records them.
  - `[low]` `[reject]` Intent: only the emulator exercised the change — a stated limit; physical devices are excluded.

## Verification

Environment: `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`; adb is `$ANDROID_HOME/platform-tools/adb`; `emulator-5580` is already booted. Build the APKs with `./gradlew --no-daemon :app:assembleBenchmark :macrobenchmark:assembleBenchmark` and `adb -s emulator-5580 install -r` both.

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL.
- `adb -s emulator-5580 shell am instrument -w -e androidx.benchmark.suppressErrors EMULATOR -e class <class> dev.cubentia.macrobenchmark/androidx.test.runner.AndroidJUnitRunner` -- expected: OK.

## Auto Run Result

Status: done

**Summary:** both Lenovo failures were harness defects. `solutionPlaybackSteps` never left its rewind loop (the enabled filter matched a child node of the disabled button). `LessonProcessDeathTest` did not leave the Welcome screen after its own `pm clear`.

**Recorded Lenovo outputs (2026-12-02):** `faceTurns` glFps 59.6 minimum, worst input-to-frame 65.1 ms; `viewRotation` glFps 59.5 minimum, worst 45.9 ms; both within >= 30 FPS and <= 100 ms. 2D net: CPU frame time P50 22.1 ms, P90 27.9 ms (within the AD-4 p90 <= 33.3 ms gate used in docs/benchmarks.md); overrun P90 19.7 ms, so the slowest frames are under 30 FPS on the stricter reading; no input latency measured. 3D Solution Playback: no metrics, so unmeasured, neither met nor failed.

**Files changed:** `Cube3DFrameBenchmark.kt` and `Net2DFrameTimingBenchmark.kt` (real transport button selectors, bounded rewind); `SolutionPlaybackNavigation.kt` (selectors, `rewindPlayback`, two-way editor scroll); `LessonProcessDeathTest.kt` (Welcome tap, fresh face readings, failure message).

**Review:** patches applied: low entries only (Restart/Play selectors; lesson lookup message). One item deferred. Rejections are in the triage log. Follow-up review recommended: false.

**Verification:** `./gradlew --no-daemon spotlessCheck build` BUILD SUCCESSFUL (exit 0). On emulator-5580 (GalaxyTabS7FE_API34, 2000x1200 at 240 dpi) with the final APKs: `LessonProcessDeathTest` OK; `solutionPlaybackSteps` and `faceTurnsOnNet2D` OK. Emulator frame figures are not acceptance evidence. `faceTurns` and `viewRotation` were not run.

**Residual risks:** not run on the Lenovo; 3D Solution Playback frame rate and latency there are still unmeasured, and the TalkBack walk is not done.
