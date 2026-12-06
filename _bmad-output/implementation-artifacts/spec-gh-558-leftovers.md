---
title: 'GH #558 leftovers: outlines, Move name, tab labels and the missing Solve cube'
type: 'bugfix'
created: '2026-12-05'
status: 'done'
route: 'oneshot'
review_loop_iteration: 0
context: ['{project-root}/AGENTS.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** After PR #567, GitHub #558 keeps layout leftovers, and the 2026-12-05 emulator pass added that the Solve tab shows no cube at 320 dp and 200% font. The user asked to fix them in order of importance.

**Approach:** Fix the missing cube, the remaining faint control outlines, the cube shrinking under a long-pressed Move name and the broken "Library" tab label. Leave what needs a redesign or is a one-frame cosmetic.

</frozen-after-approval>

## Implementation Notes

- Closes the faint outline and "Library" label entries of `spec-gh-558-large-font-and-small-windows.md` (pruned from `deferred-work.md`) and its long-press caption clause.
- The camera preview shape is unchanged.
- Left: short landscape under 440 dp (small or no Solve cube); Quick Scan below 640x312 dp and the scrolling calibration panel; outlines averaging once after a resize between two analyses; TalkBack order at very narrow widths; emulator findings 3 to 5 (1 dp clip, small *Show me* cube, edge padding). Finding 2 is a debug-build-only switch.

## Verification

2026-12-05: `./gradlew --no-daemon spotlessCheck build :app:compileDebugAndroidTestKotlin` passed. The missing-cube test failed before the fix. Robolectric only: no emulator or device check of the floating name over the 3D view or of non-linear font scaling.

## Review Triage Log

Blind Hunter, 2026-12-05.

- Long-press test did not reproduce the bug: medium, patch (320 dp, 200%, native text).
- Floating name stays until the next Move and can cover part of the cube: low, patch for padding and centering only; clearing behaviour is unchanged.
- Header share leaves the stage under 280 dp, and very short windows still lose the cube: low, reject here; recorded as left.
- Low canvas bound in the new test; no scroll cue on the header; no large-type TalkBack order test: low, reject.
- Current Move chip less distinct: low, patch (2 dp). Current face tab: false, 2 dp accent against 1 dp.
- Partial outline pixel coverage: low, reject.
- Navigation rail label not covered: low, patch.
- Tab label floor of 8 sp could clip a longer word: low, reject; four fixed English labels.
- UX documents and records out of date: low, patch.
