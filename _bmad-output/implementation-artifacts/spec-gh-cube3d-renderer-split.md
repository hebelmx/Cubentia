---
title: 'Split Cube3DRenderer: arrow overlay component and one presented-frame source'
type: 'refactor'
created: '2026-12-03'
status: 'done'
baseline_revision: '8d9f6b929167469a09ec6b7339512ba900fb660b'
review_loop_iteration: 0
followup_review_recommended: false
context: ['{project-root}/AGENTS.md']
warnings: []
deferred:
  - summary: >-
      A queued Snap applied while more items wait keeps the previous turn in the presented frame for one frame.
    evidence: |-
      Cube3DRenderer publish() retains the earlier turn whenever the queue is busy with nothing animating, so that frame pairs the old arrow and Move label with the snapped facelets. The retention expression is unchanged from before this refactor.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/render/Cube3DRenderer.kt publish()
    severity: low
  - summary: >-
      The Show me step card still takes its step from the transport position, so with turns queued it can describe a later step than the cube.
    evidence: |-
      LessonScreen's step card derives its step index from player.position. It is not one of the four readers the criterion names (arrow, emphasis, Move label, summary) and its source is unchanged.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/lesson/LessonScreen.kt stepCard
    severity: low
  - summary: >-
      Solution Playback's 3D arrow and Move label read the transport (or the physical step), not the presented frame.
    evidence: |-
      SolutionPlaybackState.currentMove is playback.currentMove. The two agree with each other, the stage has no emphasis and no generated summary, and spec 12-14 recorded the choice. Moving it would change behaviour during Step Back and queued steps.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/solve/SolutionPlayback.kt currentMove
    severity: low
---

<intent-contract>

## Intent

**Problem:** Cube3DRenderer.kt (1012 lines) still holds the arrow overlay, and the cube stage's consumers read different sources: the Show me summary reads the transport position and the Learner summary reads `session.virtual` or a demonstration's submitted state, while the cube, Read faces and Solved read the renderer's presented frame (Refs #506, item `epic-5-retro-item-19-split-cube3drenderer-kt-551-lines-gestur`).

**Approach:** Keep the gesture host in its own file (already `CubeGestureHost.kt`), move the arrow overlay into its own component, and publish one `PresentedFrame` (drawn facelets plus presented turn) from the renderer that the arrow, emphasis, Move label and summary read. Criterion: "Cube3DRenderer.kt is split: gesture host and arrow overlay in their own components; one presented-frame source for arrow, emphasis, Move label and summary. Pure refactor: no behaviour or layout change."

## Boundaries & Constraints

**Always:** No layout, string, test-tag or semantics-key change. Existing tests pass unmodified except imports and qualifier changes forced by moves. The only permitted observable difference is the one the one-source rule requires: while a turn is presenting, the cube's summary describes the drawn cube. Draw-phase state reads (finger, orbit, FOV) stay in the draw phase. A `CubeState` is reached only through `CubeValidator`.

**Never:** No changes to gesture behaviour, presentation queue, session events, `:core:*`, or Solution Playback's arrow/Move label source (spec 12-14 ties both to the transport). No new modules. No device or emulator use.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Show me, rapid advance | transport at end, renderer still turning Move i | arrow and Move label show Move i, emphasis is Move i's step, summary describes the drawn cube | No error expected |
| Learner Move turning | Move committed, turn not finished | summary equals the drawn (pre-turn) cube; after the turn, the committed cube | No error expected |
| Lesson demonstration | hint rung 3 playing | arrow is the Move being turned (else the demonstrated Move), summary describes the drawn cube | falls back to the session cube if the facelets are not a legal cube |
| Idle | queue drained | identical to previous behaviour | No error expected |

</intent-contract>

## Code Map

All app paths under `app/src/main/kotlin/dev/cubentia/app/`.

