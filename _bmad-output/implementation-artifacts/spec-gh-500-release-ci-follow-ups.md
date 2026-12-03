---
title: 'Release CI gaps, R8 sticker-detector instrumentation and the AppShell recreation flake (GH #500)'
type: 'chore'
created: '2026-12-03'
status: 'in-progress'
baseline_revision: '08137b9a936a21ede6fa53dad9373d81eec1ec92'
review_loop_iteration: 0
followup_review_recommended: false
context: ['{project-root}/AGENTS.md']
warnings: ['multiple-goals', 'oversized']
deferred: []
---

<intent-contract>

## Intent

**Problem:** Pull-request CI never runs the release unit tests, release lint or the release/benchmark 16 KB library alignment checks; the sticker-detector instrumentation on the R8 build is only assembled, never run automatically; and AppShellTest 'Stage practice keeps its scramble and attempt across recreation' timed out once in CI (PR #445, AppShellTest.kt:715).

**Approach:** Add the release checks to the existing release job in `ci.yml`, run `LiteRtStickerCenterDetectorDeviceTest` against the cornerR8 build on the emulator of the existing release workflow with a guard against skipped cases, and either show the flake's cause with evidence or harden that wait without weakening any assertion. Evidence goes in `docs/evidence/gh-500/`.

## Boundaries & Constraints

**Always:** Keep every CI job id and job `name` unchanged, and keep the gatekeeper's `needs`. Report added runner time against job timeouts, saying what is measured locally and what is estimated. Gradle runs use `--no-daemon`. Emulator only (own headless emulator, port 5580, every adb call with `-s emulator-5580`, Gradle connected tasks only with `ANDROID_SERIAL=emulator-5580`); physical devices are attached to this host and must never be touched. Large temporary files stay out of `/tmp`. State a flake cause only as far as evidence shows it.

**Never:** The items `e9-restore-torch-rule-in-ad-9`, `scp-2026-11-26-case-recognition-no-capture-tool`, `epic-15-retro-15-4-measure-release-warm-up-overlap`; editing planning artifacts, `sprint-status.yaml`, `_bmad/`, `.claude/skills/`; deleting tracked files; `./gradlew --stop`; raising a feature flag; weakening, removing or retrying-around an assertion; push or PR.

</intent-contract>

## Code Map

- `.github/workflows/ci.yml` -- job `app-release-checks` (timeout 25; observed 457-573 s on main/PR runs 47185110942, 47147849581, 47182486189) runs assemble/policy tasks only; `r8-and-release011` assembles cornerR8 + androidTest APK and runs release011 gates; `core-checks` step "Verify build wires the gates" greps `./gradlew build --dry-run`; `app-debug-checks` (745-782 s) uploads test reports on failure (copy that step).
- `build-logic/src/main/kotlin/dev/cubentia/buildlogic/QualityConventionPlugin.kt:66` -- `check<Variant>ElfAlignment`, already wired into `check`. Read only.
- `build-logic/src/main/kotlin/dev/cubentia/buildlogic/ReleaseConventionPlugin.kt:26-100` -- cornerR8 is opt-in (`-Pcubentia.cornerR8=true`) and becomes `testBuildType`; release unit tests exist, benchmark/cornerR8/release011 ones are disabled. Read only.
- `build-logic/src/test/kotlin/dev/cubentia/buildlogic/functional/CiWorkflowTest.kt` -- policy tests over ci.yml (job parsing, "can neither be skipped nor ignored" list); add the new guards here.
- `.github/workflows/release.yml` -- job `instrumentation` (API 34 x86_64 google_apis, KVM, timeout 120; whole pilot runs took 27-33 min); `upload` needs it. Its report upload already covers `app/build/outputs/androidTest-results/`.
- `.github/scripts/run-instrumentation.sh` -- debug suite pattern (ANDROID_SERIAL, ADB fallback). `.sh` files must stay LF (`check-sh-eol.sh`).
- `app/src/androidTestDebug/kotlin/dev/cubentia/app/camera/LiteRtStickerCenterDetectorDeviceTest.kt` -- 4 tests; the parity test `assumeTrue`-skips on an emulator when the 3 tuning stills are not pushed to `/data/local/tmp/cubentia-10-31-tuning/`; latency budget is skipped on emulators.
- `docs/evidence/10-31/litert-v2-int8-benchmark.md` section 4 -- still names and the JPEG-to-lossless-PNG (Pillow) push commands from `Fixtures/corner/`.
- `build-logic/src/main/kotlin/dev/cubentia/buildlogic/policy/ConnectedTestResults.kt` -- connected XML failures already fail the task; skips do not.
- `docs/release.md:17` -- describes the release workflow; says only the smoke runs the shrunk build.
- `app/src/test/kotlin/dev/cubentia/app/ui/shell/AppShellTest.kt:605-733` -- `finishedCourseHost` feeds progress through a `SerialWriter` (Dispatchers.IO); `keepsGeneratedScramble` clicks `open` without waiting for that progress (the sibling "last layer practice" test does wait, line 653), then waits 5 s at line 715.
- `app/src/main/kotlin/dev/cubentia/app/ui/shell/LearnScreen.kt:137,670` -- `stageDetail:practice` is disabled while the Stage status is LOCKED; `performClick` on a disabled node does nothing. `session/SessionHost.kt:270-300,409` -- progress arrives asynchronously from `restore`.
- CI log of the flake: run 46098714223 attempt 1, job 140835995180 (read-only `gh api --allow-escape-sequences .../jobs/140835995180/logs`): 1624 tests, 1 failed, `ComposeTimeoutException at AppShellTest.kt:715`, core solver tests running at the same time. AppShellTest never references `MethodSolveWarmUp`.

## Tasks & Acceptance

**Execution:**
- `app/src/test/kotlin/dev/cubentia/app/ui/shell/AppShellTest.kt` -- First test the hypothesis: with a temporary, uncommitted delay or gate on the progress read, show whether the same exception at the same wait appears and whether the button was disabled at the click; save that output under evidence. Then make `keepsGeneratedScramble` wait (explicit timeout) until `open` is enabled before clicking, and re-run with the injected delay to show it passes; remove the injection. If the hypothesis fails, do not claim it; harden the wait and report that the cause is unknown.
- `.github/workflows/ci.yml` -- In `app-release-checks` run `:app:testReleaseUnitTest`, `:app:lintRelease`, `:app:checkReleaseElfAlignment`, `:app:checkBenchmarkElfAlignment` in unskippable step(s), upload reports on failure, and size `timeout-minutes` from measurements with headroom. Add the `build`-wired ones to the dry-run gate list. Fix only what these checks themselves report as failing; if that needs a product decision, stop and report.
- `.github/scripts/run-cornerr8-instrumentation.sh` (new) -- take a serial; push the 3 stills as lossless PNG; run `:app:connectedCornerR8AndroidTest` filtered to `LiteRtStickerCenterDetectorDeviceTest`; read the JUnit XML and fail on any failure, on fewer executed cases than the class declares, or on any skip. If emulator parity cannot pass, keep the guard strict for the other cases, allow only the documented skip, and record why.
- `.github/workflows/release.yml` -- run that script in job `instrumentation`, installing a pinned Pillow if the script needs it; adjust nothing else.
- `build-logic/src/test/kotlin/dev/cubentia/buildlogic/functional/CiWorkflowTest.kt` -- assert the new release tasks stay in `app-release-checks` unskippable, and that release.yml runs the cornerR8 script and `upload` still needs `instrumentation`.
- `docs/release.md` -- correct the workflow paragraph.
- `docs/evidence/gh-500/README.md` (+ small logs) -- local commands, per-task timings vs timeouts, emulator test results with per-case status, flake reproduction and what it does and does not prove.

**Acceptance Criteria:**
- Given a code pull request, when CI runs, then `app-release-checks` fails on a release unit-test failure, a release lint error or a misaligned release/benchmark 64-bit library, with unchanged job ids and names.
- Given a release tag, when job `instrumentation` runs, then the sticker-detector class runs against the R8 cornerR8 build and the job fails if cases are skipped or missing.
- Given a local headless emulator, when the script runs, then it passes and the XML shows the cases executed, not all skipped.
- Given a slow progress read, when the recreation tests run, then they pass with every existing assertion unchanged.

## Spec Change Log

- 2026-12-03 (implementation): the Code Map said release unit tests exist; they did not (AGP creates unit tests only for the tested build type, `:app:testReleaseUnitTest` was not a task). `ReleaseConventionPlugin`, marked read only, gained the opt-in `-Pcubentia.releaseUnitTests=true` (release unit tests plus the Compose test activity and Room schemas in `release`, refused with upload signing), used only by a CI step of its own. `release`-variant unit tests and `lintRelease` are not wired into `build`, so only the two alignment checks joined the dry-run gate list. The first verification command therefore needs the property for `:app:testReleaseUnitTest`. Evidence: `docs/evidence/gh-500/README.md`.

## Review Triage Log

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: success
- `./gradlew --no-daemon -p build-logic test` -- expected: success
- `./gradlew --no-daemon :app:testReleaseUnitTest :app:lintRelease :app:checkReleaseElfAlignment :app:checkBenchmarkElfAlignment` -- expected: success; timings recorded, one run capped like CI (`-Dorg.gradle.jvmargs=-Xmx2560m -Dorg.gradle.workers.max=2`, `--no-build-cache --rerun-tasks` or equivalent for honest time, optionally `taskset -c 0,1`)
- The `cornerR8` assemble/check line and the `release011` gates line from `ci.yml` job `r8-and-release011`, with `--no-daemon` -- expected: success
- `bash .github/scripts/check-sh-eol.sh` -- expected: success
- `bash .github/scripts/run-cornerr8-instrumentation.sh emulator-5580` -- expected: success on the headless emulator
