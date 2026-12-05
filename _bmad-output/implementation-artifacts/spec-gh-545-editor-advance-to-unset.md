---
title: 'GH #545 follow-up: editor auto-advance goes only to a sticker still to fill'
type: 'bugfix'
created: '2026-12-04'
status: 'done'
route: 'oneshot'
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** In a scan-seeded (or blank) Manual Cube Editor, auto-advance takes the next sticker in order even when it already has a color, so the next palette tap repaints a correct sticker.

**Approach:** In those two entries auto-advance moves to the next sticker not yet set, wrapping around; when none is left the selection stays on the sticker just painted, as Scan review does. An Editor opened on a caller's cube keeps the sequential advance.

</frozen-after-approval>

## Implementation Notes

- Changed `ManualCubeEditorState.paint` only; `StickerOrder`, Scan review, paint mode and the turn search are untouched.
- Once every sticker is set, correcting several stickers takes a tap on each one.
- Pruned the matching entry this closes from `deferred-work.md` (deferred in `spec-gh-545-546-review-focus-face-fade.md`).
- This intent deliberately lifts the "no change to the auto-advance order" boundary of `spec-gh-545-546-review-focus-face-fade.md`.
- Verification: `./gradlew --no-daemon spotlessCheck build`.

## Review Triage Log

One layer (blind hunter); none skipped.

| Finding | Verdict | Evidence / route |
|---|---|---|
| Selection stays on the sticker just painted once none is left, even with a conflict elsewhere | low | As at sticker 53 before, and as Scan review with no suspect; the next tap changes only what the Learner just set. Moving to a conflict needs a branch after the async turn search. Rejected. |
| Paint mode can leave the selection on a sticker it filled | medium | `paintAt` keeps the selection by the approved #249 rule; a plain tap after paint mode repaints it. Pre-existing. Defer. |
| Restore and a valid entry's face tab can still select a filled sticker | false | Restore returns the Learner's own selection; the valid-entry tab rule is approved (#545). The deleted deferred entry was about auto-advance only. |
| Stale or over-long KDocs | low | Confirmed in the editor state and composable. Patched. |
| Last face completed shows no face-done line | low | There is no next face to name; the tab check mark still shows. Recorded in EXPERIENCE.md. Rejected. |
| Fixing a sticker while blanks remain jumps to the next blank | low | That is the intent, and matches Scan review. Rejected. |
| A fresh entry draws set and unset stickers alike | low | Skipped stickers are ones the Learner set; drawing is unchanged. Rejected. |
| No UI-level tests; caller's-cube advance not pinned | low | Advance is state logic and the transition follows any face change. Added the caller's-cube state test. |
| Turn tests no longer tell selection from cue | medium | Confirmed. Added a test that moves the selection during the search. Patched. |
| EXPERIENCE.md omits where an existing-cube Editor stops | low | Patched. |
| Spec lacks full-template sections | false | The one-shot route uses only Intent, Implementation Notes and this log. |
