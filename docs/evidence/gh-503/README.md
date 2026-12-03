# GH #503: solution style check on the emulator

Date: 2026-12-03. Emulator `GalaxyS24FE_API36` on port 5580 (headless, read-only snapshot), debug build of branch `fix/issue-503-practice-and-styles` at 44eaf428 app code. No physical device was used.

## Steps

1. Onboarding: *I can already solve it*, *I know 2-look OLL and PLL*.
2. Solve tab, *Enter colors*: U=WWWWWWWWW R=RRRRRRYYY F=GGGGGGYYR D=ORGBYGOOB L=OOOOOOBYG B=BBBBBBRYY. The 54 sticker labels were read back and matched before *Accept*.
3. *I'm following on my cube*, then *2-look*, then *Full OLL + PLL*, then *Done* until the end.

## Observed

| Screenshot | What it shows |
|---|---|
| ![entry](01-entered-cube.png) | The last entered face, with *Accept*. |
| ![shortest](02-shortest-solution.png) | Shortest solution, 19 moves. *Full OLL + PLL* is marked as suggested. |
| ![following](03-following-on-my-cube.png) | Physical mode after *I'm following on my cube*. |
| ![two look](04-two-look-chosen.png) | *2-look* loaded while following: 20 moves, starting z2, segment OLL 2. |
| ![full](05-full-oll-pll-chosen.png) | *Full OLL + PLL* loaded: 20 moves. For this cube the length, the segment label and the seven visible first moves match *2-look*. |
| ![locked](06-after-first-done-styles-locked.png) | After the first *Done* the other styles are disabled with "Go back to step 1 to change style". |
| ![h perm](07-h-perm-segment.png) | Segment H perm, slice moves on the 2D net. |
| ![solved](08-solved.png) | 20 / 20, the net is solved (yellow up, green front) and the app says the cube should be solved. |

Moves played with *Done* in *Full OLL + PLL*: z2, then OLL 2 `F R U R' U' F' f R U R' U' f'`, then H perm `M2 U M2 U2 M2 U M2`.

## Open gap

The sequence was not performed on a real cube. The solved end state above is the app's own model of the cube.

## Automated checks

At the final code, `./gradlew --no-daemon spotlessCheck build` and `./gradlew --no-daemon -p build-logic test` succeeded: 3850 tests, 0 failures, 7 skipped. The screenshots above were taken at 44eaf428; later commits changed only tests, the CI artifact name and records.

## Open points

- Real-cube playback of a 2-look or Full OLL + PLL solution (Lenovo, S24 FE).
- `epic-14-retro-item-226`: Solution Playback and Algorithm practice have no *I did something else* control or mismatch ladder; the test pins the behaviour that exists.
- The CI result upload can only be seen on a failing workflow run.
