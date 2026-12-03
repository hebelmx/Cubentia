# GitHub #506: stills parity on the physical Lenovo TB128XU

Date: 2026-12-03. Device: Lenovo TB128XU (serial HA1S28MM), Android 13 (API 33), arm64-v8a. Tree: `052af2e4`.
Build: **debug** APKs (not R8). Class: `dev.cubentia.app.camera.LiteRtStickerCenterDetectorDeviceTest`.

## Commands

```bash
export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk
./gradlew --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest
adb -s HA1S28MM install -r app/build/outputs/apk/debug/app-debug.apk
adb -s HA1S28MM install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
RUNNER=com.exxerpro.cubentia.test/androidx.test.runner.AndroidJUnitRunner
CLS=dev.cubentia.app.camera.LiteRtStickerCenterDetectorDeviceTest
# (a)
adb -s HA1S28MM shell am instrument -w -r -e class $CLS $RUNNER
# (b)
adb -s HA1S28MM shell am instrument -w -r -e cubentia.allowMissingTuningStills true -e class $CLS $RUNNER
# (c) PNG made from Fixtures/corner/<group>/<still>.jpg with PIL 12.3.0 (10-31 evidence, section 4), pushed, then (a) again
```

The stills directory `/data/local/tmp/cubentia-10-31-tuning` already held 3 JPEG and 3 PNG files dated 2026-11-25.
For these runs it was renamed to `...-tuning.aside-gh506`. For (c) a new directory was made and the 3 new PNGs pushed
into it. Afterwards only those 3 files and that directory were removed and the original was renamed back; the SHA-256
of all 6 original files is unchanged. The 3 new PNGs have the same SHA-256 as the emulator run (`emulator-stills.txt`)
and as the pre-existing PNGs.

## Outcomes

| Run | Parity test | Whole class (4 tests) |
| --- | --- | --- |
| (a) no stills | failed for the 3 missing PNGs, as expected | 2 failed: parity and latency |
| (b) no stills, opt-out | skipped by assumption (status -4), as expected | 1 failed: latency |
| (c) 3 PNGs | passed, max PC-to-Android error 0.0001 px (limit 0.01 px) | 1 failed: latency |

`endToEndPipelineMeetsPhysicalR8LatencyBudgetAndRejectsNegatives` failed in all three runs: 640x480 end-to-end p50
85.6 to 85.8 ms against the 50 ms budget. It does not use the stills. These runs used the debug build, while the budget
is defined for the R8 (`cornerR8`) run, so this is likely the build type; no R8 run was made to confirm it. The other two
tests passed in all runs.

## Key output

(a)

```
java.lang.AssertionError: Tuning stills missing under /data/local/tmp/cubentia-10-31-tuning: [lenovo-tb128xu_stka_bar-warm_corner-1.png, lenovo-tb128xu_stlb_bar-warm_corner-1.png, sm-s721u1_stla_bar-cool-2_corner-2.png]. Push the lossless PNGs with the commands in docs/evidence/10-31/litert-v2-int8-benchmark.md section 4. Only when none is pushed, -Pandroid.testInstrumentationRunnerArguments.cubentia.allowMissingTuningStills=true skips.
I LiteRtCenterDeviceTest: BENCHMARK model=Lenovo TB128XU size=640x480 posFrames=60 posE2eP50Ms=85.58 posE2eP90Ms=143.14 posE2eMinMs=69.06 posE2eMaxMs=252.12 posDetP50Ms=30.68 negE2eP50Ms=48.49 posWithFaces=60/60 negClean=15/15 overlaysChecked=154
E TestRunner: failed: endToEndPipelineMeetsPhysicalR8LatencyBudgetAndRejectsNegatives
E TestRunner: failed: pcToAndroidPeakParityAndThreeFaceLatticeRecoveryOnTuningStills
I TestRunner: run finished: 4 tests, 2 failed, 0 ignored
```

(b)

```
org.junit.AssumptionViolatedException: Pushed tuning stills absent under /data/local/tmp/cubentia-10-31-tuning (emulator or opted out); skipping file-backed parity
I LiteRtCenterDeviceTest: BENCHMARK model=Lenovo TB128XU size=640x480 posFrames=60 posE2eP50Ms=85.63 posE2eP90Ms=149.26 posE2eMinMs=69.36 posE2eMaxMs=249.07 posDetP50Ms=30.66 negE2eP50Ms=48.87 posWithFaces=60/60 negClean=15/15 overlaysChecked=154
E TestRunner: failed: endToEndPipelineMeetsPhysicalR8LatencyBudgetAndRejectsNegatives
E TestRunner: assumption failed: pcToAndroidPeakParityAndThreeFaceLatticeRecoveryOnTuningStills
I TestRunner: run finished: 4 tests, 1 failed, 0 ignored
```

(c)

```
I LiteRtCenterDeviceTest: BENCHMARK model=Lenovo TB128XU size=640x480 posFrames=60 posE2eP50Ms=85.76 posE2eP90Ms=140.87 posE2eMinMs=68.95 posE2eMaxMs=254.86 posDetP50Ms=30.67 negE2eP50Ms=48.48 posWithFaces=60/60 negClean=15/15 overlaysChecked=154
E TestRunner: failed: endToEndPipelineMeetsPhysicalR8LatencyBudgetAndRejectsNegatives
I LiteRtCenterDeviceTest: PARITY RGB id=lenovo-tb128xu_stka_bar-warm/corner-1 size=206x206 pcPeaks=27 androidPeaks=27 maxPxErr=0.0001 faces=3/3 sharedEdges=3/3 detMs=30.96
I LiteRtCenterDeviceTest: PARITY YUV id=lenovo-tb128xu_stka_bar-warm/corner-1 androidPeaks=28 faces=3/3 sharedEdges=3/3 detMs=30.64
I LiteRtCenterDeviceTest: PARITY RGB id=lenovo-tb128xu_stlb_bar-warm/corner-1 size=206x206 pcPeaks=27 androidPeaks=27 maxPxErr=0.0001 faces=3/3 sharedEdges=3/3 detMs=30.68
I LiteRtCenterDeviceTest: PARITY YUV id=lenovo-tb128xu_stlb_bar-warm/corner-1 androidPeaks=28 faces=3/3 sharedEdges=3/3 detMs=30.63
I LiteRtCenterDeviceTest: PARITY RGB id=sm-s721u1_stla_bar-cool-2/corner-2 size=422x422 pcPeaks=28 androidPeaks=28 maxPxErr=0.0001 faces=3/3 sharedEdges=3/3 detMs=30.62
I LiteRtCenterDeviceTest: PARITY YUV id=sm-s721u1_stla_bar-cool-2/corner-2 androidPeaks=29 faces=3/3 sharedEdges=3/3 detMs=30.57
I TestRunner: run finished: 4 tests, 1 failed, 0 ignored
```

## Device state afterwards

- The debug app `com.exxerpro.cubentia` was updated in place with `install -r` (first install time unchanged,
  2026-12-02 04:27). No uninstall or data clear. The app was in the foreground before (last user input about 9.5 h
  earlier); install and instrumentation stopped it and it was not relaunched.
- The test APK `com.exxerpro.cubentia.test` is left installed.
- No settings changed. The pre-existing stills are back in place.
- Raw instrumentation output: `.git/bmad-orchestrate/dev506/` in the main checkout.
