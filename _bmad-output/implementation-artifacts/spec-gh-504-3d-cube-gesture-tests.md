---
title: 'GH-504: 3D cube, drag gesture and invalid-outline tests and polish'
type: 'bugfix'
created: '2026-12-02'
status: 'done'
baseline_revision: '899a8ef0791b9610f75eea6e7f0c2476db600e1c'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: ['multiple-goals', 'oversized']
deferred:
  - summary: >-
      The PR CI job ghost-outline-pixels, which runs the GL ghost-outline pixel test on an emulator, has not run on GitHub yet.
    evidence: |-
      GH #559 added the job and its CiWorkflowTest guard; the test passed earlier on a local API 34 SwiftShader emulator (docs/evidence/gh-504). The first pull-request run settles it.
    location: >-
      .github/workflows/ci.yml
    severity: medium (unverified)
---

<intent-contract>

## Intent

**Problem:** GitHub issue #504 collects five leftovers from Story 12.18 pass 2b: missing tests for Lesson emphasis together with the drag ghost, for the pixels of the drag-ghost outline, for the pixels of the invalid-piece outline and for the stage frame badge overlap; and one bug, where a frozen two-finger drag that receives a pointer event with no pointer data applies the Move instead of cancelling.

**Approach:** Fix the gesture bug so such an event cancels, and add the four missing tests plus a regression test for the fix: JVM tests where they can prove the point, one instrumented GL pixel test run on an emulator.

## Boundaries & Constraints

**Done when:** every item is proven: (1) `epic-12-deferred-12.16-emphasis-or-ghost-test`; (2) `epic-12-deferred-12.16-frozen-two-finger-empty-event`; (3) `epic-12-deferred-12.16-gl-preview-outline-pixels`; (4) `epic-3-deferred-3-5-outline-ring-pixel-check`; (5) `issue-139-deferred-overlap-test-stage-frame-badge`. Do exactly this and nothing more.

**Always:** Normal drags, two-finger twists and parallel drags commit exactly as today when the pair lifts. Pixel tests read real drawn pixels, not semantics flags, and must fail if the outline is not drawn. Emulator only (`emulator-5580`, set `ANDROID_SERIAL` on every device command); physical devices are attached to adb and must never be touched. Emulator evidence goes to `docs/evidence/gh-504/` with a short README that says the emulator GPU stands in for a device GPU.

**Never:** No change to drawn colors, outline widths, shaders, layout or Learner text unless a new test exposes a real defect in an item above. No camera or scan changes. No new dependency or module. Do not edit planning artifacts, `sprint-status.yaml`, `_bmad/` or `.claude/skills/`; never delete tracked files; never run `./gradlew --stop`.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Empty event while frozen | Two-finger drag previewing a Move, one finger lifted, then a pointer event with no changes | No Move committed, no haptic tick, ghost cleared | Gesture treated as cancelled |
| Event without the pair while frozen | Same, then an event holding neither of the pair's pointers | Same cancel | Gesture treated as cancelled |
| Normal frozen finish | Same, then the second finger lifts | The previewed Move is committed once | No error expected |
| Emphasis and ghost | Lesson emphasis with dimmed and highlighted pieces, pulse > 0, plus an active ghost layer | Dim/highlight/pulse unchanged; preview flag added on exactly the ghost layer; a previewed, not highlighted sticker never pulses | No error expected |
| GL ghost outline | Front-face ghost with a pulse value set, no highlight | Outline pixels are sticker-highlight, inner stroke cubie-body, sticker center equals the plain render | No error expected |
| Invalid-piece outline | Review net with some invalid stickers | Their ring pixels are sticker-highlight with the dark inner stroke; valid stickers show only their fill there | No error expected |

</intent-contract>

## Code Map

Paths are under `app/src/`.

