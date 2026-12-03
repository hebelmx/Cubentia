---
title: 'GH-502 Manual Cube Editor and Solve tab follow-ups'
type: 'bugfix'
created: '2026-12-02'
status: 'done'
baseline_revision: '0e15d6bd020015a5eeb55c3f8da926f01f9abed9'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: ['multiple-goals', 'oversized']
deferred:
  - summary: >-
      A sticker's update-cue check mark can stay half-faded on screen when the cue is replaced or its face is left during the fade.
    evidence: |-
      ReviewSticker's LaunchedEffect(cueSerial) is cancelled when the serial turns null and returns early without resetting checkAlpha or cueScale; stickers are composed by position, so a face switch reuses the slot. Behaviour predates GH #502. Read from the code, not observed on a device.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/editor/StickerReviewNet.kt (ReviewSticker cue effect)
    severity: medium
---

<intent-contract>

## Intent

**Problem:** GitHub #502 collects ten deferred items on the Manual Cube Editor and the Solve tab: a tab switch forgets the selected sticker, face tab and turned note; the compact update cue replays; the swatch offers TalkBack the lock action twice; a changed initial set keeps stale state; the turn search runs on the main thread; and paint-mode (compact, 200%), cue-ring colour and tab-dot colour tests are missing.

**Approach:** Fix each behaviour in the editor and the Solve flow, add the missing Robolectric tests (native-graphics pixel reads for the colours), and move only the quarter-turn search to a background dispatcher, then measure it on the Lenovo with adb.

## Boundaries & Constraints

**Always:** Keep the turn behaviour of #253/#352 (turns applied only after a paint; checkFace derived for any eligible entry; selection, set flags and update cue move with their face). Keep the *Lock this color* / *Stop painting* accessibility action required by EXPERIENCE.md "Sticker review net". The draft stays in memory only (never on disk). No new Learner text.

**Never:** Do exactly the ten items and nothing more: no copy, layout or token changes; no new modules; no change to ScanAssembler; the other CubeValidator calls stay where they are; paint-mode lock is not added to the tab-switch draft; planning artifacts are not edited.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Tab switch keeps cursor | sticker selected (or none, compact face tab chosen), leave Solve, return | same selection and shown face | none |
| Tab switch keeps note | a paint turned a face, leave, return | "We turned the ... face" note and the tab's "Turned to match" state | none |
| Compact cue | paint a face's last sticker (view moves on), return to that face | no cue plays | none |
| Initial set changes | parent changes only initialSet | editor state restarts on the new set | none |
| Search pending | paint needs the turn search, dispatcher not yet run | no turn, no problem lines, Accept disabled, nothing blocks the main thread | none |
| Search stale | another paint changes the stickers before the result | old result discarded | none |
| Leave while pending | tab switch or recreation before the result | restored editor runs the search and applies the turn | none |

</intent-contract>

## Code Map

- `app/src/main/kotlin/dev/cubentia/app/ui/editor/ManualCubeEditorState.kt` -- `fit` derivedStateOf (~l.101) calls `ScanAssembler.orient` synchronously; `paint`/`paintAt`/`applyFit`; `cueIndex`; `Saver` (append new fields at end).
- `app/src/main/kotlin/dev/cubentia/app/ui/editor/ManualCubeEditor.kt` -- `rememberSaveable(initial, fresh, seeded)` (~l.171) and `rememberPaintMode` keys; composable-local `cue` var; `onChange` call sites; `Swatch` `onLongClickLabel` + `CustomAccessibilityAction` (~l.600-640); `EditorFaceTab` dot (tag `editor:face:N:dot`).
- `app/src/main/kotlin/dev/cubentia/app/ui/editor/StickerReviewNet.kt` -- `StickerCue`, `playedCues` (l.237), cue dot (tag `sticker:N:cue`, ring ink). Read-only.
- `app/src/main/kotlin/dev/cubentia/app/ui/solve/SolveFlowViewModel.kt` -- `draft`/`draftSet`, `show`, `onEdit`, `leaveSolveTab`, `SolvePhase.Editing`.
- `app/src/main/kotlin/dev/cubentia/app/ui/solve/SolveScreen.kt` -- editor call (~l.138). Lesson, Placement and Recognize callers need no change.
- `app/src/test/kotlin/dev/cubentia/app/ui/editor/{ManualCubeEditorTest,ManualCubeEditorCompactTest,ManualCubeEditorStateTest}.kt`, `ui/a11y/StateAudit.kt`, `ui/solve/SolveFlowViewModelTest.kt` -- existing tests assume a synchronous turn; `ui/a11y/A11yAssertions.kt` `fontScale200`; `StickerReviewNetOutlinePixelTest.kt` is the native-graphics pixel precedent.
- `docs/evidence/release-device-session/README.md` 6.8 -- recorded Lenovo gfxinfo figures (debug build): turn-search paint 18-27% janky, p99 65-113 ms.

