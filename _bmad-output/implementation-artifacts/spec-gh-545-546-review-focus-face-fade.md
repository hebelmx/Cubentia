---
title: 'GH #545/#546: review focus on what needs correction, and a fade between faces'
type: 'bugfix'
created: '2026-12-04'
status: 'done'
baseline_commit: '44e492f3b45b127aa8f71a9f684575f8d26eb37a'
route: 'dispatch'
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** While correcting a scanned cube, the app can put the cursor on a face's first sticker even though it needs no correction, so the Learner repaints a correct sticker (#545). After the last sticker of a face is set, the one-face view jumps to the next face at once, and the Learner loses track of which face they are on (#546).

**Approach:** Pre-select only a sticker that needs correction, on entry and on every face change. When auto-advance leaves a face in one-face view, hold the finished face briefly, show the "done → next" line, then cross-fade to the next face (PO preference: fade).

## Boundaries & Constraints

**Always:**
- "Needs correction" order within the review or the shown face: blank (check-first blanks before others), then suspect, then conflicting sticker of a problem. Nothing qualifies: nothing is selected and a palette tap paints nothing.
- The transition runs only when auto-advance changes the shown face. Face tabs and problem lines switch at once and cancel a pending transition.
- While the transition runs, palette and sticker taps are ignored.
- Reduce motion: same hold, no fade. TalkBack announcements stay as today, plus the face-done announcement in Scan review.
- The one-face layout keeps its size and position (no change to any camera pane).
- Learner text comes from `en.json`; domain logic stays in `:core:domain`.

**Never:** No change to scan recognition, suspect ranking, validation or the auto-advance order. No transition in paint mode or in the full-net layout (no face switch there). No new settings.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Review, face tab, face has a blank | tap tab | first blank on that face selected | N/A |
| Review, face tab, no blank, has suspect or conflict | tap tab | that sticker selected (suspect first) | N/A |
| Review, face tab, nothing to correct | tap tab | face shown, nothing selected | palette tap is a no-op |
| Editor with unset stickers or problems, face tab (full net) | tap tab | first unset, else first conflicting sticker on that face, else nothing | N/A |
| Editor complete and valid, face tab (full net) | tap tab | first sticker of face, as today | N/A |
| Seeded editor, all set but invalid, entry | open | first conflicting sticker selected and its face shown | none named: nothing selected, face Up |
| Wrong counts, no suspects, entry | open review | nothing selected | problem line explains |
| One-face, last sticker of face set | palette tap | finished face held ~700 ms with the update cue, done line, ~300 ms cross-fade to next face | taps ignored meanwhile |
| Review auto-advance leaves a face that still has blanks | palette tap | hold and fade, no done line | N/A |
| Recreation during transition | rotate | next face shown directly | N/A |

</frozen-after-approval>

## Code Map

- `core/domain/.../recognition/ScanReview.kt` -- `preselected` (l.184) already has the entry order; extract it as a per-face-capable query. `paint` (l.68) is the auto-advance; do not change its order.
- `app/.../ui/scan/ScanReviewScreen.kt` -- `FaceSelector` callback (~l.333) selects `shown * 9` when no blank: the #545 defect. `LaunchedEffect(review.selected)` (~l.268) switches the shown face instantly. Palette handler ~l.390. Problem-line tap ~l.415.
- `app/.../ui/editor/ManualCubeEditorState.kt` -- initial `selected` (l.81) is null for a seeded all-set entry; `selectFace` (l.217) always selects `face * 9`; `paint` records `faceDone`.
- `app/.../ui/editor/ManualCubeEditor.kt` -- one-face net with `HoldBands` (~l.258), private `FaceDoneLine` (~l.480, reuse in review), `FACE_DONE_MS`.
- `app/.../ui/editor/StickerReviewNet.kt` -- `rememberReduceMotion()` use; the net remembers played cue serials.
- Tests: `ScanReviewScreenTest`, `ManualCubeEditorStateTest`, `ManualCubeEditorCompactTest`, `ui/a11y/StateAudit.kt` (stops the clock around the face-done line).
- Other worktrees: `fix/po-torch-readers` edits `EXPERIENCE.md` and `sprint-status.yaml`; keep edits there small.

## Tasks & Acceptance

