---
title: 'Release CI gaps, R8 sticker-detector instrumentation and the AppShell recreation flake (GH #500)'
type: 'chore'
created: '2026-12-03'
status: 'done'
baseline_revision: '08137b9a936a21ede6fa53dad9373d81eec1ec92'
review_loop_iteration: 0
followup_review_recommended: true
context: ['{project-root}/AGENTS.md']
warnings: ['multiple-goals', 'oversized']
deferred:
  - summary: >-
      AppShellTest 'last layer practice keeps its scramble and attempt across recreation' still waits only 5 s for the progress read, as do some later Stage-practice waits.
    evidence: |-
      With an 8 s injected progress delay it failed on that wait (docs/evidence/gh-500/flake-injected-8s-after-fix.xml.txt).
    location: >-
      app/src/test/kotlin/dev/cubentia/app/ui/shell/AppShellTest.kt:653
    severity: low
  - summary: >-
      The cornerR8 step of the release workflow (pinned Pillow venv, two-line emulator script) has not run on GitHub.
    evidence: |-
      A release tag or manual dispatch of release.yml settles it; a failure there blocks the Play upload. Locally the script passed, also with the debug APK pre-installed.
    location: >-
      .github/workflows/release.yml
    severity: medium (unverified)
  - summary: >-
      AGENTS.md (3-Tier CI Pipeline and pre-push guidance) does not mention release lint, release unit tests or the release and benchmark alignment checks.
    evidence: |-
      ./gradlew spotlessCheck build runs neither lintRelease nor the opt-in release unit tests, so such failures first show on the pull request.
    location: >-
      AGENTS.md
    severity: low
  - summary: >-
      The R8 sticker-detector run uses cornerR8, whose test keep rules keep all app and Kotlin classes, so shrinking of the app's own detector code is not exercised.
    evidence: |-
      ReleaseConventionPlugin CORNER_R8_TEST_RULES; the run proves LiteRT inference under the shipped keep rules only.
    location: >-
      build-logic/src/main/kotlin/dev/cubentia/buildlogic/ReleaseConventionPlugin.kt
    severity: low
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

### 2026-12-03 — Review pass
- verdicts: 36 findings — high 0, medium 5, low 24, false 5, maybe-false 2
- findings:
  - `[low]` `[patch]` Zero @Test matches end the script before the ::error:: message — grep -c exits 1 under set -e; patched with `|| true`, covered by a new script test.
  - `[low]` `[reject]` Script accepts a physical serial with the app installed — Reachable only by passing a physical serial against the documented emulator-only use (docs/release.md), as with run-instrumentation.sh; a guard is new logic.
  - `[low]` `[patch]` -I hides user site-packages that hold Pillow — Usage comment now requires a venv with the release.yml pin.
  - `[low]` `[reject]` The opt-in can package an unsigned release carrying the test activity — Needs the explicit property on a hand-run packaging task; upload signing is already refused and release.yml is asserted not to opt in; a task-graph guard is new logic.
  - `[low]` `[defer]` "last layer practice" still has a 5 s progress wait — The 8 s injected run shows it fails; that wait predates this change and is not the test the issue names.
  - `[low]` `[patch]` flake-injected outputs do not parse as XML — README now calls them trimmed, non-parseable excerpts.
  - `[low]` `[patch]` The delay injection cannot be repeated — README now gives the injected snippet and commands.
  - `[low]` `[patch]` Section 1 lacks commands and artifacts — README now gives the exact commands; full logs are not committed.
  - `[low]` `[defer]` A slow progress read still fails the sibling recreation test and waits near line 862 — Same pre-existing waits as the deferred "last layer practice" entry.
  - `[low]` `[reject]` No real-device guard in the cornerR8 script; stills stay on the device — Same as the serial finding above; three small stills in /data/local/tmp of a throwaway emulator harm nothing.
  - `[low]` `[patch]` The declared == 0 branch is unreachable — Same fix as the grep finding.
  - `[low]` `[reject]` The guard compares counts, not names — All four cases are written as a leading @Test, which the pattern counts; name matching is new parsing for a hypothetical annotation style.
  - `[low]` `[patch]` -I conflicts with the usage comment — Same comment fix; a version check was not added.
  - `[low]` `[reject]` CiWorkflowTest misses step-level if and upload if: always() — Needs a new step-level parser (the job legitimately has an if: always() artifact step); unlikely edit.
  - `[medium]` `[patch]` Nothing asserts the opt-in additions stay out of a default release — ReleaseSigningFunctionalTest now asserts release assets and releaseImplementation with and without the property.
  - `[low]` `[patch]` cornerR8 mapping is not uploaded — Added mapping.txt to the instrumentation report upload.
  - `[maybe-false]` `[defer]` The release workflow conditions (after the debug and Key Flow suites, -Xmx4g beside the emulator) were not reproduced — Settled only by a release tag or manual dispatch; locally the script passed with the debug APK pre-installed.
  - `[low]` `[defer]` AGENTS.md CI section omits the new checks — Fix edits an agent-context file.
  - `[medium]` `[patch]` Nothing executes the skipped/missing-case guard — Added RunCornerR8InstrumentationScriptTest (7 cases).
  - `[low]` `[patch]` release.yml and the script are not build-logic test inputs — Added to tasks.test inputs.
  - `[medium]` `[patch]` Nothing asserts Room schemas stay out of release without the opt-in — Same new composition test.
  - `[false]` `[reject]` The R8 test runs only on tags or dispatch — The intent asks for an existing emulator-capable workflow; release.yml is the only one and upload waits on it.
  - `[false]` `[reject]` Release unit tests run a variant with test-only additions — They are JVM tests by design; the additions exist only under the property, now asserted.
  - `[low]` `[defer]` Release tests and lint are not part of ./gradlew build — The intent asks for pull-request CI; the stale pre-push guidance lives in AGENTS.md.
  - `[low]` `[patch]` Pass results are README prose only — Commands added to the README.
  - `[false]` `[reject]` Runner time is not from a hosted runner — The README separates local measurements, earlier CI observations and the estimate; nothing was pushed.
  - `[low]` `[defer]` cornerR8 keeps app classes, so it is narrower than the shipped release — Pre-existing build type; stated in the README and docs/release.md.
  - `[maybe-false]` `[defer]` The hosted release.yml path has not run — Same settlement as the workflow-conditions row.
  - `[false]` `[reject]` The emulator run does not assert latency — The test skips the budget on emulators by design; the intent asks that inference runs and cases do not all skip.
  - `[medium]` `[patch]` The skip guard has no automated test — Same new script test.
  - `[medium]` `[patch]` The wait that timed out in CI is unchanged — Post-click lesson-id wait raised from 5 s to 30 s; no assertion changed.
  - `[low]` `[defer]` The sibling test fails under an 8 s delay — Same deferred entry.
  - `[low]` `[patch]` The warm-up suspect is not addressed — README states AppShellTest does not reference MethodSolveWarmUp and that leftover load was not measured.
  - `[low]` `[patch]` Injected outputs are trimmed from an uncommitted change — Same README fix.
  - `[false]` `[reject]` Additions beyond the literal ask — Failure upload, timeout, signing refusal and the docs paragraph each serve an in-scope item.
  - `[low]` `[reject]` The spec status edit is uncommitted — Workflow state of this build; the fix is to this spec.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: success