- `render/Cube3DRenderer.kt` -- `drawn` and `presented` are two states published in `publish()`, `snapNow`, `beginDrag`; `presentedMove`, `presentedRevision`, `oldestLiveRevision`, `renderedFacelets()` read them. Arrow overlay: `arrowProgress` animation and the `if (overlayMove != null)` Canvas in `Content`; geometry in the companion (`arrowLabelTopLeft` .. `curvature`, `ARROW_*`, `GHOST_ARROW_ALPHA`, `ArrowColors`); top-level `drawMoveArrow`.
- `render/CubeGestureHost.kt` -- gesture host, already its own component; no change.
- `ui/lesson/DemonstrationPlayer.kt` -- `DemonstrationPlayerState`: `emphasis`, `currentMove`, `arrow` already read the renderer; add the shown cube.
- `ui/lesson/LessonScreen.kt` -- SHOW_ME `summary` uses `player.position`; Learner stage `summary` uses `playingState ?: session.virtual`, `arrow` uses `playingMove`; `demonstrateOnNet` `onShown` exists only to feed `playingState`.
- `ui/lesson/HintLine.kt` -- `climbHintLadder`, `demonstrateStep` pass `onShown` through.
- Tests referencing moved arrow members: `app/src/test/kotlin/dev/cubentia/app/render/Cube3DRendererTest.kt`, `MoveArrowDrawScreenshotTest.kt`.
- `app/src/test/kotlin/dev/cubentia/app/ui/lesson/LessonScreenTest.kt` -- Show me and rung-3 summary tests and helpers (`open`, `switchTo`, `drawnColors`, `tapHint`).

## Tasks & Acceptance

**Execution:**
- `render/MoveArrowOverlay.kt` -- new: `MoveArrowGeometry` object (geometry, constants, colors), `drawMoveArrow`, arrow-in progress and the overlay composable -- arrow overlay as its own component.
- `render/PresentedFrame.kt` -- new: drawn facelets, presented turn, and the drawn `CubeState` -- the one source.
- `render/Cube3DRenderer.kt` -- publish a single `presentedFrame` state; derive existing accessors from it; call the overlay.
- `ui/lesson/DemonstrationPlayer.kt` -- `shownState` from the presented frame.
- `ui/lesson/LessonScreen.kt`, `ui/lesson/HintLine.kt` -- summaries read the presented frame; demonstration arrow prefers the presented Move; remove `playingState`/`onShown`.
- Moved-member tests -- qualifier changes only.
- `LessonScreenTest.kt` -- add tests for the matrix: Show me mid-turn arrow, emphasis, Move label and summary from one frame; Learner and demonstration summary equals the drawn cube mid-turn.

**Acceptance Criteria:**
- Given the source tree, when inspected, then gesture host and arrow overlay live in their own files and `Cube3DRenderer.kt` contains no arrow drawing or geometry.
- Given Show me with several turns queued, when any frame is sampled, then the cube's arrow, its emphasis, the transport Move label and the cube's summary agree with one presented frame.
- Given the existing test suite, when run, then it passes with only import/qualifier edits.

## Spec Change Log

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 27 findings — high 0, medium 2, low 25, false 0, maybe-false 0
- findings:
  - `[low]` `[reject]` Blind: a demonstration starting mid Learner turn shows that turn's arrow — this is the one-source rule (the arrow names the turn on screen) and lasts at most that turn; telling demonstration items apart needs new per-item tagging. Now pinned by a test.
  - `[medium]` `[patch]` Blind: the demonstration arrow was not really tested — the demonstration test now asserts the ordered (drawn state, arrow) sequence and a new test starts a demonstration mid-turn; it fails with plain `playingMove`.
  - `[low]` `[patch]` Blind: duplicate `ARROW_IN_MILLIS` — deleted from the `Cube3DRenderer` companion.
  - `[low]` `[patch]` Blind: `snapNow` published the abandoned turn when not composed — publishes a null turn; test added.
  - `[low]` `[patch]` Blind: `PresentedFrame` KDoc overclaimed (emphasis, Learner hint) — narrowed. The one-frame GL emphasis flag lag at a step boundary predates this change.
  - `[low]` `[defer]` Blind: Show me step card follows the transport — see `deferred`.
  - `[low]` `[patch]` Blind: not-a-legal-cube fallbacks untested — `PresentedFrameTest` added; renderer facelets come from committed Cube States, so the Lesson fallback is not reachable in use.
  - `[low]` `[reject]` Blind: no new tests for reduce motion, Step Back, scrub, rotations, cancel — all read the same single frame, existing arrow tests cover those paths; more tests are not worth their size.
  - `[low]` `[reject]` Blind: extra recomposition and validation — a few validations of 54 stickers per turn; deriving it keyed on facelets adds machinery for no observed cost.
  - `[low]` `[reject]` Blind: sprint-status still says item 19 is deferred to #506 — the tracking record changes when the work merges, which the orchestrator owns.
  - `[low]` `[reject]` Blind: fully qualified names in test helpers — cosmetic and common in that file.
  - `[low]` `[reject]` Edge: demonstration arrow shows a leftover Learner Move — same as the first Blind row.
  - `[low]` `[defer]` Edge: queued Snap keeps the old turn for one frame — see `deferred`.
  - `[low]` `[patch]` Edge: `snapNow` while not composed — fixed as above.
  - `[low]` `[patch]` Edge: dead duplicate constant — fixed as above.
  - `[low]` `[reject]` Edge claim: "pure refactor" while summary timing and demonstration arrow change — both follow from the required one source and are reported below.
  - `[low]` `[reject]` Edge claim: Learner emphasis and hint arrow still derive from session — guidance for the next step, not a description of the presented turn (Design Notes); changing it would alter guidance behaviour.
  - `[medium]` `[patch]` Verification gap: demonstration arrow preference unpinned — fixed with the tests above.
  - `[low]` `[patch]` Verification gap: overlay wiring had no rendered check — `Cube3DRendererArrowCaptureTest` added.
  - `[low]` `[patch]` Verification gap, other: duplicate constant — fixed as above.
  - `[low]` `[reject]` Intent: spoken summary changes mid-turn — required by "make it so".
  - `[low]` `[reject]` Intent: the demonstration arrow is a second observable change beside the Always clause — the matrix requires it; the only remedy is a spec edit.
  - `[low]` `[reject]` Intent: Learner summary lags while the renderer is behind the session — it describes the drawn cube, as Read faces does, and the net snaps within two frames.
  - `[low]` `[patch]` Intent: readers not purely frame-based (idle fallback, gap, `snapNow`) — `snapNow` and KDoc fixed; idle fallback to the transport is by design.
  - `[low]` `[patch]` Intent: proof surface thin on dimming and demonstration arrow — Show me test also asserts dimmed stickers; demonstration tests assert the arrow.
  - `[low]` `[defer]` Intent: Solution Playback left on the transport — see `deferred`.
  - `[low]` `[reject]` Intent: tracking record unchanged — as the Blind tracking row.

