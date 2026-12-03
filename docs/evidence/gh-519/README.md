# GH-519: Solve tab cube on a landscape phone

Emulator screenshots, 2026-12-02. **No physical device was used.** The S24 FE emulator stands in for the Galaxy S24 FE, and the Tab S7 FE emulator stands in for the Lenovo TB128XU (which has no AVD).

| Stand-in for | AVD | Android | Screen |
|---|---|---|---|
| Galaxy S24 FE | `GalaxyS24FE_API36` | API 36 | 1080×2340 @ 450 dpi |
| Lenovo TB128XU | `GalaxyTabS7FE_API34` | API 34 | 2560×1600 @ 320 dpi (1280×800 dp) |

Debug APK, started headless. "Before" is the unchanged baseline `6ef6823d`; "after" is that baseline plus the GH-519 change. System UI demo mode fixes the status bar in most shots.

| File | Device | Orientation | Font scale | Theme | Shows |
|---|---|---|---|---|---|
| `before-s24-landscape-1.0.png` | S24 FE | landscape | 1.0 | light | The bug: the cube is a tiny icon |
| `before-s24-portrait-1.0.png` | S24 FE | portrait | 1.0 | light | Baseline portrait |
| `after-s24-landscape-1.0.png` | S24 FE | landscape | 1.0 | light | Stage beside the controls; sticker colors readable |
| `after-s24-landscape-1.0-dark.png` | S24 FE | landscape | 1.0 | dark | Same, dark |
| `after-s24-landscape-2.0.png` | S24 FE | landscape | 2.0 | light | Same cube size at 200% |
| `after-s24-landscape-2.0-dark.png` | S24 FE | landscape | 2.0 | dark | Same, dark |
| `after-s24-landscape-2.0-scrolled.png` | S24 FE | landscape | 2.0 | light | Controls pane scrolled: rotation keys and Haptics |
| `after-s24-landscape-2.0-move.png` | S24 FE | landscape | 2.0 | light | A Move key tapped in the scrolled pane turns the cube |
| `after-s24-portrait-1.0.png` | S24 FE | portrait | 1.0 | light | Pixel-identical to the baseline |
| `before-tab-landscape-1.0.png`, `after-tab-landscape-1.0.png` | Tab S7 FE | landscape | 1.0 | light | Pixel-identical: tablet stays stacked |
| `before-tab-portrait-1.0.png`, `after-tab-portrait-1.0.png` | Tab S7 FE | portrait | 1.0 | light | Pixel-identical: tablet stays stacked |
| `after-tab-landscape-2.0.png`, `after-tab-portrait-2.0.png` | Tab S7 FE | both | 2.0 | light | Stacked, cube readable |

Pixel identity was checked with ImageMagick `compare -metric AE` (0 differing pixels).

The automated check of this layout is `app/src/test/kotlin/dev/cubentia/app/ui/solve/SolveLandscapeLayoutTest.kt`. The TalkBack order was checked only by that test in Robolectric; no real TalkBack pass was done.

Physical-device check (adb): see [device/README.md](device/README.md).
