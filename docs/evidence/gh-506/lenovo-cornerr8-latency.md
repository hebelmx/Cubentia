# GitHub #506: detector latency on the Lenovo TB128XU, R8 build

Item `issue-506-deferred-lenovo-debug-latency-test`. Date: 2026-12-09. Tree: `02247a02` (origin/main).
Device: Lenovo TB128XU (serial HA1S28MM), Android 13 (API 33), AC powered, battery 53 %, 28.7 C, thermal status 0.
Build: **cornerR8** (release R8 and keep rules, debug-signed), the build type the 50 ms budget is defined for.

## Commands

```bash
./gradlew --no-daemon -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest :app:assembleDebug
adb -s HA1S28MM uninstall com.exxerpro.cubentia   # the Play-installed 0.11.1 (other key); approved by the PO
adb -s HA1S28MM install -r app/build/outputs/apk/cornerR8/app-cornerR8.apk
adb -s HA1S28MM install -r app/build/outputs/apk/androidTest/cornerR8/app-cornerR8-androidTest.apk
adb -s HA1S28MM shell am instrument -w -r -e class dev.cubentia.app.camera.LiteRtStickerCenterDetectorDeviceTest \
  com.exxerpro.cubentia.test/androidx.test.runner.AndroidJUnitRunner
```

The stills under `/data/local/tmp/cubentia-10-31-tuning` were the PNGs of 2026-11-25 (see `lenovo-parity.md`), not changed.

## Outcome: OK (4 tests), 64.8 s

```
I LiteRtCenterDeviceTest: BENCHMARK model=Lenovo TB128XU size=640x480 posFrames=60 posE2eP50Ms=49.34 posE2eP90Ms=75.08 posE2eMinMs=44.12 posE2eMaxMs=112.53 posDetP50Ms=30.81 negE2eP50Ms=36.66 posWithFaces=60/60 negClean=15/15 overlaysChecked=180
I LiteRtCenterDeviceTest: BENCHMARK model=Lenovo TB128XU size=1280x960 posFrames=60 posE2eP50Ms=49.19 posE2eP90Ms=66.29 posE2eMinMs=43.85 posE2eMaxMs=102.28 posDetP50Ms=30.63 negE2eP50Ms=36.54 posWithFaces=60/60 negClean=15/15 overlaysChecked=180
I LiteRtCenterDeviceTest: PARITY RGB id=lenovo-tb128xu_stka_bar-warm/corner-1 size=206x206 pcPeaks=27 androidPeaks=27 maxPxErr=0.0001 faces=3/3 sharedEdges=3/3 detMs=30.96
I LiteRtCenterDeviceTest: PARITY RGB id=lenovo-tb128xu_stlb_bar-warm/corner-1 size=206x206 pcPeaks=27 androidPeaks=27 maxPxErr=0.0001 faces=3/3 sharedEdges=3/3 detMs=30.86
I LiteRtCenterDeviceTest: PARITY RGB id=sm-s721u1_stla_bar-cool-2/corner-2 size=422x422 pcPeaks=28 androidPeaks=28 maxPxErr=0.0001 faces=3/3 sharedEdges=3/3 detMs=30.71
I TestRunner: run finished: 4 tests, 0 failed, 0 ignored
```

- The 50 ms end-to-end p50 budget holds on R8: 49.34 ms at 640x480 and 49.19 ms at 1280x960. The debug build's
  85.6 ms (`lenovo-parity.md`) was the build type, as suspected. Detection alone is about 30.7 ms on both builds.
- **The margin is small (0.66 ms).** A modest slowdown in the end-to-end pipeline on this device would fail the test;
  p90 is 66 to 75 ms and single frames reach 112 ms.

## Device state afterwards

The Play-installed 0.11.1 (versionCode 5) was uninstalled with its data, as the PO approved. The debug build of
`02247a02` is installed in its place and the test APK `com.exxerpro.cubentia.test` is left installed. To return to the
Play build: uninstall the debug app, then install from Play.
