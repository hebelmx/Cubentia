# GH-504: outline pixels and negative controls

Run on 2026-12-02 (local, UTC-6). **No physical device was used.** The emulator GPU (host Mesa Intel Iris Xe through the Android Emulator OpenGL ES Translator) stands in for a device GPU.

Debug build of branch `fix/issue-504-3d-cube-gesture-tests` (baseline `899a8ef0` plus the GH-504 change). XML `timestamp` values are UTC (so they read 2026-12-03); logcat times are the emulator's local clock (UTC-6).

## Drag-ghost outline on GL (emulator)

AVD `GalaxyS24FE_API36` (API 36), headless on `emulator-5580`. GPU mode is `host`, from the AVD's `config.ini` (`hw.gpu.enabled=yes`, `hw.gpu.mode=host`); no `-gpu` flag is passed.

```sh
export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk
$ANDROID_HOME/emulator/emulator -avd GalaxyS24FE_API36 -no-window -no-audio -no-snapshot-save -port 5580 &
$ANDROID_HOME/platform-tools/adb -s emulator-5580 wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'
ANDROID_SERIAL=emulator-5580 ./gradlew --no-daemon :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=dev.cubentia.app.render.CubeGhostOutlinePixelTest
```

Collected right after the passing run (the next run overwrites these outputs). The test writes the PNGs to the runner's `additionalTestOutputDir`, which Gradle pulls to the host.

```sh
OUT=app/build/outputs
DEV='GalaxyS24FE_API36(AVD) - 16'
cp "$OUT/androidTest-results/connected/debug/TEST-$DEV.xml" docs/evidence/gh-504/connected-test-pass.xml
grep -E 'CubeGhostOutline|TestRunner: (started|finished)' "$OUT/androidTest-results/connected/debug/$DEV/"logcat-*.txt \
  > docs/evidence/gh-504/connected-test-pass-logcat.txt
cp "$OUT/connected_android_test_additional_output/debugAndroidTest/connected/$DEV/"*.png docs/evidence/gh-504/
$ANDROID_HOME/platform-tools/adb -s emulator-5580 emu kill   # after the negative control below
```

| File | Shows |
|---|---|
| `connected-test-pass.xml` | The test passes |
| `connected-test-pass-logcat.txt` | `GL_RENDERER` and sampled pixels: outline `#A797FF` (sticker-highlight), inner stroke `#121417` (cubie-body), ghost center equal to the plain render, highlight-and-pulse control center tinted, R ghost outlining only inside its layer |
| `connected-test-upreview-forced-0-fail.xml` | Negative control: the test fails when the outline is not drawn |
| `ghost-outline-plain.png` | Front face, no ghost |
| `ghost-outline-ghost.png` | F ghost at 0 degrees, pulse 1, nothing highlighted |
| `ghost-outline-ghost-other-layer.png` | R ghost at 0 degrees: only the right column of the front face is outlined |
| `ghost-outline-highlight-pulse.png` | Control: one highlighted sticker with pulse 1 |

The renders are the production `CubeGlRenderer` and shaders drawn off screen (900 x 900 pbuffer, camera straight onto the front face) from snapshots published by `Cube3DRenderer`; they are not screenshots of the app screen.

### Negative control: `uPreview` forced to 0

Temporary edit in `app/src/main/kotlin/dev/cubentia/app/render/gl/CubeGlRenderer.kt`, reverted afterwards. Replace

```kotlin
GLES30.glUniform1f(uPreview, if (frame.emphasisFlags[i] and 4 != 0) 1f else 0f)
```

with

```kotlin
GLES30.glUniform1f(uPreview, 0f)
```

then rerun the connected command above and copy `TEST-$DEV.xml` to `connected-test-upreview-forced-0-fail.xml`.

## Release-gate-like run (API 34, SwiftShader, density 160)

The release workflow runs instrumented tests on an API 34 x86_64 emulator, so the updated test also ran on AVD `GalaxyTabS7FE_API34` started with `-no-window -no-audio -no-snapshot -read-only -gpu swiftshader_indirect -port 5580`, after `adb -s emulator-5580 shell wm density 160` (`pxPerDp` 1.0, a one-pixel inner stroke), with the same connected command. It passes: `connected-test-pass-api34-swiftshader.xml` and `connected-test-pass-api34-swiftshader-logcat.txt`. This is a local stand-in, not a run on the hosted runner.

## JVM negative controls (no device)

Both temporary edits were applied for one run and reverted afterwards:

- `app/src/main/kotlin/dev/cubentia/app/render/CubeGestureHost.kt` (gesture fix removed): `if (primary == null && second == null) break` replaced with `Unit`.
- `app/src/main/kotlin/dev/cubentia/app/ui/editor/StickerReviewNet.kt` (ring not drawn): `if (isInvalid) inset = drawRing(tokens.stickerHighlight, inset)` replaced with `if (isInvalid) inset = 0f`.

```sh
./gradlew --no-daemon :app:testDebugUnitTest --tests '*CubeGestureFrozenPairTest' --tests '*StickerReviewNetOutlinePixelTest'
```

The XML files are copies from `app/build/test-results/testDebugUnitTest/`, with only the `hostname` attribute replaced by `localhost`.

| File | Shows |
|---|---|
| `jvm-gesture-fix-removed-fail.xml` | Both cancel tests fail (the Move is committed); both normal-finish tests pass |
| `jvm-invalid-ring-removed-fail.xml` | The light and dark pixel tests fail (the sticker fill is drawn where the ring belongs) |
