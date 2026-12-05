---
title: 'Sprint Change Proposal: Color Calibration opens with the torch off'
date: 2026-12-05
status: approved
mode: batch
trigger: 'Acceptance gate failure on the po-torch-readers change; product-owner decision of 2026-12-05'
scope: Minor
---

# Sprint Change Proposal: Color Calibration opens with the torch off

**Bottom line.** The product owner (hebelmx) decided on 2026-12-05 that Color Calibration opened from a Quick Scan review (hand-over review included) and from Settings > Color calibration starts with the torch off. A calibration saved with its defaults is then used by the scans that follow. No new story, no PRD edit.

- **Mode:** Batch, run unattended.
- **Approval:** the product-owner decision of 2026-12-05. The wording of this proposal and of its edits has not had a separate review.
- **Code:** on branch `fix/po-torch-readers`. Contract: `_bmad-output/implementation-artifacts/spec-gh-torch-readers-and-net-exception.md`.

## 1. Issue summary

SCP 2026-12-03 po-torch-readers made Quick Scan's review, retakes and face-by-face hand-over ignore a calibration saved with the torch on, while calibration opened from a Quick Scan review or from Settings still started with the torch on. On a device with a flash, a calibration saved with the defaults was therefore not used by those readers, with no message, and a review could offer calibration again. The acceptance gate failed the change on this. With Guided 6-face Scan reviews already starting off (SCP 2026-12-03 po-followups-496-501-505), the decision makes every calibration open with the torch off.

## 2. Impact analysis

- **Epics and stories:** Story 10.21's torch criterion gains a dated annotation. No story added, removed or reopened.
- **PRD:** not edited.
- **Architecture:** AD-9 saved-calibration torch rule gains the default; AD-9 and AD-10 now call the corner Case capture retired (SCP 2026-12-04 recognize-case-grid-scan). No schema, entity, writer or selection change.
- **UX:** `EXPERIENCE.md` Color Calibration row. It also corrects an earlier clause saying a torch mismatch in Quick Scan "offers to calibrate again": as built, the live scan only leaves that calibration unused, and the offer on a Quick Scan hand-over review or after a retake follows from how the stickers read. The Recognize capture row is the one of SCP 2026-12-04 recognize-case-grid-scan, which replaces the 2026-12-03 edit of that row.
- **Code:** the calibration screen's torch choice defaults to off; opening calibration from any review sets it off. The Learner can still turn it on; such a save is stored and tagged torch-on, and is read as SCP 2026-12-03 po-torch-readers states.
- **Silent restart of Case capture's calibration (gate finding):** not reachable. Since SCP 2026-12-04 recognize-case-grid-scan nothing in `app/src/main` opens the corner capture, and the scan activity is not exported. No action item; `story-11.4-deferred-remove-corner-capture` already covers removing the code.
- **Sprint status:** the torch-default question deferred by the spec is recorded as action item `po-torch-readers-deferred-calibration-torch-default`, done.
- **Release levels:** unchanged.

## 3. Recommended approach

**Direct adjustment.** Effort low. Risk: nothing here was checked on an emulator, a physical device or a real camera.

## 4. Detailed change proposals

Amendments carry the tag `SCP 2026-12-05 po-calibration-torch-off`.

| Document and place | Before | After |
| --- | --- | --- |
| `EXPERIENCE.md`, Color Calibration row, torch control | "on by default" | Off by default wherever calibration is opened |
| `EXPERIENCE.md`, same sentence | "and otherwise offers to calibrate again" | The calibration is not used; a mismatch brings no offer by itself |
| `EXPERIENCE.md`, same row, follow-up | "from a Quick Scan review (its hand-over included) and from Settings it still starts on" | Those start off too |
| `ARCHITECTURE-SPINE.md`, AD-9 | No default stated | The toggle starts off wherever calibration is opened |
| `ARCHITECTURE-SPINE.md`, AD-9 and AD-10 | "Case capture" as a live reader | The retired corner Case capture |
| `epics.md`, Story 10.21, torch criterion | "on by default"; Quick Scan review and Settings "still start on" | A dated annotation supersedes both and the mismatch offer |
| `sprint-status.yaml` | Question only in the spec frontmatter | Action item, done, with the resolution |

## 5. Implementation handoff

**Minor.** Developer agent: ship the code with these edits. Success: route tests save a calibration with its defaults from Settings, from a retake's review and from the hand-over's review, and the next classifying reader uses it.
