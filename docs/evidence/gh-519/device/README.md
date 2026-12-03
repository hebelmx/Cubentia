# GH-519: physical device check (adb only, no human input)

- Commit: `899a8ef0791b9610f75eea6e7f0c2476db600e1c` (main, merge of PR #522)
- Build: `./gradlew --no-daemon :app:assembleBenchmark`; APK SHA-256 `cd7fb67adf568642758d81cb45fce985c42fca905637273933180706c631f388`
- The previously installed build was the benchmark variant with the same signing certificate (SHA-256 `6edec635...54b77c1`). Installed with `adb install -r` on both devices (Success); first-install time unchanged, nothing uninstalled or cleared.
- Run: 2026-12-02 (device local time, CST). Dark theme (as set on the devices).
- `SolveLandscapeLayoutTest` (Robolectric) rerun on this commit: 16 tests, 0 failures.

## Images

Status bar cropped off every image (Lenovo: also the launcher taskbar). Cube sizes are the visible cube in screenshot pixels, estimated by eye.

| File | Device | Android | Orientation | Font scale | Cube (approx. px) | Result |
|---|---|---|---|---|---|---|
| galaxy-portrait-1.0.png | Galaxy S24 FE (SM-S721U1) | 17 (API 37) | portrait | 1.0 | 400 x 420 | Normal |
| galaxy-landscape-1.0.png | Galaxy S24 FE | 17 | landscape | 1.0 | 440 x 460 | Stage beside the controls; sticker colors readable |
| galaxy-landscape-2.0.png | Galaxy S24 FE | 17 | landscape | 2.0 | 440 x 460 | Same cube size; colors readable |
| galaxy-landscape-2.0-scrolled.png | Galaxy S24 FE | 17 | landscape | 2.0 | 440 x 460 | Controls pane scrolls to Move keys, rotations and Haptics; cube stays |
| lenovo-portrait-1.0.png | Lenovo TB128XU | 13 (API 33) | portrait | 1.0 | 710 x 740 | Normal |
| lenovo-landscape-1.0.png | Lenovo TB128XU | 13 | landscape | 1.0 | 335 x 350 (of 2000 x 1200) | Stacked tablet layout; colors readable |
| lenovo-landscape-2.0.png | Lenovo TB128XU | 13 | landscape | 2.0 | 285 x 305 | Smaller than at 1.0, colors still readable |

## Verdict per issue point

1. Galaxy S24 FE landscape, cube large enough to read sticker colors: **proven** (font 1.0). In landscape it is slightly larger than in portrait.
2. Lenovo TB128XU and 200% font scale checked: **proven**. Checked on both devices; colors readable in every shot.
3. A test or documented device check covers the landscape phone layout: **proven** (this document, plus `app/src/test/kotlin/dev/cubentia/app/ui/solve/SolveLandscapeLayoutTest.kt`).

## Honest gaps

- Light theme was not checked on the devices (the issue saw the bug in both themes); the theme was not changed.
- Only the solved free cube was shown; no scrambled state, no move tapped, and no solve or playback screen was opened.
- Only one landscape direction (`user_rotation 1`). Portrait at 2.0 was not captured.
- No "before" shot of the bug on these devices: the old build was replaced without capturing its landscape Solve tab.
- Readability is a visual judgement from screenshots, not from a person holding the device.
- Lenovo landscape leaves much unused width around the cube; it is far smaller than in portrait (the tablet layout is stacked). At 200% it shrinks further. Not the reported phone bug, but a possible follow-up.
- Galaxy landscape at 200%: "Scan my cube", "Quick Scan" and "Enter colors" touch each other with no vertical gap.

## Device state

- Settings before and after (accelerometer_rotation / user_rotation / font_scale): Lenovo 0 / 0 / 1.0; Galaxy 1 / 0 / 1.0. Restored exactly. Screen timeout (86400000) and lock not touched.
- Reinstalling restarted the app. The Galaxy had a Cube fundamentals lesson open in the foreground (no input for about a minute before the first check); it was left on the Learn tab, not back inside the lesson. The Lenovo was on the launcher's recent-apps view; it was left on the home screen.
- The temporary `/sdcard/d519.xml` UI dump was removed from both devices.
