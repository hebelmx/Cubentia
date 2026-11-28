---
title: 'Sprint Change Proposal: Quick Scan preview may be wider than 4:3 in phones and near-square portrait windows so every control stays visible (#415)'
date: 2026-11-28
status: approved
approved: 2026-11-28
mode: batch
trigger: 'GitHub issue #415 (continuous Quick Scan portrait stack), acceptance review of its implementation'
scope: Minor
---

# Sprint Change Proposal: Quick Scan preview shape in phones and near-square portrait windows

**Bottom line.** The approved portrait rule says the Quick Scan preview is "near-4:3 or squarer, never tall". As built for #415, two kinds of portrait window get a wider preview so that every control stays visible without scrolling. The PO chose to keep that behaviour and amend the rule. This proposal changes one sentence in `epics.md` (Story 10.32) and one in `EXPERIENCE.md` (Quick Scan capture row). No code, no story, no PRD or architecture change.

- **Trigger:** GitHub issue #415, found by the acceptance review of its implementation.
- **Mode:** Batch.
- **Scope:** Minor.
- **Status:** approved by the PO (hebelmx) on 2026-11-28. The section 4 edits are applied on branch `docs/scp-2026-11-28-quickscan-square-window`.
- **Product owner decisions already made (hebelmx, 2026-11-28):**
  1. "2a": keep all controls visible and accept the wide preview in near-square windows, as a one-line planning change. Phones keep today's preview height. The continuous scan reads the whole camera frame (SCP 2026-11-27 quickscan-framing-crop), so the preview shape no longer affects detection.
  2. "1a": the panel order in every portrait window stays as already approved (cue, count, net, actions). No planning change for that.

## 1. Issue summary

SCP 2026-11-27 quickscan-framing-crop set the rule: in any portrait window the Quick Scan preview is on top at full width "in a near-4:3 or squarer shape, never tall" (`epics.md` Story 10.32 layout criterion; `EXPERIENCE.md` Quick Scan capture row). The #415 implementation follows it except in two cases, where a 4:3 preview would push controls off screen:

1. **Near-square portrait windows 600 dp or wider** with height/width under about 1.56. The preview height is capped at 0.45 of the window height, so the preview is wider than 4:3. Example: an 800×800 dp split-screen window gives an 800×360 dp preview (2.22:1).
2. **Phone windows under 600 dp** keep their earlier preview height of 0.34 of the window height, capped at the window width so it is never tall. Examples: 360×640 dp gives 1.65:1; 300×1000 dp gives 300×300.

In both cases the preview is never tall, and every control is visible without scrolling. The only conflict is with the wording "near-4:3 or squarer".

## 2. Impact analysis (checklist)

| # | Item | Status | Finding |
| --- | --- | --- | --- |
| 1.1 | Triggering story | [x] | Story 10.32 (done): its layout criterion wording changes. Fix #415 is the open implementation. |
| 1.2 | Core problem | [x] | The planning text asks for a shape that cannot coexist with "fits without scrolling" in short or near-square portrait windows. Found in the #415 acceptance review. |
| 1.3 | Evidence | [x] | The built preview sizes above (800×800 → 800×360; 360×640 → 1.65:1; 300×1000 → 300×300). |
| 2.1 | Current epic | [x] | Epic 10 continues as planned; no order change. |
| 2.2–2.4 | Other epics, new or obsolete stories | [N/A] | None. |
| 2.5 | Priority or order | [N/A] | Unchanged. |
| 3.1 | PRD | [N/A] | No FR or NFR changes. |
| 3.2 | Architecture spine | [N/A] | AD-17 keys the layout on window size; unchanged. AD-9/AD-13 untouched: the detector reads the full frame, so the preview shape does not change its input. |
| 3.3 | UX (EXPERIENCE.md) | [!] → edited | The Quick Scan capture row's layout sentence. The Responsive & Platform "Scan layout" Quick Scan bullet (line 220) states no preview shape, so it is unchanged. `DESIGN.md` has no Quick Scan shape text. |
| 3.4 | Other artifacts | [!] handoff | `_bmad-output/implementation-artifacts/epic-10-context.md` line 96 repeats "near 4:3 or squarer and never tall"; it is not a planning artifact and is left to the #415 fix to align. The Story 10.32 spec has no shape sentence. |
| 4 | Path | [x] | Direct adjustment (option 1). |
| 5 | Proposal parts | [x] | This document. |
| 6 | Panel order ("1a") | [N/A] | Stays cue, count, net, actions as approved; no edit. |

