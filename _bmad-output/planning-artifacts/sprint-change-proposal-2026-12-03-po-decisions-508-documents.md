# Sprint Change Proposal: product-owner document corrections (GitHub #508)

Date: 2026-12-03 · Mode: Batch, unattended · Status: **approved by the product owner on 2026-12-03** for exactly the corrections below · Scope: Minor (documents and one BMAD override; no source code)

## 1. Issue summary

Story 12.18 (release triage) left a set of GitHub #508 items that need only a document edit: planning documents that no longer say what the app does, two stale release records and one stale spec. On 2026-12-03 the product owner approved correcting them.

## 2. Impact analysis

- **Epics and stories:** none added, removed, re-ordered or re-worded.
- **PRD:** no change.
- **UX:** `EXPERIENCE.md` (shared Quick Check result card, Discard destination, Re-placement row, Flow 10) and `DESIGN.md` (update-cue ring, editor face tabs).
- **Architecture:** AD-9 and the Ownership Matrix (torch rule, run-scan colors).
- **Other:** `docs/release-gates-v1.0.md`, an annotation in `docs/evidence/release-device-session/README.md`, `spec-11-3`, `_bmad/custom/`.
- **MVP:** unaffected.

Checklist: 1.1-1.3, 2.1, 3.1-3.4, 4.4, 5.1-5.5 done; 2.2-2.5, 4.2, 4.3 and 6.4 (epic changes) not applicable; 6.4 action-item records updated; 6.1-6.3 and 6.5 covered by this proposal and the approval above.

## 3. Recommended approach

Direct adjustment (effort low, risk low). Behaviour statements describe the code on `main` at `08137b9a`; where a decision changes behaviour that is not built yet, the text says so.

## 4. Detailed change proposals

| Action item | Artefact | Before | After |
|---|---|---|---|
| `epic-10-deferred-10.29-experience-md-shared-card` | `EXPERIENCE.md` Component Patterns | no entry for the shared card | new row *Quick Check result card* (Story 10.29 as built) |
| `e9-restore-torch-rule-in-ad-9` | AD-9 | no torch rule (removed by SCP 2026-11-24) | *Saved-calibration torch rule*, with the readers as of #501 (PR #533) |
| `issue-172-deferred-ad9-run-scan-reference-note` | AD-9, Ownership Matrix | run-scan colors not recorded | AD-9 bullet and a matrix row: memory only, written by `SessionHost.dispatch` |
| `issue-252-deferred-flow10-already-reached-wording` | `EXPERIENCE.md` Flow 10 steps 3-4, *Re-placement* | "Start at *First-layer corners*?", he accepts | "You've already reached *First-layer corners*.", *Open Stage*, no write; the *Re-placement* row also records that, as built, a *Cube fundamentals* suggestion reads "already reached" whether or not it was passed |
| `issue-253-deferred-design-md-cue-ring-wording` | `DESIGN.md` Sticker review net | `cubie-body` ring; tabs and hold bands not told apart by layout | ring in the sticker's glyph ink; status strip above the full net; hold bands in the one-face layout only (PO 2026-11-20) |
| `issue-325-deferred-find-my-place-discard-lands-stage-list` | `EXPERIENCE.md` Scan viewfinder | *Discard* returns to *Find my place* | returns to the Learn Stage list; the sheet is not reopened (app behaviour kept) |
| `issue-314-deferred-release-docs-old-300s-limit` | release gates, gate 3; device-session record | fixed 300 s limit, #314 open | tiered limit 900 / 600 / 600 s (top tier unmeasured, PR #534); the 2026-11-23 record annotated only |
| `epic-11-retro-item-106-prune-spec-11-3-stale-placement-save-fai` | `spec-11-3`; `_bmad/custom/bmad-build.toml`, `bmad-build-auto.toml` | stale Placement save-failure deferral; no pruning rule | lines pruned (fixed in `cf8306a`); rule added as a persistent fact of both build workflows |

The architecture changes went through a `bmad-architecture` update with its reviewer gate (`reviews/*-torch-runscan-2026-12-03.md`). The gate's wording findings were applied.

## 5. Tracking

`sprint-status.yaml`: the eight action items above get a resolution. Not part of this change: the product decisions of 2026-12-03 that need code (including `issue-252-deferred-stage1-already-reached-copy` and the Unknown-after-mismatch actions; `EXPERIENCE.md` records only how both behave today and marks the change as to be built).

Observed, not decided: Quick Scan's review (when the scan's own six centres are not valid), its face-by-face hand-over and Case capture classify with the latest saved calibration without comparing its torch tag. AD-9 now says so.

## 6. Implementation handoff

Minor: branch `docs/po-decisions-508-documents`. Success: `sprint_plan.py validate` and the spine lint pass. GitHub #508 holds other items, so it stays open (`Refs #508`).
