# GH #494: check on the physical devices

2026-12-02, benchmark APK built from commit `9073f556`, installed with `adb install -r`. Font scale 2.0, dark theme. Status bars (and the Lenovo taskbar) are cropped off and the images are scaled to 50%. `CASE_RECOGNITION` is OFF on this build, so *Recognize case* does not show; the Library title beside that button is covered by the emulator (debug) screenshots and `NarrowPortraitWordBreakTest`.

| Device | Shots | Result |
|---|---|---|
| Galaxy S24 FE (1080x2340 @ 450 dpi) | `s24fe-{portrait,landscape}-{stage,library,learn}.png` | Stage header, Library title, Learn top bar and tab row keep words whole. The Stage **list** row for *Cube fundamentals* still breaks inside the word in portrait (deferred). |
| Lenovo TB128XU | `lenovo-portrait-{stage,library,learn}.png` | No word breaks. |

Settings were recorded and restored: font scale 1.0 on both; auto-rotate on (S24 FE), off (Lenovo); user rotation 0. Screen timeout and lock were not touched. On the Lenovo, one mis-aimed tap opened the unfinished Lesson from the *Continue* card; nothing inside it was tapped.
