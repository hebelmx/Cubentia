---
title: 'GH-519: Solve tab cube is drawn tiny on a landscape phone'
type: 'bugfix'
created: '2026-12-02'
status: 'done'
baseline_revision: '6ef6823dd6db03f2f9813ed1586d06aeced7695e'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: []
deferred:
  - summary: >-
      Landscape windows narrower than 440 dp and shorter than 480 dp keep the stacked Solve layout and can still draw a small cube.
    evidence: |-
      GH #558 lowered the side-by-side width from 520 to 440 dp; below it the header, stage and Move-key floor stack.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/freecube/FreeCubeScreen.kt
    severity: low
---

<intent-contract>

## Intent

**Problem:** GitHub issue #519: on the Galaxy S24 FE in landscape (font scale 1.0, light and dark) the cube on the Solve tab is drawn as a tiny icon in a wide panel, too small to read sticker colors; portrait is normal. The Solve header, the stage chrome and the Move-key floor are stacked in about 384 dp of height, leaving the 3D canvas a few tens of dp.

**Approach:** In a short landscape window, lay the free cube out side by side: the cube stage takes the full height on one side, and the Solve header actions plus the Move keys and switches scroll in a pane beside it. Every other window keeps today's stacked layout.

## Boundaries & Constraints

**Done when:** (1) in landscape on the Galaxy S24 FE the Solve tab cube is large enough to read its sticker colors; (2) the Lenovo TB128XU and 200% font scale are checked too; (3) a test or a documented device check covers the landscape phone layout.

**Always:** Portrait phones and tablets in either orientation keep their current layout. Every Solve action and Move key stays reachable (visible or by scrolling) at 100% and 200% font scale, touch targets stay at least 48 dp, existing test tags and TalkBack traversal order stay. Emulators only for device checks; say honestly that an emulator stands in for the Galaxy S24 FE and for the Lenovo.

**Never:** No change to the camera, scan screens or any camera preview pane; no change to Lesson, Playback, Library or editor layouts; no new Learner text; no new dependency or module; no change to Cube3DRenderer framing (fov, cube fit); never touch physical devices.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Landscape phone | Solve home, about 750x360 dp content, font 1.0, camera buttons and beta note shown | Stage and controls side by side; 3D canvas at least 160 dp tall | No error expected |
| Landscape phone, 200% | Same, font scale 2.0 | Canvas stays at least 150 dp tall; header actions and Move keys reachable by scrolling their pane | No error expected |
| Portrait phone | 411x891 dp | Stacked as before: header, stage above keys | No error expected |
| Tablet landscape | 1280x800 dp | Stacked as before | No error expected |
| Pauses-lesson note | Landscape phone with a Lesson session open | The note is in the controls pane, reachable | No error expected |
| Content not loaded | AppShell fallback free cube (no header) on a landscape phone | Same side-by-side layout, no header | No error expected |

</intent-contract>

## Code Map

- `app/src/main/kotlin/dev/cubentia/app/ui/freecube/FreeCubeScreen.kt` -- `FreeCubeScreen` (BoxWithConstraints, `safeDrawingPadding` + `padding(s4)`) stacks `CubeStage` (weight 1) over a scrolling controls column capped at `controlsMax` (floor `CONTROLS_MIN` = 96 dp). `CubeStage` spends 16 dp padding, a 48 dp toolbar row, a >= 24 dp caption box and 16 dp around `renderer.Content` (test tag `cube3d`). `STAGE_MIN` = 280 dp.
- `app/src/main/kotlin/dev/cubentia/app/ui/solve/SolveScreen.kt` -- `SolvePhase.Home` puts the action `FlowRow`/`Row`, `BetaNote` and `solve:pauseNote` above `Box(weight 1f) { FreeCubeScreen(...) }`, eating height from the stage.
- `app/src/main/kotlin/dev/cubentia/app/ui/shell/AppShell.kt` -- `Tab.SOLVE` (about line 1127) passes `safeDrawingPadding` modifier; fallback `FreeCubeScreen` without content. Rail layout from medium width. Read-only expected.
- `app/src/main/kotlin/dev/cubentia/app/render/Cube3DRenderer.kt` -- `Content` hosts a reused Android view through `AndroidView(factory = { view })`; if one composition switches layouts, move stage and controls with `movableContentOf` rather than recomposing them in a second branch. Read-only.
- `app/src/test/kotlin/dev/cubentia/app/ui/freecube/FreeCubeScreenTest.kt` -- Robolectric Compose tests at `w411dp-h891dp`; reuse its setup, `getUnclippedBoundsInRoot`, tags `freeCube:stage`, `cube3d`.
- `app/src/test/kotlin/dev/cubentia/app/ui/shell/AppShellSolveTest.kt` -- full-shell Solve tab tests; `@Config(qualifiers = ...)` per test is the pattern for window sizes.
- `docs/emulators.md` -- AVDs `GalaxyS24FE_API36` (1080x2340 @ 450 dpi) and `GalaxyTabS7FE_API34`.
- Evidence of the bug: `docs/evidence/12-18/pass2/screens/sheet-galaxy-s24fe-font1.0.png`.

