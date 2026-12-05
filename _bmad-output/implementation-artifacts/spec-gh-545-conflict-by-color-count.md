---
title: 'GH #545 follow-up: among conflicting stickers, correct first the one whose color is over nine'
type: 'bugfix'
created: '2026-12-04'
status: 'done'
route: 'oneshot'
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Without scan color data, a Scan review (and a scan-seeded Editor) with one wrong sticker can pre-select the correct sticker on the other side of the bad piece.

**Approach:** Among conflicting stickers, pre-select first one whose color is on more than nine stickers; otherwise keep the first, as today.

</frozen-after-approval>

## Implementation Notes

- New `ConflictingStickers.firstToCorrect` in `:core:domain`, used by `ScanReview.needingCorrection`, the Editor's pre-selection and a problem line's tap.
- Blanks and ranked suspects still come before conflicting stickers. A face tab chooses within its own face, so it can still select the correct half of a piece.
- Two swapped stickers leave the counts right: the choice is unchanged.
- Verification: `./gradlew --no-daemon spotlessCheck build`.
- The counts cannot tell apart two conflicting stickers that both carry the over-counted color (the first is kept), and while stickers of that color are still blank it may not exceed nine.
- Three `SuspectRankingTest` expectations moved from sticker 6 to 38, the sticker that fixture misreads. UX `EXPERIENCE.md` records the rule.

## Review Triage Log

One layer (blind hunter); none skipped.

| Finding | Verdict | Evidence / route |
|---|---|---|
| Two conflicting stickers of the over-counted color: the first still wins | low | The counts carry no more information. Recorded above. Rejected. |
| Blanks can keep the color at nine or fewer | low | Blanks are pre-selected first; a conflict choice then falls back as before. Recorded above. Rejected. |
| Selection can be in a later problem than the instruction line names | low | The entry on a ranked suspect already does this, and the focused problem line follows the selection. Rejected. |
| Priority across problems untested | medium | Added Scan review and Editor tests. Patched. |
| A problem-line tap can differ from the ranked suspect | low | Needs two over-counted stickers in one piece with the suspect second. Rejected. |
| Stale KDocs | low | Confirmed. Patched. |
| Test names state the old rule | low | Renamed the two that no longer held; the others use right-count entries. Patched. |
| Unit test labels a short-color case as right counts | low | Split it and added a real swap. Patched. |
| Problem-line wiring untested | medium | Added a screen test that taps the line. Patched. |
| EXPERIENCE.md wording unclear | low | Reworded, with the face-tab limit. Patched. |
| Spec record incomplete | false | Written at finalization. |
