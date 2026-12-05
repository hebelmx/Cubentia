---
title: 'GH #557: Quick Check and Solve playback, dropped checks and out-of-step visuals'
type: 'bugfix'
created: '2026-12-05'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: 'a18fe870161c30d5fd06c657bfe5230d566c2eaf'
context: ['{project-root}/AGENTS.md']
warnings: ['multiple-goals']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** GitHub #557 lists eight open items: Quick Check requests dropped or misreported around a Solution style change, and playback visuals that run ahead of the cube.

**Approach:** Verify each item in code and fix it with a failing-first test. Where an item needs a product decision, take the smallest behaviour consistent with DESIGN.md and EXPERIENCE.md and record it, or leave it with the reason.

## Boundaries & Constraints

**Always:** Session changes only through `reduce()`. Record behaviour changes in EXPERIENCE.md dated 2026-12-05. Launching agent's instruction: run without a human checkpoint; all eight items stay in one change.

**Never:** Touch `app/src/camera/continuous`, `app/src/camera/debug`, FaceLatticeFitter or sprint-status.yaml. No layout change that alters the camera preview shape. No new strings.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Build ends while a capture is pending | style build done, `pendingQuickCheck` set | chip stays building; playback restarts only after the capture is answered or cancelled; the result is kept | a session move that changes the cube still cancels the build |
| Restyle meets a pending Learner capture | `restyle` start, same physical cube | capture dropped, `msg.quick-check.stale` retry shown | app-started capture drops silently |
| Playback Quick Check while pending | `pendingQuickCheck` set | Quick Check icon and *Scan all 6 faces* disabled | N/A |
| Ignored *Done* after mismatch | host does not apply the confirm | after-mismatch highlight stays | cleared once a confirm is applied |
| Queued Snap with items waiting | Animate, Snap, Animate | no frame pairs the snapped cube with the earlier turn | N/A |
| Show me step card with queued turns | transport ahead of the cube | card step and Notice follow the presented frame | N/A |

</frozen-after-approval>

## Code Map

- `app/src/main/kotlin/dev/cubentia/app/ui/solve/SolutionStyles.kt` -- build lifecycle (`start`, `finish`)
- `app/src/main/kotlin/dev/cubentia/app/ui/shell/ShellSolvePlayback.kt` -- wires `choose` to the host
- `core/application/src/main/kotlin/dev/cubentia/application/session/Reduce.kt` `startPlayback` -- restyle branch; `TRANSITIONS.md` describes it
- `app/src/main/kotlin/dev/cubentia/app/ui/solve/SolutionPlayback.kt` -- Quick Check controls, `confirmStep`, `updateSession`
- `app/src/main/kotlin/dev/cubentia/app/render/gl/PresentationQueue.kt`, `render/Cube3DRenderer.kt` `publish()` -- presented turn
- `app/src/main/kotlin/dev/cubentia/app/ui/lesson/LessonScreen.kt` `stepCard`, `DemonstrationPlayer.kt` -- Show me card

## Tasks & Acceptance

**Execution:**
- [x] `SolutionStyles.kt`, `ShellSolvePlayback.kt` -- wait for the pending capture before a built style loads
- [x] `Reduce.kt`, `TRANSITIONS.md` -- retry message when a restyle drops a Learner capture
- [x] `SolutionPlayback.kt` -- disable controls while pending; clear the mismatch highlight only on an applied *Done*
- [x] `PresentationQueue.kt`, `Cube3DRenderer.kt` -- no stale turn after a Snap
- [x] `DemonstrationPlayer.kt`, `LessonScreen.kt` -- Show me card follows the presented frame
- [x] `EXPERIENCE.md` -- dated notes, including the decision to keep Solution Playback's arrow on the transport

**Acceptance Criteria:**
- Given each matrix row, when its test runs, then it passes and (where practical) failed before the fix.

## Implementation Notes

Left unchanged by decision:
- Partial after Unknown (`issue-508-deferred-partial-after-unknown-restores-actions`): EXPERIENCE.md records the PO decision 2026-12-03 that a later known result ends the hiding and the actions show if the session is still in mismatch with a full observation. Changing it needs a new PO decision.
- Solution Playback 3D arrow and Move label stay on the transport (spec 12-14).

Choices made while implementing (no owner decision; the owner may overturn them):
- A built style waits for the pending capture instead of the Quick Check cancelling the build.
- A restyle that still meets a Learner capture reuses `msg.quick-check.stale` ("Your cube changed while scanning — scan again?"), although only the Solution changed; no new string.
- The *Show me* step card follows the presented turn; *Back* off a step's end still hides its Notice at once.
- The applied *Done* is read from the session (a confirmed Move was added on the real cube), not tracked at dispatch.

Pruned 2026-12-05 from source specs (fixed by this change): spec-gh-503 (playback controls tappable; Quick Check during a style build), spec-gh-501 (playback mismatch flag), spec-gh-cube3d-renderer-split (queued Snap; Show me step card). The restyle-drop item had no frontmatter deferral in spec-gh-508.

## Spec Change Log

## Review Triage Log

| Finding | Verdict | Evidence / route |
|---|---|---|
| Blind, edge: *Done* and *Back* close together lose the highlight clear | low | real with the first dispatch-time marker; patched: the session's confirmed Moves are read instead |
| Edge, blind: two Snaps or a leading Snap give no turn | low | real in `turnBetweenItems`; patched, with a queue test |
| Blind: waiting turn shown before it starts | false | the drawn facelets are the ones that turn starts from, which is what `PresentedFrame` pairs; one frame |
| Edge, blind: *Back* hides the Notice while the cube still turns | low | real wording gap; EXPERIENCE.md corrected, behaviour kept as before |
| Gap: Notice timing for a multi-Move step untested | low | patched: LessonScreenTest case on `oneLongStepLesson` |
| Blind: wait tests could pass before the wait | low | patched in the ViewModel tests, which now await entry |
| Blind: *Shortest*, cached style and *Use my cube* do not wait | low | rejected: the camera screen covers them; a restyle that still meets a capture shows the retry line. *Use my cube* is outside the Quick Check controls |
| Blind: a capture never answered leaves the build and controls waiting | low | rejected: a failed launch rethrows; tapping another chip cancels the build; the Lesson icon already behaves so |
| Blind: retry wording says the cube changed | low | rejected: existing string reused, recorded above |
| Blind: a tap during the wait loses the built segments before caching | low | rejected: chips are covered by the camera; the cost is one rebuild |
| Blind: more paths untested (cancel release, mode switch while waiting) | low | rejected: same code path as the tested release and cancel |
| Blind: `captureSettled` position and default | low | rejected: one production caller, wired and covered by AppShellSolveTest |
| Blind: decision record incomplete | low | patched: playback note moved to the Solution Playback row; this spec is committed |

## Verification

**Commands:**
- `flock /tmp/cubentia-build.lock ./gradlew --no-daemon spotlessCheck build :app:compileDebugAndroidTestKotlin` -- expected: BUILD SUCCESSFUL
