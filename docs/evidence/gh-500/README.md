# GH #500 evidence: release CI gaps, R8 sticker-detector test, AppShell recreation flake

Measured 2026-12-03 on a 20-core Linux host (JDK 25), baseline `08137b9a`. "2 cores" means `taskset -c 0,1`,
`--no-daemon --no-build-cache -Dorg.gradle.jvmargs=-Xmx2560m -Dorg.gradle.workers.max=2 --max-workers=2`.
CI uses JDK 17 on hosted runners; nothing here ran on GitHub Actions.

## 1. Release checks on pull requests

`:app:testReleaseUnitTest` did not exist: AGP creates unit tests only for the tested build type (`debug`).
Forcing them on with `-Pandroid.onlyEnableUnitTestForTheTestedBuildType=false` ran 1234 tests with 914 failures:
904 `Unable to resolve activity` for `androidx.activity.ComponentActivity` (the Compose test manifest is
`debugImplementation`) and 10 `Cannot find the schema file` (Room schemas are debug assets). A
`testImplementation` of the manifest was not enough: it reached the unit-test manifest but not the release
resource APK Robolectric reads.

`-Pcubentia.releaseUnitTests=true` (`ReleaseConventionPlugin`) therefore enables release unit tests and adds the
test activity and the schemas to `release` for that invocation only. Configuration fails if it is combined with
upload signing. A release build without the property afterwards had no `ComponentActivity` in its merged manifest.
Result: 120 classes, 1234 tests, 0 failures, 0 skipped (debug: 1974 tests, 0 failures, 7 skipped; the difference
is mainly `src/testDebug`). `build` does not run them.

Release lint: 0 errors, 36 warnings, 2 hints. Alignment: 10 of 10 64-bit libraries pass in `release` and in
`benchmark` (`min_p_align=0x4000`). Nothing the checks report needed a product fix.

### Added runner time in `app-release-checks`

| Step (local, 2 cores, run in this order after `clean`) | Wall time | Largest tasks |
| --- | ---: | --- |
| Existing release/benchmark step | 489 s | R8 release 197 s, lintVital release 140 s, R8 benchmark 117 s |
| New: `lintRelease` + both alignment checks | 108 s | `lintAnalyzeRelease` 95 s; each alignment check under 1 s |
| New: release unit tests | 238 s | `testReleaseUnitTest` 161 s, `compileReleaseUnitTestKotlin` 42 s |

- Measured locally: the two new steps add 346 s (about 5.8 min) to a 489 s step.
- Observed in CI before this change (runs 47185110942, 47147849581, 47182486189): the existing step took 393-519 s,
  detekt 20-27 s; whole job 457-573 s.
- Estimated for CI: 5-6 min added, so about 13-16 min for the job. `timeout-minutes` goes from 25 to 40.
- The lint figure comes from a rerun with the lint outputs deleted; the alignment checks had already run once.
- The `:app` test task keeps its own 15 min timeout.

## 2. Sticker detector on the R8 build

`bash .github/scripts/run-cornerr8-instrumentation.sh emulator-5580` on a headless, read-only
`GalaxyTabS7FE_API34` AVD (API 34, x86_64, google_apis): exit 0, 4 of 4 cases passed, none skipped
([XML](cornerr8-emulator-pass.xml.txt), [parity and benchmark log](cornerr8-emulator-parity.log)).

| Case | Result |
| --- | --- |
| `pcToAndroidPeakParityAndThreeFaceLatticeRecoveryOnTuningStills` | passed; max error 0.0001 px, 3/3 faces and edges on all 3 stills |
| `copyModelInputIsFalseBeforeAnyDetectAndFillsInputBytesAfterDetectRgb` | passed |
| `aReleasedDetectorReopensANewNativeSessionForTheNextScan` | passed |
| `endToEndPipelineMeetsPhysicalR8LatencyBudgetAndRejectsNegatives` | passed; the latency budget is not asserted on an emulator |

Emulator parity passes, so no skip is allowed. With the stills removed from the device the Gradle task still
reported success with the parity case skipped ([XML](cornerr8-emulator-no-stills.xml.txt)); the script's XML guard
exited 1 on that result (`3 cases passed but ... declares 4`), and also on an empty results directory.
Pillow 12.3.0 from PyPI (the pin in `release.yml`) decodes the 3 JPEGs to the same RGB bytes as the PC's Pillow.

Time: 370 s for the script with a cold build, Gradle on 2 cores, emulator already booted. Estimated 5-10 min added to
the release workflow's `instrumentation` job (timeout 120 min; whole pilot runs took 27-33 min). The workflow
change itself (venv, two-line emulator script) has not run on GitHub.

Limit: `cornerR8` adds keep rules for the test APK (all `dev.cubentia`, `kotlin`, `kotlinx`), so it proves LiteRT
under the shipped keep rules, not the shrinking of app code.

## 3. AppShell recreation flake

CI run 46098714223 attempt 1, job 140835995180 ([excerpt](flake-ci-run-46098714223-excerpt.log)): 1624 tests, 1
failed, `ComposeTimeoutException at AppShellTest.kt:715`, while `:core:solver:test` ran in the same build.

Hypothesis: `keepsGeneratedScramble` clicked `stageDetail:practice` before the progress read arrived; the button is
disabled while the Stage is locked, and the click does nothing.

A temporary, uncommitted `delay` in the test's progress read plus a print before the click:

| Run | Result |
| --- | --- |
| 3 s delay, before the fix ([output](flake-injected-3s-before-fix.xml.txt)) | both Stage-practice recreation tests: `disabled=true progressEvents=0`, then the same exception at the same wait (line 719 with the injected lines) |
| 3 s delay, after the fix ([output](flake-injected-3s-after-fix.xml.txt)) | all 5 recreation tests passed, `disabled=false progressEvents=24` at the click |
| 8 s delay, after the fix ([output](flake-injected-8s-after-fix.xml.txt)) | both Stage-practice tests passed; `last layer practice` failed on its own, unchanged 5 s progress wait |

The fix waits up to 30 s until the target node is enabled before clicking. No assertion changed.

What this proves: a progress read that arrives after the click produces exactly the reported failure, and the fix
removes that path. What it does not prove: the CI log records neither the button state nor the progress count, so it
cannot show that this is what happened in that run. A click that landed with the Lesson then taking over 5 s to start
on a loaded runner would fail at the same line; that wait is unchanged.