- `main/kotlin/dev/cubentia/app/render/CubeGestureHost.kt` -- `cubeGestureInput`, the `awaitEachGesture` loop. `if (primary == null && !frozen) break` guards only the unfrozen case; when `frozen`, an event with neither pointer reaches `if (primary?.pressed != true && second?.pressed != true) completed = true` and commits. Fix: an event holding neither `primary` nor `second` breaks with `completed` false (finally block already clears announcement and ghost). A frozen event holding only one of the two pointers is normal and must keep working.
- `main/kotlin/dev/cubentia/app/render/gl/CubeMesh.kt` -- `stickerDraws` / `emphasisFlags`: bits 1 dim, 2 highlight, 4 preview (`model.ghostLayer` while `ghostHighlighted`); centers keep only bit 4; `pulsing` needs bit 2. Read-only expected.
- `test/kotlin/dev/cubentia/app/render/gl/CubeMeshTest.kt` -- add the emphasis + ghost case (`CubieModel.setGhost(move, degrees)`, `ghostLayer`; `NetEmphasis(lit, highlighted, pulse)`; `Piece.at(facelets, i)`; see `test/.../render/Cube3DEmphasisTest.kt`). The highlighted set must have pieces both inside and outside the ghost layer, and so must the dimmed set.
- `test/kotlin/dev/cubentia/app/ui/freecube/FreeCubeScreenTest.kt` -- `parallel pair previews wide R and freezes until its last lift` (about line 1110) is the real-input frozen-pair recipe (`gesturePoints`). Compose test input cannot send an empty event. Suggested harness for a new test file in `test/.../render/`: wrap the element returned by `cubeGestureInput` (`(it as ModifierNodeElement<Modifier.Node>).create()`) in a test `DelegatingNode` + `PointerInputModifierNode` that forwards real events and keeps the delegate, then call its `onPointerEvent(PointerEvent(emptyList()), PointerEventPass.Main, bounds)` on the UI thread (and the other passes as needed). A different harness is fine if it drives the production gesture loop. The test must fail without the fix.
- `main/res/raw/cube_fragment.glsl` -- sticker with `max(uHighlight, uPreview) > 0.5`: pulse mix uses only `uHighlight`; edge distance < 3 dp is (167,151,255), < 4 dp is (18,20,23). Read-only.
- `main/kotlin/dev/cubentia/app/render/gl/CubeGlRenderer.kt` -- `onSurfaceCreated/onSurfaceChanged/onDrawFrame` work on any current GLES3 context; `eye`, `fovDegrees`, `snapshot`. `GlSnapshot(models, vertices, counts, meshVersion, emphasisFlags, pulse, pxPerDp)`.
- `main/kotlin/dev/cubentia/app/render/Cube3DRenderer.kt` -- `beginDrag`, `showPreview(DragPreview.Active, ...)`, internal `glSnapshot`, `Content` with `emphasis`; `GlyphAtlas.create(context)`, `R.raw.cube_vertex` / `cube_fragment`.
- `androidTest/kotlin/dev/cubentia/app/render/` -- new instrumented test (see `Cube3DRenderSyncTest.kt` for setup). Suggested: obtain the snapshot from the production drag path, draw it with a `CubeGlRenderer` on an EGL14 pbuffer, `glReadPixels`; use `dev.cubentia.domain.input.ViewPose.project` with a straight front eye to find sample pixels (note GL rows are bottom-up). Compare ghost render, plain render, and a highlight+pulse control that does tint the center. Log `GL_RENDERER`.
- `main/kotlin/dev/cubentia/app/ui/editor/StickerReviewNet.kt` -- invalid stickers: `drawRing(tokens.stickerHighlight, inset)` = 3 dp solid ring plus 1 dp `cubie-body` inner stroke. The issue calls it "red"; the shipped outline is `sticker-highlight` by the cube-highlight rule (never red), so the test asserts the shipped color.
- `test/kotlin/dev/cubentia/app/render/ViewRotatedScreenshotTest.kt` -- precedent for Robolectric `@GraphicsMode(NATIVE)` `captureToImage().toPixelMap()`. `test/.../ui/editor/StickerReviewNetBodyTest.kt` -- net setup. Put the new pixel test in `test/.../ui/editor/`.
- `test/kotlin/dev/cubentia/app/ui/lesson/LessonScreenTest.kt` -- `assertCubeDoesNotOverlapControls` (about line 1060) filter omits `stage:frame`; add it and assert the badge node is really among the checked controls. If it truly overlaps the cube, that is a defect to report, not to hide.

## Tasks & Acceptance