## Design Notes

The Learner stage has no Move label; its hint arrow and its emphasis are guidance computed from the session step, not descriptions of a turn, so they keep that source. Only a running demonstration's arrow and the summaries read the frame.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL
- `./gradlew --no-daemon -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest` -- expected: BUILD SUCCESSFUL

## Auto Run Result

Status: done

**Summary:** The Move arrow overlay is its own component (`MoveArrowOverlay.kt`); the gesture host was already `CubeGestureHost.kt`. The renderer publishes one `PresentedFrame`. The Show me and Learner summaries, which read the transport position and the session or demonstration state, now describe the drawn cube.

**Files changed:**
- `render/MoveArrowOverlay.kt` (new) -- arrow geometry, drawing, draw-in progress and overlay.
- `render/PresentedFrame.kt` (new) -- drawn facelets, presented turn, drawn Cube State.
- `render/Cube3DRenderer.kt` -- single frame state; arrow code moved out; `snapNow` publishes no turn.
- `ui/lesson/DemonstrationPlayer.kt` -- `shownState` from the frame.
- `ui/lesson/LessonScreen.kt`, `ui/lesson/HintLine.kt` -- summaries and demonstration arrow read the frame; `onShown` plumbing removed.
- Tests: `Cube3DRendererTest.kt`, `MoveArrowDrawScreenshotTest.kt` (qualifiers; one new `snapNow` test), `LessonScreenTest.kt` (four new tests), `Cube3DRendererArrowCaptureTest.kt` and `PresentedFrameTest.kt` (new).

**Review:** 27 findings. Patched entries: 1 medium (demonstration arrow tests), 5 low (duplicate constant, `snapNow`, KDoc, fallback tests, overlay capture test). Deferred: 3 low. Rejections and reasons are in the triage log.

**Follow-up review recommended:** false.

**Verification:** `./gradlew --no-daemon spotlessCheck build` BUILD SUCCESSFUL after the review patches; `./gradlew --no-daemon -Pcubentia.cornerR8=true :app:assembleCornerR8 :app:assembleCornerR8AndroidTest` BUILD SUCCESSFUL. No emulator or device used. An earlier first full build during implementation failed once in `:app:kspBenchmarkKotlin` (ExceptionInInitializerError) and did not recur.

**Observable differences (required by the one source):** while a turn is presenting, the cube's spoken summary describes the drawn cube; a demonstration that starts while an earlier turn is still presenting points its arrow at that turn first.

**Residual risks:** TalkBack timing and the arrow are verified on the JVM only. Two new Lesson tests wait in wall time for the session, which is reduced off the main thread.
