# Story 10.42 class-byte record

Measured with `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`.

- **Before:** the untouched baseline tree `a11f2ffc`, `./gradlew :app:checkCameraSize :app:checkReleaseSize` (BUILD SUCCESSFUL).
- **After:** the removal (Story 10.42, uncommitted worktree on that baseline), `./gradlew spotlessCheck build :app:checkCameraSize :app:checkReleaseSize` (BUILD SUCCESSFUL).

Release ships the camera since 0.11.0, so the camera classes are inside the release estimate and the report's separate
"Debug camera classes" line is 0 on both sides.

## `app/build/reports/cubentia/release-size.txt`

Before:

```text
Cubentia release installed-size estimate (bytes)
AAB: 16842860
Universal APK: 13228754
Uncompressed dex: 4443004
App-data allowance: 153600
Installed estimate (APK + 3 x dex + data): 26711366
Budget: 30000000
Headroom: 3288634
```

After:

```text
Cubentia release installed-size estimate (bytes)
AAB: 16760194
Universal APK: 13195986
Uncompressed dex: 4384956
App-data allowance: 153600
Installed estimate (APK + 3 x dex + data): 26504454
Budget: 30000000
Headroom: 3495546
```

| Line | Before | After | Delta |
| --- | ---: | ---: | ---: |
| AAB | 16,842,860 | 16,760,194 | -82,666 |
| Universal APK | 13,228,754 | 13,195,986 | -32,768 |
| Uncompressed dex | 4,443,004 | 4,384,956 | -58,048 |
| Installed estimate (APK + 3 x dex + data; budget 30,000,000) | 26,711,366 | 26,504,454 | -206,912 |
| Headroom | 3,288,634 | 3,495,546 | +206,912 |

The installed estimate counts the dex three times beside the APK: -206,912 = -32,768 + 3 x -58,048.

The uncompressed dex figure is the measured drop. The APK figure is exactly -32,768 B (8 x 4,096) because the APK is
zip-aligned to 4,096 B pages, so its size moves in whole pages and says only that about eight pages went. The two sides
were built with different command lines (the after side also ran `spotlessCheck build`); both size tasks read the same
release artifacts, so this does not change the figures.

## `app/build/reports/cubentia/camera-size.txt`

Before:

```text
Cubentia camera installed-size estimate (bytes)
Release estimate: 26711366
Debug camera classes excluding debug-only tools and sticker reader: 0
Additional runtime jars and single-ABI native libraries: 0
Camera model/runtime assets: 0
Projected camera size: 26711366
Budget: 30000000
LiteRT allowed: true
Forbidden artifacts: none
```

After:

```text
Cubentia camera installed-size estimate (bytes)
Release estimate: 26504454
Debug camera classes excluding debug-only tools and sticker reader: 0
Additional runtime jars and single-ABI native libraries: 0
Camera model/runtime assets: 0
Projected camera size: 26504454
Budget: 30000000
LiteRT allowed: true
Forbidden artifacts: none
```

| Line | Before | After | Delta |
| --- | ---: | ---: | ---: |
| Release estimate | 26,711,366 | 26,504,454 | -206,912 |
| Debug camera classes | 0 | 0 | 0 |
| Projected camera size (budget 30,000,000) | 26,711,366 | 26,504,454 | -206,912 |

## What the difference is

The release build before this story already contained both readers: the continuous mapper, which it ran, and the
free-order reader, which only the debug build ran. The drop is the mapper and what only it used
(`ContinuousFaceletMapper`, `ContinuousColorModel`, `ContinuousCubeGeometry`, `SavedCalibrationAnchor`,
`MapperDeviation`, `UnreadSlot`, the snapshot and cue types), the mapper branches of the Quick Scan screen, flow,
pipeline and activity (the net, *Review and Correct*, the early review, the saved-calibration plumbing), and ten strings
in `en.json`. Nothing was added to the release build: it now runs the reader it already carried.
