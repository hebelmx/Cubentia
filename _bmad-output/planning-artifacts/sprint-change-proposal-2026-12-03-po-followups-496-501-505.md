---
title: 'Sprint Change Proposal: product-owner follow-up decisions on GitHub #496, #501 and #505'
date: 2026-12-03
status: approved
mode: batch
trigger: 'Product-owner follow-up decisions of 2026-12-03, round two, on GitHub #496, #501 and #505'
scope: Minor
---

# Sprint Change Proposal: product-owner follow-up decisions on #496, #501 and #505

**Bottom line.** The product owner (hebelmx) decided five follow-ups of the first round of 2026-12-03 (`sprint-change-proposal-2026-12-03-po-decisions-496-501-505.md`). This proposal records them and amends `EXPERIENCE.md` and four acceptance criteria in `epics.md`. No new story, no PRD edit; the architecture spine records the second calibration row.

- **Mode:** Batch, run unattended.
- **Approval:** the product owner's decisions themselves. The wording of this proposal and of its edits has not had a separate review.
- **Code:** on branch `fix/po-decisions-496-501-505`. Contract: `_bmad-output/implementation-artifacts/spec-gh-496-501-505-po-followups.md`.

## 1. Issue summary

Round one made the Guided 6-face Scan ignore torch-on calibrations, but calibration starts with the torch on, so a calibrate-from-review result was ignored and replaced the torch-off one. Three related behaviours also needed a decision.

| # | Decision (product owner, 2026-12-03) | Issue |
| --- | --- | --- |
| 1 | Calibration opened from a Guided Scan review starts with the torch off. | #501 |
| 2 | Calibration opened from Settings keeps the torch on by default but must not lose an existing torch-off calibration the Guided Scan needs. Keeping both is a small change (a second row in the same table, no schema migration), so both are kept and no warning line is added. | #501 |
| 3 | A partial Quick Check ignores torch-on calibrations, the same rule as the Guided Scan. | #501 |
| 4 | After 30 consecutive failed frames the detector is unavailable only for that scan session and is tried again when the scan screen next opens. | #496 |
| 5 | In Recognize, after a rejected shutter tap, the glare, blur and low-light lines take priority over "Try a plain, light surface.". | #505 |

## 2. Impact analysis

- **Epics and stories:** epics 10 and 11 keep their scope and order; no story added, removed or reopened. Stories 10.4, 10.5, 10.21 and 10.32 gain a second dated amendment.
- **UX:** `EXPERIENCE.md` Color Calibration, Quick Scan capture, Recognize capture and the "Quick Scan unavailable" state. `DESIGN.md` unchanged; no new copy or component.
- **PRD:** not edited. Decision 1 settles the open point of round one on FR-24: a calibration saved from a Guided review with the default torch is now used by the Guided 6-face Scan.
- **Architecture:** AD-10 and the ER diagram amended through `bmad-architecture` (unattended, 2026-12-03) to record the product-owner decision to keep both calibrations: up to two calibration rows in the same table, a save never deletes, the calibration reset erases both. No new entity, schema change or writer: calibration is still written only through `UpdateCalibration` and `ResetCalibration`.
- **Learner impact:** a Learner whose only calibration was saved with the torch on gets a full six-face Quick Check when the run holds no start-scan colours (for example a run started from Quick Scan). A torch-off calibration already overwritten by a torch-on one before this change cannot be recovered.
- **Detector run:** every new scan starts its own run of failed frames, also one opened before the previous screen has closed its engine.
- **Sprint status:** not edited.
- **Release levels:** unchanged.

## 3. Recommended approach

**Direct adjustment.** Effort low. Risk: nothing here was checked on a physical device or real camera.

## 4. Detailed change proposals

All amendments carry the tag `SCP 2026-12-03 po-followups-496-501-505`.

| Document and place | Before | After |
| --- | --- | --- |
| `EXPERIENCE.md`, Color Calibration row | Torch on by default everywhere; a torch-on save replaces the stored calibration; a partial Quick Check unchanged | Adds decisions 1 to 3 |
| `EXPERIENCE.md`, Quick Scan capture, "Unavailable" | No retry until the app process restarts | Decision 4: only load, contract and inference failures last that long |
| `EXPERIENCE.md`, "Quick Scan unavailable" state | Shown at once on every reopening | The same limit as above |
| `EXPERIENCE.md`, Recognize capture row | The plain-surface line after a rejected tap | Adds decision 5 |
| `epics.md`, Story 10.4, rescan criterion | A Guided Scan with a torch-on calibration is uncalibrated | It reads the kept torch-off one, if any (decisions 2, 3) |
| `epics.md`, Story 10.5, route test criterion | Rescan uses a calibration only when not saved torch-on | Adds decision 1 and the kept calibration |
| `epics.md`, Story 10.21, torch criterion | A partial Quick Check unchanged | Adds decisions 1 to 3 |
| `epics.md`, Story 10.32, detector-unavailable criterion | Unavailable lasts until the app process restarts | Decision 4 |
| `ARCHITECTURE-SPINE.md`, AD-10 and ER diagram | At most one Color Calibration | Up to two rows: the latest and the kept torch-off one (decision 2) |

## 5. Implementation handoff

**Minor.** Developer agent: ship the code with these edits. Success: the acceptance criteria of the spec above pass.