## Tasks & Acceptance

**Execution:**
- `app/src/main/kotlin/dev/cubentia/app/ui/freecube/FreeCubeScreen.kt` -- add an optional header slot and a short-landscape layout (width greater than height and available height under the compact-height breakpoint of 480 dp, and wide enough for two usable panes): stage fills one pane, header + Move keys + switches scroll in the other; otherwise header above the unchanged stacked layout -- gives the stage the full height.
- `app/src/main/kotlin/dev/cubentia/app/ui/solve/SolveScreen.kt` -- hand the Home actions and notes to that header slot -- so they stop taking height from the stage in short landscape while portrait stays as is.
- `app/src/test/kotlin/dev/cubentia/app/ui/solve/SolveLandscapeLayoutTest.kt` -- new Robolectric Compose test of the matrix rows (landscape phone at font 1.0 and 2.0, portrait, tablet landscape): canvas height, side-by-side versus stacked, actions and a Move key reachable -- covers done-when 3.
- `docs/evidence/gh-519/` -- before/after emulator screenshots and a short `README.md` naming AVD, API, orientation and font scale: S24 FE emulator landscape before (font 1.0) and after (font 1.0 and 2.0) and portrait; Tab S7 FE emulator both orientations as the stand-in for the Lenovo TB128XU.

**Acceptance Criteria:**
- Given the Solve tab on the Galaxy S24 FE emulator in landscape at font 1.0 or 2.0, when it is shown in light or dark theme, then the cube is large enough that each visible sticker's color can be read.
- Given a portrait phone or a tablet in either orientation, when the Solve tab is shown, then the layout is the same as before this change.
- Given the landscape phone layout, when the Learner scrolls the controls pane, then Scan, Quick Scan, Enter colors, the Move keys and the Haptics switch can all be reached and used.

## Spec Change Log

## Review Triage Log

### 2026-12-02 — Review pass
- verdicts: 26 findings — high 0, medium 2, low 23, false 1, maybe-false 0
- findings:
  - `[low]` `[reject]` Blind: no Move key visible on first view at 200% font; keys clipped/fewer at 1.0 — real, but the intent contract accepts scrolling the pane, drag gestures on the full-height stage still turn the cube, and 200% in phone landscape is uncommon; reordering or compacting the header is more than a direct correction
  - `[low]` `[reject]` Blind: header buttons touch when wrapped at 200%; notes indented more than buttons — visible only at 200% (touching) and the note padding predates this change, as does touching in stacked portrait at 200%; spacing parameters would also shift the unchanged portrait layout
  - `[low]` `[reject]` Blind: front-colour label, rotated badge or caption may push the 200% canvas under 150 dp — measured at 704x328 dp, font 2.0: canvas 192 dp plain, 160 dp with the 1.5 s front notice, 108 dp with a long-press caption (cleared by the next Move); still about three times the broken canvas and readable; a fix needs a new caption/label layout
  - `[low]` `[reject]` Blind: keyboard/D-pad focus order is stage, header, keys side by side — composition order follows the visual left-to-right order; the contract pins TalkBack order only, which is kept
  - `[low]` `[patch]` Blind: traversal test omits Quick Scan and beta note; no real TalkBack pass recorded — added both tags to the order list and a README sentence that no real TalkBack pass was done
  - `[low]` `[reject]` Blind: non-beta header Row became FlowRow in every layout, without evidence — identical when both buttons fit; differs only where Row squeezed the second button; release flags (QUICK_SCAN BETA) never reach this branch; reverting would squeeze the narrow pane
  - `[medium]` `[defer]` Blind: short windows narrower than 520 dp stay stacked and are barely tested — confirmed by the sideBySide condition; pre-existing and outside the S24 FE/Lenovo windows; recorded in deferred (stacked-path assertions added under the verification-gap patch)
  - `[low]` `[patch]` Blind: S24 FE content case checks only canvas; 48 dp checked on height only; no threshold boundary tests — S24 case now runs the reachability checks and touch targets check width and height; boundary tests not added (constants are plain comparisons)
  - `[low]` `[patch]` Blind: SIDE_BY_SIDE_MIN_WIDTH comment claims each pane fits the toolbar — comment corrected
  - `[low]` `[reject]` Blind: EXPERIENCE.md does not describe the new Solve landscape rule — documentation only, no user-visible harm; planning artifacts are out of bounds for this run
  - `[low]` `[reject]` Blind: physical-device check not recorded as pending; live rotation on emulator unrecorded — the first part is a request to edit this spec (recorded under Auto Run Result anyway); the implementer did rotate on the emulator with state surviving
  - `[medium]` `[defer]` Edge: short landscape content under 520 dp (small phone, large display size) stays stacked with a small cube — same root cause as the narrow-window row; recorded in deferred
  - `[low]` `[reject]` Edge: at 200% front label or caption takes canvas height — measured (see third row): lowest 108 dp, transient or cleared by the next Move
  - `[low]` `[reject]` Edge: BETA badge squeezed when the pane is 214-250 dp at 200% — real by arithmetic only for 520-600 dp content at 200%, not the S24 FE pane (about 300 dp, screenshots intact); changing ScanButton adds layout complexity
  - `[low]` `[reject]` Edge claim: portrait layout not unchanged because of the Row to FlowRow change — same as the Blind FlowRow row: differs only where Row squeezed a button, in a flag mix release does not ship
  - `[low]` `[patch]` Verification gap: CONTROLS_MIN floor in a short stacked window no longer pinned — narrow short window test now asserts stacked order and a visible 48 dp Move key
  - `[low]` `[patch]` Verification gap: header without Quick Scan never tested in the side pane — added 200% landscape case without Quick Scan
  - `[low]` `[patch]` Verification gap: saved-state restore across the two layouts untested — added StateRestorationTester case; passes without code change
  - `[low]` `[reject]` Intent: boxes name physical devices, evidence is from emulators with gesture navigation — this run is emulator only by instruction; recorded as owed under Auto Run Result
  - `[low]` `[patch]` Intent: no Lenovo TB128XU sized window covered — added stacked cases at 1333x800 and 800x1333 dp
  - `[low]` `[reject]` Intent: tests assert canvas height, not drawn colors — readability is a visual judgement carried by the emulator screenshots
  - `[low]` `[reject]` Intent: tests render SolveScreen without the shell rail and insets — a content-area-sized case (704x328 dp) and emulator screenshots of the full shell cover it
  - `[low]` `[reject]` Intent: no S24 FE portrait screenshot at 200% — portrait takes the unchanged stacked path, pixel-identical at 1.0
  - `[false]` `[reject]` Intent: the trigger is window geometry, so it reaches other short landscape windows and the fallback free cube — this is the specified behaviour; no bad outcome described
  - `[low]` `[reject]` Intent: the Solve action Row became FlowRow in stacked layout too — same as the Blind FlowRow row
  - `[low]` `[reject]` Intent: in landscape fewer keys are visible and Haptics needs scrolling — trade-off the contract accepts to give the cube the full height