## Tasks & Acceptance

**Execution:**
- `ManualCubeEditorState.kt` -- replace the synchronous `fit` with a cached search result: `searchInput` (eligible, unsearched stickers), `suspend search(dispatcher)` running `orient` off-main and discarding stale results, a pending painted index (saved), state-owned update cue set when a paint settles, and an `EditorResume` (selection, face, turned, pending paint) read/restore -- items turn-search, solve-tab note, draft selection.
- `ManualCubeEditor.kt` -- run the search in a `LaunchedEffect` on `LocalTurnSearchDispatcher` (default `Dispatchers.Default`) and re-report `onChange` after a turn; `resume`/`onResume` parameters; drop a one-face cue whose face is not shown; add `initialSet` to the editor and paint-mode saveable keys; remove the swatch's `onLongClickLabel`.
- `SolveFlowViewModel.kt`, `SolveScreen.kt` -- keep `EditorResume` with the draft and reopen with it.
- Tests -- resume round trip (ViewModel and UI), compact no-replay, changed initialSet, off-main search with a held dispatcher (pending, stale, restored), swatch single action, compact paint mode, locked swatch with glyph at 200%, cue-ring pixels per colour, tab-dot pixels light and dark; existing tests run the search on an inline dispatcher.
- `docs/evidence/gh-502/` -- README, test output, Lenovo before/after frame timing.

**Acceptance Criteria:**
- Given the ten #502 items, when `./gradlew spotlessCheck build` runs, then each behaviour is asserted by a passing test.
- Given the Lenovo and a release-like build, when the paint that triggers the turn search is timed with `dumpsys gfxinfo` before and after, then the figures are recorded next to the 6.8 ones.

## Spec Change Log

## Review Triage Log