## 3. Recommended approach

**Direct adjustment.** Amend the two sentences that state the preview shape so they match the PO's decision: the preview is near-4:3 or squarer where the controls still fit, may be wider (phones; near-square windows) so every control stays visible without scrolling, and is never tall.

- **Rationale:** "fits without scrolling" and "every control visible" are the stronger constraints, and since the continuous scan reads the whole camera frame, a wider preview costs no recognition. A taller or scrolling layout would hide actions such as *Scan face by face* that must stay visible.
- **Effort:** two planning sentences. **Risk:** low. **Timeline impact:** none; #415 can be accepted against the amended rule.
- **Recognition note (per the "UI changes affect recognition" practice):** this layout does not change the detector or camera input, because the continuous scan reads the full frame (SCP 2026-11-27). Only what the Learner sees and which faces get outlines depend on the preview.

## 4. Detailed change proposals

### 4.1 `_bmad-output/planning-artifacts/epics.md`, Story 10.32 (line 3007, layout criterion)

OLD: "with the preview on top at full width in a near-4:3 or squarer shape, never tall, and the cue, count, net and actions below, … *(SCP 2026-11-27 quickscan-framing-crop, `#415`: replaces the 600 dp rule of SCP 2026-11-26; the Guided viewfinder and calibration keep their own rule)*"

NEW: "with the preview on top at full width in a near-4:3 or squarer shape where the controls still fit, or wider (phones; near-square windows) so every control stays visible without scrolling, never tall, and the cue, count, net and actions below, … *(SCP 2026-11-27 quickscan-framing-crop, `#415`: replaces the 600 dp rule of SCP 2026-11-26; the Guided viewfinder and calibration keep their own rule; preview shape per SCP 2026-11-28 quickscan-square-window)*"

Rationale: PO decision "2a".

### 4.2 `_bmad-output/planning-artifacts/ux-designs/ux-RubikXplorer-2026-10-29/EXPERIENCE.md`, Quick Scan capture row (line 106)

OLD: "the preview on top at full width, in a near-4:3 or squarer shape and never tall, with the cue, count, net and actions below; … (Responsive & Platform, Scan layout; SCP 2026-11-27 quickscan-framing-crop, #415, replacing the 600 dp rule of SCP 2026-11-26)."

NEW: "the preview on top at full width, in a near-4:3 or squarer shape where the controls still fit, or wider (phones; near-square windows) so every control stays visible without scrolling, and never tall, with the cue, count, net and actions below; … (Responsive & Platform, Scan layout; SCP 2026-11-27 quickscan-framing-crop, #415, replacing the 600 dp rule of SCP 2026-11-26; preview shape per SCP 2026-11-28 quickscan-square-window)."

Rationale: PO decision "2a".

## 5. Implementation handoff

- **Scope:** Minor. Route to the Developer agent through the #415 fix.
- **#415 must:** keep the stacked portrait layout as built: a full-width preview on top, near-4:3 or squarer where every control still fits, otherwise wider (phones under 600 dp keep a preview height of 0.34 of the window height, capped at the width; portrait windows 600 dp or wider cap the preview height at 0.45 of the window height), never taller than wide, with the cue, count, net and actions below and all controls visible without scrolling. Align the layout sentence in `epic-10-context.md` if the fix touches it.
- **Success criteria:** Robolectric fit tests show no scrolling and no clipped control at 360×640, 300×1000, 800×800 and 600×960 dp at 200% font, and the preview height never exceeds its width in any portrait window.