## Verification

**Commands:**
- `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk && ./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL

**Manual checks (if no CLI):**
- Emulator screenshots under `docs/evidence/gh-519/` show a readable cube in S24 FE landscape at 1.0 and 2.0 and unchanged portrait and tablet layouts.

## Auto Run Result

Status: done

**Summary:** In a short landscape window (wider than tall, under 480 dp high, at least 520 dp wide) the free cube stage now takes the full height and the Solve actions, notes, Move keys and switches scroll in a pane beside it. Other windows stay stacked. No camera, scan screen or camera preview pane changed.

**Files changed:**
- `app/src/main/kotlin/dev/cubentia/app/ui/freecube/FreeCubeScreen.kt` -- optional header slot and the side-by-side layout.
- `app/src/main/kotlin/dev/cubentia/app/ui/solve/SolveScreen.kt` -- Home actions and notes go into the header slot; the two-button header wraps when it does not fit.
- `app/src/test/kotlin/dev/cubentia/app/ui/solve/SolveLandscapeLayoutTest.kt` -- 16 Robolectric Compose tests of the layouts.
- `docs/evidence/gh-519/` -- before/after emulator screenshots and README.

**Review findings:** 26 findings. Patched entries: high 0, medium 0, low 7 (tests, one comment, one README sentence). Deferred: 1 (windows narrower than 520 dp). Rejected rows and their reasons are in the Review Triage Log.

**Follow-up review recommendation:** false.

**Verification:** `./gradlew --no-daemon spotlessCheck build` BUILD SUCCESSFUL after the patches; SolveLandscapeLayoutTest 16/0 failures, FreeCubeScreenTest 42/0. Matrix rows are each covered by SolveLandscapeLayoutTest. Emulators GalaxyS24FE_API36 (landscape 1.0 and 2.0, light and dark, portrait) and GalaxyTabS7FE_API34 (both orientations, 1.0 and 2.0); S24 FE portrait and tablet 1.0 screenshots are pixel-identical to the baseline.

**Residual risks:** No physical Galaxy S24 FE or Lenovo TB128XU check; emulators stand in (the S24 FE emulator used gesture navigation, the phone's screenshots show three-button navigation). No real TalkBack pass. At 200% font in landscape the Move keys need a scroll of the side pane, and a long-press key name shrinks the canvas to about 108 dp until the next Move.

**Pruned 2026-12-05 (GitHub issue 558, branch fix/558-large-font-and-small-windows):** the narrow-window deferral is narrowed to widths under 440 dp.
