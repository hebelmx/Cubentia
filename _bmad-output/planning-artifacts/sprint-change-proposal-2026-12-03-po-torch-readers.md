---
title: 'Sprint Change Proposal: camera readers ignore torch-on calibrations; accepted net-hidden exception'
date: 2026-12-03
status: approved
mode: batch
trigger: 'Product-owner decisions of 2026-12-03: torch-on calibrations in Quick Scan and Case capture (GitHub #501 follow-on) and the net-hidden exception from GitHub #499'
scope: Minor
---

# Sprint Change Proposal: camera readers ignore torch-on calibrations; net-hidden exception

**Bottom line.** The product owner (hebelmx) decided that Quick Scan's review and retakes, its face-by-face hand-over and Case capture must never classify with a calibration saved with the torch on, and accepted that the mapped net is not drawn in two short landscape windows under the longest cues. This proposal records both and brings the architecture spine, `EXPERIENCE.md`, three `epics.md` criteria and one action item up to date. No new story, no PRD edit.

- **Mode:** Batch, run unattended.
- **Approval:** the product owner's approval for this planning-document change was given on 2026-12-03. The wording of this proposal and of its edits has not had a separate review.
- **Code:** on branch `fix/po-torch-readers`. Contract: `_bmad-output/implementation-artifacts/spec-gh-torch-readers-and-net-exception.md`.

## 1. Issue summary

Quick Scan's review and retakes (when the scan's own six centres are not valid), its face-by-face hand-over and Case capture classified with the latest saved calibration, even one saved with the torch on. AD-9, AD-10 and `EXPERIENCE.md` described that rule. `EXPERIENCE.md` also did not record the accepted net-hidden exception (action item `issue-499-deferred-net-hidden-short-landscape`).

| # | Decision (product owner, 2026-12-03) |
| --- | --- |
| 1 | Those readers never classify with a torch-on calibration. |
| 2 | At 640x312 and 767x332 dp, 200% font, the mapped net is not drawn under the longest cues; accepted. |

Decision 1 is carried out by reading the kept torch-off calibration. Two further implementation choices carry it out and are not product-owner wording:

- Calibration that Case capture opens starts with the torch off.
- A torch-on save there with no usable torch-off calibration is stored, and calibration starts again with the torch off.

## 2. Impact analysis

- **Epics and stories:** epics 10 and 11 keep their scope and order; no story added, removed or reopened. Stories 10.4, 10.21 and 11.3 each gain a dated annotation; in Story 10.21 it supersedes the round-one statement that Quick Scan and Case capture "are unchanged", which is kept as written.
- **PRD:** not edited.
- **Architecture:** AD-9 (saved-calibration torch rule) and AD-10 (Color Calibration rows). The run-scan colors rule is still correct and unchanged. No schema, entity, writer or repository selection change.
- **UX:** `EXPERIENCE.md` Color Calibration, Quick Scan capture and Recognize capture rows. `DESIGN.md` unchanged; no new copy or component.
- **Code:** the classifying readers use `CalibrationRepository.loadTorchless()`; the live continuous fallback and the calibration screen keep `load()`.
- **Learner impact:** a Learner whose only calibration was saved with the torch on gets no saved calibration in those readers, and Recognize asks for calibration. Calibration opened from a Quick Scan review or from Settings still starts with the torch on, so with no torch-off calibration kept, one saved with that default is read only by the live fallback while the torch is lit, and by the calibration screen.
- **Sprint status:** `issue-499-deferred-net-hidden-short-landscape` closed.
- **Release levels:** unchanged.

## 3. Recommended approach

**Direct adjustment.** Effort low. Risk: nothing here was checked on an emulator, a physical device or a real camera.

## 4. Detailed change proposals

Amendments carry the tag `SCP 2026-12-03 po-torch-readers`.

| Document and place | Before | After |
| --- | --- | --- |
| `ARCHITECTURE-SPINE.md`, AD-9 saved-calibration torch rule | Quick Scan's review and retakes, the hand-over and Case capture classify with the latest calibration without comparing its tag | They classify only with the torch-less one; the latest is read only by the live fallback and the calibration screen |
| `ARCHITECTURE-SPINE.md`, AD-10 Color Calibration rows | `load()` used by every reader but the Guided Scan and the partial Quick Check | `loadTorchless()` for every classifying reader; `load()` for the live fallback and the calibration screen |
| `EXPERIENCE.md`, Color Calibration row | "Quick Scan (its hand-over included) and Recognize use calibrations as before"; "Quick Scan and Recognize read the latest saved calibration" | Both sentences superseded in place by decision 1 and the two implementation choices |
| `EXPERIENCE.md`, Recognize capture row | "Colors come from the saved Color Calibration; without one, calibration runs once first." | Never a torch-on one; calibration runs first with no usable torch-off one, torch off, and again after a torch-on save |
| `EXPERIENCE.md`, Quick Scan capture row | No exception recorded | Decision 2 |
| `epics.md`, Story 10.4, rescan criterion | Names only the Guided Scan and the partial Quick Check | Adds decision 1 |
| `epics.md`, Story 10.21, torch criterion | The round-one annotation says Quick Scan and Case capture "are unchanged" | A dated annotation supersedes that for Case capture and Quick Scan's review, retakes and hand-over |
| `epics.md`, Story 11.3, "no saved Color Calibration" criterion | Says nothing of torch-on calibrations | A torch-on one never counts; with no usable torch-off one calibration runs, with the two implementation choices |
| `sprint-status.yaml`, `issue-499-deferred-net-hidden-short-landscape` | open | done, with the resolution |

## 5. Implementation handoff

**Minor.** Developer agent: ship the code with these edits. Success: the acceptance criteria of the spec above pass.
