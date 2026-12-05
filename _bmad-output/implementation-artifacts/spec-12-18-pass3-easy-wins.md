---
title: '12.18 pass 3: close finished action items and ship the easy wins'
type: 'chore'
created: '2026-12-05'
status: 'done'
route: 'oneshot'
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Triage pass 3 found action items already settled but still open, and several small fixes (documents, tests, small UI and accessibility defects) that need no product decision.

**Approach:** Close the settled items, make the five document edits and close theirs, and fix the small items that are safe beside other sessions' work (triage numbers 12, 14, 19, 21, 26, 34, 40, 49). No item is dropped.

</frozen-after-approval>

## Implementation Notes

- Done: items 11, 12, 14, 17, 19, 21, 26, 37, 47, 49, 50 fixed and closed; 23, 36, 43 closed as settled; 34 and 40 partly fixed and rewritten to what remains. 55 action items stay open.
- Verification: `./gradlew --no-daemon spotlessCheck build :app:compileDebugAndroidTestKotlin`; the cue test was seen to fail without the fix. Nothing run on a device or with TalkBack.
- Left out: camera hand-over (58) because the held torch branch edits `GuidedScanFlow`; the dropped Quick Check on restyle (33, 55) needs new Learner behaviour; 22, 25, 53, 65, 69 are larger or visual.

## Review Triage Log

One layer (blind hunter); none skipped.

| Finding | Verdict | Evidence / route |
|---|---|---|
| Release gates doc contradicts itself | medium | Confirmed. Patched intro, gate rows, SM table and Still needed. |
| Later 5 s waits left in AppShellTest | medium | Confirmed. All raised to 30 s. |
| Glyph item closed with other sites untracked | medium | Confirmed. Rewritten to the remainder, left open. |
| Latency budget now asserted nowhere automatically | medium | Confirmed. Logs the skip; item rewritten to the Lenovo cornerR8 run, left open. |
| Triage tables lack numbers | low | Added the # column and applied marks. |
| Machine-local evidence path; stale notes | low | Removed and reworded. |
| last_updated and spec not finalised | low | Patched. |
| Cue test covers only a cleared cue | low | A moved cue clears the old sticker, the tested path. Rejected. |
| Word-break test only fresh progress | low | Added skipped-by-check rows. Number alignment when stacked is cosmetic, rejected. |
| No AppShell recreation test for the style memory | low | The ViewModelStore test covers the destroy path. Rejected. |
| Planning wording and missing markers | low | Patched. Edited directly under this build run, not through bmad-ux. |
