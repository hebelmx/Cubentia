---
title: 'GH-558: Large font, small windows and wording fixes'
type: 'bugfix'
created: '2026-12-05'
status: 'done'
route: 'dispatch'
baseline_commit: 'a18fe870161c30d5fd06c657bfe5230d566c2eaf'
review_loop_iteration: 0
context: ['{project-root}/AGENTS.md']
deferred:
  - summary: >-
      Quick Scan below 640x312 dp still moves or cuts panel content, and the calibration panel offered from a review still scrolls.
    evidence: |-
      Temporary Robolectric cases at 600x300 dp (200% font) and 568x280 dp (100% font) failed; GuidedScanScreen.CalibrationViewfinder scrolls. Needs a panel redesign or a product decision.
    location: >-
      app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanScreen.kt
    severity: low
  - summary: >-
      Landscape windows under 440 dp wide can still draw a small Solve cube, and a long-press Move name still shrinks the cube canvas.
    evidence: |-
      FreeCubeScreen SIDE_BY_SIDE_MIN_WIDTH; the caption box under the canvas grows with its text.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/freecube/FreeCubeScreen.kt
    severity: low
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** GitHub issue #558 lists eleven layout, contrast and wording defects at large font sizes and unusual window sizes.

**Approach:** Verify each checkbox in the code, fix it with a test that fails without the fix where practical, and for items that need a product or UX decision, a device or a redesign take the smallest behaviour consistent with DESIGN.md/EXPERIENCE.md or leave it and say why.

## Boundaries & Constraints

**Always:** UX behaviour and wording changes are recorded in EXPERIENCE.md with the date 2026-12-05. Say whether the camera preview shape changes. Local commit only, `Refs #558`.

**Never:** Edit sprint-status.yaml. Touch `app/src/camera/continuous`, `app/src/camera/debug` or FaceLatticeFitter. Keep edits in files of the #498 session small and name them. Push, open a PR, comment on or close issues. Use physical devices or emulators.

</frozen-after-approval>

## Code Map

- `ui/lesson/LessonScreen.kt` -- compact stage height, StageColumn, CubeAndKeys.
- `ui/theme/SecondaryButton.kt`, `ui/freecube/MoveKeyBar.kt`, `ui/lesson/TeachingModeSwitcher.kt`, `ui/solve/SolvePlaybackScreen.kt`, `ui/library/LibraryScreen.kt` -- control outlines, secondary button look, Suggested badge.
- `ui/freecube/FreeCubeScreen.kt`, `ui/solve/SolveScreen.kt` -- two-pane threshold, header wrapping.
- `ui/shell/LearnScreen.kt`, `ui/components/` -- 320 dp headers.
- `ui/scan/ScanReviewScreen.kt` -- Selected line.
- `app/src/camera/.../ContinuousQuickScanFlow.kt` -- outlines after a resize.

## Tasks & Acceptance

**Execution:**
- [x] Compact Lesson stage grows for two Move key rows (issue-507 squeezed keys).
- [x] Control outlines `ink-secondary`; secondary button `ink-primary` text and md radius (issue-508).
- [x] Gap between wrapped Solve header buttons; threshold tests (issue-519 polish; long-press caption left).
- [x] Two panes from 440 dp (issue-519 narrow landscape; below 440 dp left).
- [x] Suggested badge wraps whole (issue-507 badge).
- [x] Scan review blank reads "Selected: ..." (issue-507 shapes).
- [x] First current frame after a resize does not average old outlines (issue-499 outlines).
- [x] 320 dp runs; fix the breaks they find except the tab label (issue-494).

Left: Quick Scan below 640x312 dp and the scrolling calibration panel (redesign; verified still true below 640x312), 2-look badge mixed state (no other badge defined), Placement chooser heading (no document defines it).

**Acceptance Criteria:**
- Given each fixed item, when its test runs without the fix, then it fails, and with the fix it passes.
- Given this change, when the full gate runs, then it passes.

## Implementation Notes

- Quick Scan below the supported size, temporary Robolectric cases (removed): at 600x300 dp, 200% font, *Reset* moves between cues; at 568x280 dp, 100% font, the *Review and Correct* text is cut off.
- The 320 dp "Library" tab label breaks inside the word; a fix changes the navigation bar's type, left.
- The camera preview shape is unchanged: camera edits are button corner shapes and outline state.
- Compact Lesson, Solve tab, Library and Learn layouts change; none is a camera pane.

## Spec Change Log

## Review Triage Log

### 2026-12-05 — Review pass
- [low] [patch] (blind, gap) The 208 dp stage pane floor was unreachable from 440 dp -- removed.
- [low] [patch] (blind, edge) The grown compact stage omitted the SeenStrip -- its height is added while shown.
- [low] [patch] (edge) A long-press caption could resize the stage -- the header is not re-measured while a caption shows.
- [low] [patch] (blind, edge) Mismatch corner buttons kept the small radius and filled Quick Scan *Reset* the pill -- both md.
- [low] [patch] (blind, edge) EXPERIENCE.md overstated the outline reset and the compact stage fallback -- reworded.
- [low] [patch] (gap, blind) No test for the locked chip, selected filter chip, md radius, Show me base height, number beside name, non-beta header gap -- added.
- [low] [patch] (blind) A "520 dp" test no longer sat on a threshold -- renamed.
- [low] [reject] (blind, edge) A resize that falls between two analyses, with no stale frame, still averages once -- the window is the gap between delivery and the next read; closing it needs preview generations through ScanFrame in files of the #498 session.
- [low] [reject] (blind) The compact stage can resize when the badge appears during a view drag -- the badge already reflowed the header and cube then; only large type grows the stage.
- [low] [reject] (blind) Set and blank *Selected:* lines still differ in word order -- the issue and its origin spec name the missing prefix.
- [low] [reject] (blind) UX documents state rules the PO has not confirmed -- the intent asks for dated notes; the memlog entry says confirmation is open.
- [low] [defer] (blind) Editor face tabs, palette swatches, move strip chips and the View rotated pill keep `hairline` -- not in the issue's list.
- [low] [defer] (blind) The 320 dp "Library" tab label breaks -- navigation bar type is a design change.

## Verification

**Commands:**
- `flock /tmp/cubentia-build.lock ./gradlew --no-daemon spotlessCheck build :app:compileDebugAndroidTestKotlin` -- expected: BUILD SUCCESSFUL.

## Auto Run Result

Status: done

**Verification:** `flock /tmp/cubentia-build.lock ./gradlew --no-daemon spotlessCheck build :app:compileDebugAndroidTestKotlin` BUILD SUCCESSFUL (a first run failed once in `:app:kspBenchmarkKotlin` with ExceptionInInitializerError; the rerun passed unchanged). The new tests of the first implementation were run against the previous main and camera sources and failed; tests added after review were not.

**Residual risks:** JVM and Robolectric only: no emulator or device check, no TalkBack pass. Robolectric uses linear font scaling.

## Product owner decision (2026-12-05)

Product owner, 2026-12-05: the mixed Faster last layer badge (`issue-503-deferred-2look-badge-mixed`) and the Placement chooser group heading (`issue-505-deferred-chooser-2look-heading`) are not planned. The Quick Scan small-window and calibration panel item stays open on #558.