**Execution:**
- [x] `ScanReview.kt` + domain test -- query for the sticker needing correction (whole review or one face) and a face-show operation that may clear the selection.
- [x] `ScanReviewScreen.kt` + test -- face tabs use it; add the face-done line and the transition.
- [x] `ManualCubeEditorState.kt` + test -- `selectFace` and seeded entry follow the matrix.
- [x] new `app/.../ui/editor/FaceTransition.kt` -- shared hold + cross-fade of the shown face (face, hold bands), input lock, reduce-motion path; shared `FaceDoneLine`.
- [x] `ManualCubeEditor.kt` + compact test -- use the shared transition.
- [x] UX `EXPERIENCE.md` "Sticker review net" and `DESIGN.md` -- record selection rule and timings.

**Acceptance Criteria:**
- Given any review or editor with something to correct, when it opens or the face changes, then no sticker that needs no correction is pre-selected.
- Given one-face view, when auto-advance leaves a face, then the old face stays visible for the hold, a palette tap in that time paints nothing, and the next face fades in.
- Given reduce motion, when the same happens, then the face swaps after the hold without animation.

## Implementation Notes

- Work only inside the worktree `/mnt/e/Dynamic/IndFun/Cubentia-545-review-focus` (paths below are relative to it); other sessions use the other checkouts. No commit, push or `./gradlew --stop`. Env: `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`.
- Scan review's done line hangs in the gap below the net and takes no height: a reserved slot pushed the palette down.
- "Done line" in Scan review: shown when the paint set the left face's last blank; leaving a face after a suspect fix holds and fades without it.
- `StickerReviewNet` keys each sticker by index, so a cue still playing never moves to another face's sticker.

- Review patch: one-face Editor face tabs now select the face's sticker needing correction too; `AppShellSolveTest.theSelectedStickerAndShownFaceSurviveATabSwitch` expected nothing selected and was updated.

## Spec Change Log

## Review Triage Log

| Finding | Verdict | Evidence / route |
|---|---|---|
| E1 retake cancel loses the viewed face | low | Real (face is saveable state inside ReviewMode, so a null selection falls back to Up); needs a tab with nothing to correct then retake-cancel, fix hoists a parameter. Rejected. |
| E2/B10/G7 done line overlaps palette at large font | medium | hangingBelow reports 0 height in a 16 dp gap; a scaled bodySmall line is taller. Patch. |
| E3/B9 done line stays after cancel or replays | low | The line states a completed face and the Editor already kept it across tab taps; replay needs an in-place resize. Rejected. |
| E4/B1 full-net tab with nothing selected leaves no current tab | medium | ManualCubeEditor passes selected face only. Patch. |
| E5 tab tap while turn search pending selects nothing | low | Window is one search; fix adds a branch. Rejected. |
| E6/B8 pending transition survives layout switch | low | Needs a resize without recreation during a 1 s window. Rejected. |
| B2 dot-only face of a bad piece selects nothing | false | That sticker is not a conflicting one; selecting nothing is the matrix rule. |
| B3 compact Editor face tabs ignore the selection rule | medium | Compact tabs call showFace, which only clears; frozen rule applies to the shown face. Patch. |
| B4 Editor auto-advance can land on a correct sticker | medium | paint advances to StickerOrder.next regardless; pre-existing and the frozen Never excludes changing auto-advance. Defer. |
| B5 tab highlight moves to next face during hold | medium | Selectors read the advanced face while the net shows the old one. Patch. |
| B6 ignored taps give no feedback | low | Ignoring is the approved rule; a disabled state adds complexity. Rejected. |
| B7 blanks instruction with nothing flashing | low | Real on a face with nothing to correct; fix needs new Learner text and a branch. Rejected. |
| B9b done line on a face that still has a conflict | false | "Done" means all stickers set, as in the Editor; the warning dot shows the conflict. |
| B11/G1-G6 missing tests: review cancel, dropCue, key(index), paint mode in hold, no done line after suspect fix, per-face suspect | medium | Verification layer filed with evidence. Patch. |
| B12 seeded all-set entry may select away from checkFace face | low | Needs a seeded entry with an unresolved face turn; fix needs async reselection. Rejected. |
| G8 stale comment on full-net tab | low | Comment contradicts selectFace; direct correction. Patch. |

## Design Notes

The state (selection, face) still advances immediately; only the displayed face lags, so drafts, resume and recreation need no new persisted data.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: green (never `--stop` daemons; other sessions share them).

**Manual checks:**
- Emulator, phone size: fill one face in the Editor and fix a scan review; watch the hold and fade.