### 2026-12-02 — Review pass
- verdicts: 26 findings — high 0, medium 2, low 20, false 4, maybe-false 0
- findings:
  - `[low]` `[reject]` Blind: a palette tap during a pending search paints the unturned stickers — real only inside the search's short window right after the last sticker; queuing or blocking input adds branches.
  - `[low]` `[reject]` Blind: a sticker tapped while the search is pending moves with its face when the result arrives — the selection stays on the same physical sticker, which is consistent; same narrow window.
  - `[low]` `[reject]` Blind: problem UI blanks while a turnable paint waits — a search-triggering paint comes from a wrong-counts or unentered state, so the blank replaces lines that no longer apply, for the search's duration; keeping them would show stale text.
  - `[low]` `[reject]` Blind: a paint that settles without a turn is reported only by the next recomposition's SideEffect — that runs within a frame of the result; leaving the tab inside it was not shown to be reachable.
  - `[medium]` `[defer]` Blind: an update-cue check mark can freeze when its cueSerial turns null mid-fade — real from `StickerReviewNet`'s LaunchedEffect, and the same before this change (a quick next paint or face switch nulled the old sticker's serial).
  - `[low]` `[reject]` Blind: a played cue can replay when a fold or resize switches the one-face and full-net branches — pre-existing, rare, and consuming played cues needs new net surface.
  - `[low]` `[reject]` Blind: removing onLongClickLabel drops the named long-press hint — the item asks to keep one of the two, and EXPERIENCE.md requires the accessibility action; TalkBack keeps its generic hold hint.
  - `[low]` `[patch]` Blind: tab-dot pixel fixture comment was wrong — comment corrected.
  - `[low]` `[reject]` Blind: some tests keep the real Dispatchers.Default — their stickers never need a search; harmless today.
  - `[low]` `[reject]` Blind: superseded searches keep running — each needs a fresh turnable state, which takes several paints; bounded, and ScanAssembler is out of scope.
  - `[low]` `[patch]` Blind: docs/evidence/gh-502 and the Lenovo figures were missing from the diff — produced after the code commit.
  - `[low]` `[reject]` Blind: a restored invalid draft searches again and may re-announce — saving results adds state for a short transient.
  - `[low]` `[reject]` Blind: the Lesson manual editor's delayed re-report has no own test — the re-report path is the shared editor's and is covered by the turn tests; a turn needs a mis-rotated repaint there.
  - `[low]` `[patch]` Edge: the spec claims gh-502 evidence that did not exist yet — same fix as the missing-evidence row.
  - `[medium]` `[patch]` Gap: nothing pinned the production search dispatcher — added a test asserting Dispatchers.Default with no provider.
  - `[low]` `[patch]` Gap: no full-net cue on a face other than state.face — added.
  - `[low]` `[patch]` Gap: a second tab switch did not check the set stickers — assertion added.
  - `[low]` `[patch]` Gap: the 200% locked-swatch test never checked the glyph — now asserts the glyph node, its bounds and that the badge leaves its center clear; overflow skip narrowed to the hold bands.
  - `[low]` `[reject]` Intent: swatch result is shown only in Compose semantics, not TalkBack's menu — the duplicate label is gone and exactly one custom action remains; a TalkBack listen is not part of the item.
  - `[low]` `[patch]` Intent: the 200% paint test was narrower than the badge-beside-glyph item — covered by the strengthened glyph test.
  - `[low]` `[patch]` Intent: no assertion that the default dispatcher is a background one; other CubeValidator calls stay on main — the assertion was added; the item is the turn search, and the device timing records what remains.
  - `[low]` `[reject]` Intent: the async search changes visible timing (lines hidden, cue and face-to-check wait) — inherent in moving the search off the main thread; recorded in Design Notes.
  - `[false]` `[reject]` Intent: the compact cue is dropped rather than shown — the action item allows "set it only for the shown face or clear it on face change".
  - `[false]` `[reject]` Intent: colour tests read JVM native-graphics pixels — real drawn pixels, which is what the items ask for.
  - `[false]` `[reject]` Intent: draft selection and turned note surfaces — the auditor reports a match, no defect.
  - `[false]` `[reject]` Intent: sprint-status and issue checkboxes are untouched — these items are tracked in GitHub #502, and planning artifacts are not edited by this build.

## Design Notes

The cue moves into the editor state because a turned sticker is only known when the search returns; the serial counter must never reset, since the net remembers played serials. Problem lines are hidden only while a paint's search is pending, so a face that is about to turn never flashes (or announces) problems; a caller's or restored cube shows its lines at once and gets its face-to-check when the search returns.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL

## Auto Run Result

Status: done

**Summary:** The ten GH-502 items are fixed or tested: the tab switch keeps selection, face tab and turned note; the compact cue no longer plays late; saved editor and paint state are keyed on the initial set; the swatch has one lock action; the turn search runs on `Dispatchers.Default`; the missing paint-mode, 200%, cue-ring and tab-dot tests exist.

**Files changed:**
- `ManualCubeEditor.kt` -- search effect and dispatcher local, resume parameters, cue filter, saveable keys, swatch label.
- `ManualCubeEditorState.kt` -- asynchronous turn search, pending paint, state-owned cue, `EditorResume`.
- `SolveFlowViewModel.kt`, `SolveScreen.kt` -- keep and restore `EditorResume`.
- Editor, Solve flow, shell and audit tests; new `ManualCubeEditorColorPixelTest.kt`.
- `docs/evidence/gh-502/` -- README, test output, Lenovo timing, screenshots.

**Review findings:** 26 (see Review Triage Log). Patched entries: 1 medium (production dispatcher pinned by a test), 5 low (full-net cue test, second-tab-switch set assertion, 200% glyph assertions, fixture comment, evidence). Deferred: 1 medium (cue check mark can freeze mid-fade; predates this change). Rejected rows carry their reasons in the log.

**Follow-up review recommended:** false.

**Verification:** `./gradlew --no-daemon spotlessCheck build :app:compileDebugAndroidTestKotlin :app:assembleBenchmark` passed (3542 test results, 0 failures, 7 skipped). Lenovo before/after `gfxinfo`, 15 runs per build: search-paint worst frame 77.9 ms to 53.9 ms (median). Tab-switch behaviour checked on the emulator, Lenovo and Galaxy.

**Residual risks:** paints on the Lenovo still drop frames, before and after; the swatch change was not listened to with TalkBack; a palette tap during the short search window paints the not-yet-turned stickers.
