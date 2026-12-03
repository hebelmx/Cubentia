---
title: 'Sprint Change Proposal: product-owner decisions on GitHub #496, #501 and #505'
date: 2026-12-03
status: approved
mode: batch
trigger: 'Product-owner comments of 2026-12-03 on GitHub #496, #501 and #505'
scope: Minor
---

# Sprint Change Proposal: product-owner decisions on #496, #501 and #505

**Bottom line.** The product owner (hebelmx) decided four open follow-ups on 2026-12-03. This proposal records them and amends `EXPERIENCE.md` and four acceptance criteria in `epics.md`. No new story, no PRD or architecture edit.

- **Mode:** Batch, run unattended.
- **Approval:** the product owner's decisions themselves (issue comments of 2026-12-03). The wording of this proposal and of its edits has not had a separate review.
- **Code:** already written on branch `fix/po-decisions-496-501-505` (not committed when this was written). *(Note 2026-12-03: since committed as `c5768af4`. Parts of this proposal are superseded; see `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md`.)* As-built contract: `_bmad-output/implementation-artifacts/spec-gh-496-501-505-po-decisions.md`.

## 1. Issue summary

| # | Decision (product owner, 2026-12-03) | Issue and action item |
| --- | --- | --- |
| 1 | The Guided 6-face Scan ignores calibrations tagged as made with the torch on (a non-torch calibration, else the uncalibrated behaviour). The stored calibration is not deleted or rewritten; Quick Scan is unchanged. As built: a full Quick Check counts as a Guided 6-face Scan; Quick Scan's hand-over counts as Quick Scan; a partial Quick Check and Recognize are unchanged. *(Superseded 2026-12-03: a partial Quick Check now ignores torch-on calibrations too, and a torch-off calibration is kept beside a torch-on one; see `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md`.)* | #501, `epic-10-deferred-10-21-guided-scan-uses-torch-on-calibrations` |
| 2 | After 30 consecutive failed frames (convert or decode) the sticker detector is reported unavailable (the Quick Scan unavailable card). Any good frame resets the count; a single bad frame still never shows the card. As built: any frame that cannot be processed counts, a good frame is one processed to the end, and the count also starts again when a closed detector is reopened. *(Superseded 2026-12-03: a run of failed frames now lasts only until the scan screen next opens; see `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md`.)* | #496, `issue-390-deferred-all-frames-fail-never-unavailable` |
| 3 | The detector's model session is closed when the scan screen goes away (not on a rotation) and reopened on the next scan. Failure latches still last until the app process restarts. *(Superseded 2026-12-03: only load, contract and inference failures last until the process restarts; see `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md`.)* | #496, `issue-404-deferred-close-one-way-singleton`, `epic-10-deferred-10.32-detector-session-never-closed` |
| 4 | A Recognize shutter tap on an incomplete corner view shows the existing line "Try a plain, light surface." at once. As built, it stays until a complete view is seen. The `CASE_RECOGNITION` release level is unchanged. *(Superseded 2026-12-03: a current glare, blur or low-light line now comes before the plain-surface line; see `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md`.)* | #505, `epic-11-deferred-11.3-silent-shutter` |

The other decisions in the same #501 comment (the 2-look unlock rule and the picker's "Not sure? Scan my cube") change no planning text here.

## 2. Impact analysis

- **Epics and stories:** epic 10 and epic 11 keep their scope and order; no story added, removed or reopened. Stories 10.4, 10.5, 10.21 and 10.32 gain a dated amendment. Story 11.3 states nothing that decision 4 makes false.
- **UX:** `EXPERIENCE.md` Color Calibration, Quick Scan capture, Recognize capture and the "Quick Scan unavailable" state. `DESIGN.md` unchanged; no new copy or component.
- **PRD:** not edited. See the open point below on FR-24.
- **Architecture:** not edited. The changes stay in the camera adapter, apart from the Recognize coaching in `:core:domain`, which adds no camera type.
- **Sprint status:** not edited. The five action items are left for whoever merges the fix.

**Open point for the product owner.** The calibration screen starts with the torch on when the device has a flash (Story 10.21). Under decision 1, a calibration saved that way, including from a Guided review's "Colors look off — calibrate?", is not used by the Guided 6-face Scan. FR-24's "non-standard shades (stickerless, pastel) work after calibration" and UX Flow 9 step 3 ("her rescan reads every sticker confidently") then hold for the Guided 6-face Scan only when the calibration was saved with the torch off. Neither text is changed here, and no torch default or new copy is proposed. *(Superseded 2026-12-03: the open point is decided: calibration from a Guided review starts with the torch off, and a torch-on save keeps the torch-off calibration; see `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md`.)*

## 3. Recommended approach

**Direct adjustment.** Record the decisions and amend the affected sentences. Effort low. Risk: the open point above for decision 1; closing and reopening the native model session (decision 3) was run on an emulator only, not on a physical device. *(Superseded 2026-12-03: the open point named as a risk is decided; see `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md`.)*

## 4. Detailed change proposals

All amendments carry the tag `SCP 2026-12-03 po-decisions-496-501-505`.

| Document and place | Before | After |
| --- | --- | --- |
| `EXPERIENCE.md`, Color Calibration row | Only the Quick Scan torch rule | Adds decision 1 *(Superseded 2026-12-03: extended by the follow-up; see `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md`.)* |
| `EXPERIENCE.md`, Quick Scan capture, "Unavailable" | Load, contract or inference failure | Adds the 30-frame rule and the session close and reopen *(Superseded 2026-12-03: the 30-frame case no longer lasts until restart; see `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md`.)* |
| `EXPERIENCE.md`, "Quick Scan unavailable" state | Shown when the detector cannot run | Names the 30-frame case |
| `EXPERIENCE.md`, Recognize capture row | No shutter feedback | Adds decision 4 *(Superseded 2026-12-03: quality lines now take priority; see `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md`.)* |
| `epics.md`, Story 10.4, rescan criterion | A rescan uses the saved calibration | Except a torch-on one in a Guided 6-face Scan |
| `epics.md`, Story 10.5, route test criterion | Rescan with the saved calibration loaded | Only when it was not saved with the torch on |
| `epics.md`, Story 10.21, torch criterion | "The Guided 6-face Scan's use of calibration is unchanged." | No longer so (decision 1) |
| `epics.md`, Story 10.32, detector-unavailable criterion | Three causes of unavailable | Adds decisions 2 and 3 *(Superseded 2026-12-03: the 30-frame case no longer lasts until restart; see `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md`.)* |

## 5. Implementation handoff

**Minor.** Developer agent: finish review and verification of the code on the branch and ship it with these edits. Success: the acceptance criteria of the spec above pass, and the five action items are closed with that evidence.