- `./gradlew --no-daemon -p build-logic test` -- expected: success
- `./gradlew --no-daemon :app:testReleaseUnitTest :app:lintRelease :app:checkReleaseElfAlignment :app:checkBenchmarkElfAlignment` -- expected: success; timings recorded, one run capped like CI (`-Dorg.gradle.jvmargs=-Xmx2560m -Dorg.gradle.workers.max=2`, `--no-build-cache --rerun-tasks` or equivalent for honest time, optionally `taskset -c 0,1`)
- The `cornerR8` assemble/check line and the `release011` gates line from `ci.yml` job `r8-and-release011`, with `--no-daemon` -- expected: success
- `bash .github/scripts/check-sh-eol.sh` -- expected: success
- `bash .github/scripts/run-cornerr8-instrumentation.sh emulator-5580` -- expected: success on the headless emulator

## Auto Run Result

Status: done

**Summary.** Pull-request job `app-release-checks` now also runs release lint, release and benchmark 16 KB alignment, and release unit tests (new opt-in `-Pcubentia.releaseUnitTests=true`), with a 40 min timeout and unchanged job ids and names. The release workflow runs the sticker-detector class on `cornerR8` with a guard against failed, skipped or missing cases. The AppShell recreation tests wait for the target button to be enabled, and the post-click wait is 30 s.

**Files changed.**
- `.github/workflows/ci.yml` -- release checks, failure upload, timeout, dry-run gate list.
- `.github/workflows/release.yml` -- Pillow venv, cornerR8 script, mapping upload.
- `.github/scripts/run-cornerr8-instrumentation.sh` -- new device run and XML guard.
- `build-logic/.../ReleaseConventionPlugin.kt` -- opt-in release unit tests, refused with upload signing.
- `build-logic` tests and `build.gradle.kts` -- workflow, composition and script-guard tests; test inputs.
- `app/src/test/.../AppShellTest.kt` -- hardened waits.
- `docs/release.md`, `docs/evidence/gh-500/` -- description and evidence.

**Review.** 36 findings; patched entries: medium 3 (release composition assertion, script guard test, post-click wait), low 7 (zero-@Test handling, usage comment, trimmed excerpts and injection, commands, mapping upload, test inputs, warm-up note). Deferred: the four frontmatter items. Rejected findings and reasons are in the triage log.

**Follow-up review recommended: true.** Three medium entries were patched; the patches ran green but no reviewer saw them, in particular whether the stubbed script test exercises the guard the way the real run does.

**Verification (after the patches).**
- `spotlessCheck build`: pass; debug unit tests 1974, 0 failures, 7 skipped.
- `-p build-logic test`: pass.
- `-Pcubentia.releaseUnitTests=true :app:testReleaseUnitTest :app:lintRelease` and both alignment checks: pass; 1234 tests, 0 failures, 0 skipped.
- `cornerR8` and `release011` lines from `ci.yml`, the gate dry-run step and `check-sh-eol.sh`: pass.
- `run-cornerr8-instrumentation.sh emulator-5580`: 4/4 passed, none skipped, with the debug APK pre-installed.
- Default release manifest tasks rerun after the opt-in build: no `ComponentActivity`.
- The own emulator was shut down.

**Residual risks.** Nothing ran on GitHub Actions; CI job time is an estimate. The cause of the original CI flake is not proven: a late progress read reproduces its signature, but the CI log cannot show it happened.