**Execution:**
- `render/CubeGestureHost.kt` -- cancel on a frozen event with neither pointer -- bug fix.
- new gesture test under `test/.../render/` -- empty event, event without the pair, normal frozen finish -- regression proof.
- `test/.../render/gl/CubeMeshTest.kt` -- emphasis + ghost case -- item 1.
- new instrumented test under `androidTest/.../render/` -- GL ghost outline pixels -- item 3.
- new pixel test under `test/.../ui/editor/` -- invalid-piece ring pixels, light and dark -- item 4.
- `test/.../ui/lesson/LessonScreenTest.kt` -- include `stage:frame` in the overlap check -- item 5.
- `docs/evidence/gh-504/` -- emulator test output and a short README -- item 3 evidence.

**Acceptance Criteria:**
- Given the gesture fix removed, when the new gesture test runs, then it fails.
- Given `uPreview` forced to 0, when the instrumented GL test runs on the emulator, then it fails.
- Given the invalid-piece ring not drawn, when the new editor pixel test runs, then it fails.
- Given the Lesson stage with the frame badge, when the overlap check runs, then the badge is checked and does not overlap the cube.

## Spec Change Log

## Review Triage Log

### 2026-12-02 — Review pass
- verdicts: 24 findings — high 0, medium 2, low 17, false 5, maybe-false 0
- findings:
  - `[low]` `[patch]` Blind: the GL test cannot detect the outline leaking onto cubies outside the ghost layer — Real: every visible sticker was in the F layer. Added an R-ghost render asserting outline inside and plain fill outside; forcing all cubies outlined made it fail.
  - `[low]` `[reject]` Blind: no shader pixels for preview combined with Lesson emphasis — Real but not asked: item 3 is the outline without pulse tint and item 1 is the CubeMesh combination; extra frames add test code for an unreported defect.
  - `[false]` `[reject]` Blind: the GL test may fail on the API 34 release-gate emulator or at low density — The updated test passes on API 34 with SwiftShader at density 160 (pxPerDp 1.0); evidence in docs/evidence/gh-504/.
  - `[low]` `[patch]` Blind: two fails-without-the-fix controls had no recorded proof — Reran both with temporary breakage and saved the failing JUnit XML.
  - `[low]` `[patch]` Blind: GL evidence could not be reproduced from its README — README now gives start command, GPU mode, collection commands, the temporary edits and time zones.
  - `[low]` `[reject]` Blind: the red-to-sticker-highlight change is recorded only in the Code Map — The fix would edit this spec or the issue text; the shipped color follows the never-red cube rule and is reported to the caller.
  - `[low]` `[reject]` Blind: invalid-ring pixel test skips the clickable, selected, glyph and problem-tag variants — The ring is drawn by the same drawWithContent path; the item asks for the ring pixels and more variants add test code.
  - `[false]` `[reject]` Blind: a frozen event carrying only the lifted pointer would commit — Compose lists a pointer that is already up in no later event; at its lift event both pair pointers are present, so the described event does not occur after freezing.
  - `[low]` `[reject]` Blind: recovery after the new cancel is untested — awaitEachGesture restarts on a new down and the tests lift the survivor after the cancel; a further drag case guards no shown defect.
  - `[low]` `[reject]` Blind: stage:frame overlap check covers only the compact Virtual badge — The item is to add the badge to the existing overlap check; other layouts are outside the intent.
  - `[low]` `[reject]` Blind: EGL setup leaks if a check fails inside Pbuffer init — Test process only, on an already failing run; the fix adds cleanup branches.
  - `[false]` `[reject]` Edge: frozen event holding only the unpressed lifted pointer commits — Same as the blind partial-event row: Compose does not repeat a lifted pointer in later events.
  - `[false]` `[reject]` Edge: additionalTestOutputDir may not exist and fail the save — Gradle supplies and creates the directory; both the API 36 and API 34 runs wrote through it and passed, and the release script uses the same Gradle task.
  - `[low]` `[reject]` Edge: EGL context leak when surface creation fails — Test process only, on an already failing run; the fix adds cleanup branches.
  - `[medium]` `[defer]` Verification gap: the GL outline test is not executed by PR CI, only by the release instrumentation gate — Pre-existing arrangement: ci.yml only compiles androidTest.
  - `[false]` `[reject]` Verification gap (other): pbuffer test unverified on the API 34 release-gate emulator — Settled by the local API 34 SwiftShader run, which passes.
  - `[low]` `[reject]` Intent: emphasis plus ghost is proven at CubeMesh level, not through pixels — The original action item names a CubeMesh test.
  - `[low]` `[reject]` Intent: the empty event is injected synthetically — Compose test input cannot send it; the production gesture node is driven.
  - `[low]` `[reject]` Intent: on-device is met by an emulator, off screen, with the ghost at 0 degrees — The requester mandated emulator only; the README says it stands in for a device GPU.
  - `[medium]` `[defer]` Intent: CI only compiles the instrumented test — Same root cause as the verification-gap defer row.
  - `[low]` `[reject]` Intent: the issue says red, the test asserts sticker-highlight — Shipped color by design; reported to the caller.
  - `[low]` `[reject]` Intent: invalid-ring test uses a non-editable net — Same drawing path as the editable net.
  - `[low]` `[reject]` Intent: badge checked in one compact-cube test only — The item names that existing overlap check.
  - `[low]` `[patch]` Intent: no recorded fail runs for the gesture and ring controls — Saved the failing JUnit XML (same fix as the blind row).

