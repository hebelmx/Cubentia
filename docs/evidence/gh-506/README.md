# GitHub #506: core tests, tutor fixes and CI tooling follow-ups

Date: 2026-12-03. Host: local Kali, JDK 25. No physical device was used. The two file-splitting refactors in the issue
are out of scope.

## Items

| Item | Change | Proof |
| --- | --- | --- |
| Retired `tools/sticker-model` | README marked archived; training writes model, card and provenance under the gitignored `artifacts/`; `evaluate.py` without `--model` exits with an archived message; the two model-file tests skip with a reason. Folder kept (other tools and tests read it). | `sticker-model.log` (22 tests, 2 skipped). No retrain was run. |
| CI gaps | `app-release-checks` runs `:app:checkCameraSize`; `r8-and-release011` runs the release011 size, ELF, manifest, camera classpath, shadow reader, fixture writer and SDK denylist gates; `core-checks` runs the center-model Python tests. Job ids, names and `needs` unchanged. | `CiWorkflowTest` (`build-logic.log`), `build.log`, `release011.log`, `center-model.log`. Not yet run on GitHub Actions. |
| Parity test tolerance and silent skip | Tolerance 1.0 px to 0.01 px; with no stills it fails on a non-emulator unless `cubentia.allowMissingTuningStills=true`; a partial push fails everywhere. | `TuningStillsPolicyTest`; emulator runs below. |
| Fast-device render sync timeout | HIGH tier 300 s to 600 s, equal to MID. It is unmeasured. | `DeviceSpeedTierTest`. |
| Tutor config | A face listed with only some of its three turns is rejected (`PARTIAL_FACE`); `maxDepth` is 1..2, schema agrees. | `ContentValidatorTest`, `ContentLoaderTest`, `shippedContentTest` (in `build`). |
| Plan Move judged harmful | The next Move of a Planned Guided recovery is not counted as a mistake. | `AdaptiveAssistanceSessionTest`, virtual and physical: shipped `lesson-03-01`, `U' B L U`, plan `U' L' B' U`, whose first Move is judged Harmful. |
| Demonstration replay | New `StepDemonstrated` event; demonstrated steps are session state and in the snapshot. | `AdaptiveAssistanceSessionTest`, `TransitionsTableTest`, `RoomSessionSnapshotRepositoryTest` (including an old payload), `LessonScreenTest` reopen test; `reopen-mutation.log` shows that test failing with the old composition-local memory. |
| Weak certainty assertion | Asserts exactly `LIKELY` with two commuting candidates (`U D`, `D U`). | `AssessTest`. |

## Full verification

- `./gradlew --no-daemon spotlessCheck build :app:checkCameraSize`: successful (`build.log`). Test results on this tree:
  `:core:domain` 1143, `:core:application` 539, `:app` debug unit 1955 (7 skipped), no failures.
- `./gradlew --no-daemon -p build-logic test`: successful, 213 tests (`build-logic.log`).
- release011 gates: successful (`release011.log`).
- Center-model tests: 7 passed (`center-model.log`).
- `:app:checkCameraSize` currently projects the same figure as the default release estimate (26,638,630 B): the release
  build already carries the camera, so the projection adds 0 B.

## Emulator parity runs

`GalaxyS24FE_API36` AVD (Android 16, x86_64) on `emulator-5580`, started headless and read-only, shut down afterwards.
The `jpg-only` and `full` runs were made after the review fix that drops the JPEG fallback (only the `.png` name counts);
`absent` and `partial` predate it.

`ANDROID_SERIAL=emulator-5580 ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.cubentia.app.camera.LiteRtStickerCenterDetectorDeviceTest`

| Run | Stills on device | Result | Files |
| --- | --- | --- | --- |
| absent | none | 4 tests, 0 failed, parity test skipped (assumption) | `emulator-absent-*` |
| jpg-only | the 3 JPEG fixtures, no PNG | 4 tests, 0 failed, parity test skipped: a JPEG does not count | `emulator-jpg-only-*` |
| partial | 1 of 3 | parity test failed, naming the 2 missing files | `emulator-partial-*` |
| full | 3 of 3, PNG (`emulator-stills.txt`) | 4 tests passed, none skipped | `emulator-full-*` |

| Still | PC peaks | Android RGB peaks | Max peak error |
| --- | ---: | ---: | ---: |
| `lenovo-tb128xu_stka_bar-warm/corner-1` | 27 | 27 | 0.0001 px |
| `lenovo-tb128xu_stlb_bar-warm/corner-1` | 27 | 27 | 0.0001 px |
| `sm-s721u1_stla_bar-cool-2/corner-2` | 28 | 28 | 0.0001 px |

The peak counts of the first two stills differ from the 2026-11-25 table in
`docs/evidence/10-31/litert-v2-int8-benchmark.md` (30 and 29). Commit `c4cd2584` (2026-11-28) gave the PC peak decoder the
app's plateau tie-break and regenerated the expected peaks, which explains the 27 / 27.
`_bmad-output/implementation-artifacts/spec-issue-435-decode-peaks-plateau.md` records 0.0001 px on the Lenovo TB128XU
(arm64) against those expectations. The Galaxy S24 FE was not re-measured against them.

Logcat files have the stack-trace frames removed.

## Limits

- An x86_64 emulator does not prove arm64, and this change ran on no arm64 device. The 0.01 px tolerance rests on the
  0.0001 px of the Lenovo TB128XU against the current expectations (2026-11-28, spec-issue-435; the detector class has
  changed since) and of both physical devices against the earlier ones (2026-11-25, 10-31 evidence).
- The release-tag instrumentation run (`release.yml`, `.github/scripts/run-instrumentation.sh`) uses an emulator and
  pushes no stills, so it still skips parity.
- The fail branch for a physical device with no stills is proven only by the JVM policy test. The opt-out argument was not
  exercised on a device.
- A physical-device run of the whole debug instrumented suite now needs the stills pushed, or the opt-out argument.
- No device with 10 GiB of RAM or more has run the render sync test. Recommendation: keep the 600 s HIGH tier until one
  does, then set its limit from that time.

## CI headroom

On the latest successful main-line run on 2026-12-03 (push of `91fe7ea8`, run 47122829044) the R8 and release011 job took
about 5.5 min and the app release job about 8 min, both with a 25 min limit. The new steps are not yet timed on GitHub
Actions.
