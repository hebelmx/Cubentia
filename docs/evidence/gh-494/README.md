# GH #494: narrow portrait at 200% font

Emulator evidence (accepted by the Product owner for this layout issue): AVD `GalaxyS24FE_API36`, 1080x2340 at 450 dpi (384 dp wide), `font_scale` 2.0, light theme, debug build. *Recognize case* shows only on builds that raise `CASE_RECOGNITION` (debug and benchmark). `before-*` is a build of the unchanged code at `402c5276`; `after-*` is the fix. Status bars are cropped off and the images are scaled to 50%.

| Screen | Portrait before | Portrait after | Landscape before / after |
|---|---|---|---|
| Stage detail header | [fundam / entals](before-portrait-stage.png) | [badge below, words whole](after-portrait-stage.png) | [before](before-landscape-stage.png) / [after](after-landscape-stage.png), badge beside |
| Library title | [Librar / y](before-portrait-library.png) | [button below](after-portrait-library.png) | [before](before-landscape-library.png) / [after](after-landscape-library.png), button beside |
| Learn top bar and tab row | [before](before-portrait-learn.png) | [after](after-portrait-learn.png) | [before](before-landscape-learn.png) / [after](after-landscape-learn.png) |

The before and after images for portrait Learn, landscape Learn and landscape Stage detail are byte-identical because those surfaces did not change. They are a regression check; the Learn top bar and tab row showed no mid-word break on the baseline.

[after-portrait-stage3.png](after-portrait-stage3.png) shows a hyphenated title, *First-layer corners*: the compound fits beside *Locked*, so the badge stays there.

Not covered by this fix: the Stage **list** row for *Cube fundamentals* still breaks inside the word in portrait (visible in both `*-portrait-learn.png` images). The spec excludes the Stage list rows.

Physical-device check (adb): see [device/README.md](device/README.md).

JVM coverage: `NarrowPortraitWordBreakTest` (every Course and 2-look Stage header in every status, the locked 2-look header, the Library title with and without *Recognize case* and BETA, the Learn top bar and tab row, and the side-by-side cases at font 1.0 and in landscape).