## Verification

Env: `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`.

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL.
- `ANDROID_SERIAL=emulator-5580 ./gradlew --no-daemon :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=<new GL test class>` -- expected: passes on headless `GalaxyS24FE_API36` started with `emulator -avd GalaxyS24FE_API36 -no-window -no-audio -no-snapshot-save -port 5580`; shut it down afterwards.

## Auto Run Result

Status: done

**Summary:** Fixed the frozen two-finger drag bug (a pointer event holding neither finger of the pair now cancels instead of applying the Move) and added the four missing tests plus a regression test for the fix.

**Files changed:**
- `app/src/main/kotlin/dev/cubentia/app/render/CubeGestureHost.kt` -- cancel on an event with neither pair pointer.
- `app/src/test/kotlin/dev/cubentia/app/render/CubeGestureFrozenPairTest.kt` -- empty event, stranger-only event, normal finish in both lift orders.
- `app/src/test/kotlin/dev/cubentia/app/render/gl/CubeMeshTest.kt` -- Lesson emphasis together with the drag ghost.
- `app/src/androidTest/kotlin/dev/cubentia/app/render/CubeGhostOutlinePixelTest.kt` -- GL pixels of the ghost outline, no pulse tint, none outside the ghost layer.
- `app/src/test/kotlin/dev/cubentia/app/ui/editor/StickerReviewNetOutlinePixelTest.kt` -- drawn invalid-piece ring, light and dark.
- `app/src/test/kotlin/dev/cubentia/app/ui/lesson/LessonScreenTest.kt` -- overlap check includes `stage:frame`.
- `docs/evidence/gh-504/` -- emulator results, renders and negative controls.

**Review:** patched 3 low entries (R-ghost render; saved JVM negative controls, two rows; reproducible evidence README); patched high 0, medium 0, low 3. Deferred 1 (medium): the GL test is not run by pull-request CI. All rejected findings and their reasons are in the Review Triage Log.

**Follow-up review recommended:** false.

**Verification:** `./gradlew --no-daemon spotlessCheck build` succeeded after the final patches. The GL test passed on headless `GalaxyS24FE_API36` (host GPU) and on `GalaxyTabS7FE_API34` (SwiftShader, density 160). Saved negative controls fail with `uPreview` forced to 0, with the gesture fix removed and with the invalid ring not drawn. Emulators were shut down; no physical device was targeted.

**Residual risks:** The emulator GPU stands in for a device GPU. The issue calls the invalid-piece outline "red"; the shipped outline is `sticker-highlight` (violet) by the never-red cube rule, and the test asserts that color. The gesture test injects events into the production pointer node, so a Compose upgrade that changes it may require updating the test.

**Rewritten 2026-12-05 (deferred entries):**

- "Pull-request CI only compiles the new GL ghost-outline pixel test...": the missing PR run is added by GH #559 (the commit that adds this line); rewritten above to what remains, its first GitHub run.
