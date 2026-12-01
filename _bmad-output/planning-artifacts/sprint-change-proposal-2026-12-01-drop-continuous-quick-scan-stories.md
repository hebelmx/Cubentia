# Sprint Change Proposal: close the open continuous Quick Scan stories (10.33, 10.36, 10.37 done; 10.38 dropped)

Date: 2026-12-01 · Mode: Batch · Status: **APPROVED by the product owner on 2026-12-01 (decisions in section 6)** · Scope: Moderate (backlog and tracking only, no code)

## 1. Issue summary

On 2026-12-01 the product owner paused continuous Quick Scan work. It works under some conditions and is slower than Guided Scan; whether it ships to the beta as it is, is squashed, or is replaced by a new scan is still undecided. Four stories are still open in epic 10 and will not be worked as written (three are closed as done, one is dropped, see section 3):

| Story | Sprint status | Title |
|---|---|---|
| 10.33 | backlog | Physical-device matrix and the PO BETA call |
| 10.36 | backlog | Record new scrambles, analyse them, improve continuous Quick Scan |
| 10.37 | in-progress | Detection, lattice fitting and tracking enhancements |
| 10.38 | backlog | Keep Quick Scan consistent after an early layer turn |

Part of their scope was delivered, but outside the story flow (see section 4). The GitHub issues #488, #473, #451, #449, #412, #405 and #391 were closed as not planned today; #482, #399 and #248 stay open.

## 2. Impact analysis

- **Epic 10:** its other stories are done. With these four out, epic 10 can be `done`.
- **Epic 12 (release):** story 12.18 (settle every open action item before the camera release) carries the open action items below. Story 12.5 is unaffected.
- **PRD, architecture, UX:** no requirement changes. FR-22 (continuous Quick Scan) keeps its text; the flag `QUICK_SCAN` and its level are not touched by this proposal (see question 1).
- **Code and release:** none. Nothing is removed from the app.
- **Open question this proposal cannot answer alone:** action item `scp-2026-11-24-quick-scan-raise-preconditions` says Quick Scan is raised to BETA in `0.11.0` only after stories 10.30 to 10.33 are done. Closing 10.33 without its matrix means that precondition cannot be met as written; resolved by the PO waiver in section 6.

## 3. Recommended approach

**Direct adjustment, tracking only.** The sprint tooling has no `dropped` status (stories: backlog to done; action items: open, in-progress, done). Following the repository's own precedent (action items closed as `done` with "superseded by SCP ..." in their text), the stories are handled so no one can read "dropped" as "delivered":

1. **Stories 10.33, 10.36 and 10.37 are closed as `done`** (PO decision: most of their scope was built between 2026-11-30 and 2026-12-01, just not following the stories). Each keeps its text in `epics.md` with a one-line note saying what was and was not delivered (section 4). Sprint status: all three `done`, `epic-10: done`.
2. **Story 10.38 is dropped** (nothing was built). In `epics.md` it moves, unchanged, under `## Dropped stories (SCP 2026-12-01 ...)` as a bold line (the tooling does not track it), and its key leaves `sprint-status.yaml`.
3. The 15 bucket A action items and the BETA precondition item are closed as `done` with the reason in their text.
4. The other 48 open continuous-Quick-Scan action items stay open (bucket B).

Effort: small, one docs PR. Risk: low; the history stays in git and in the section kept in `epics.md`.

## 4. What each dropped story delivered (record)

| Story | Delivered outside the story flow | Not delivered |
|---|---|---|
| 10.33 | Per-stage timings (#406) and debug overlays (#409, #414); 44 recorded sessions and the wrap-up in `docs/handoff-quick-scan-wrapup-2026-12-01.md` | The 20-scan matrix on three devices, the evidence report `docs/evidence/10-33/continuous-quick-scan-beta.md`, the BETA call |
| 10.36 | Device recordings of known scrambles on both devices (16 + 6 + 3 sessions, `docs/evidence/quick-scan-2026-12/`); exposure metering on the cube and focus off (#477, PR #485); partial balanced solve (#405); debug peak points (#480, PR #483); debug exposure offset (#473 step 2, PR #489) | `docs/evidence/10-36/analysis.md` as specified; the PO call |
| 10.37 | Frame-interval scaling disabled pending re-validation (#471, #412 work); B1 white-glare fix | E4, E5, E6, E9, E11 as written; the S1 to S7 gate |
| 10.38 | Nothing (issue #449 had a triage plan only) | All of it |

## 5. Action items

**Bucket A, close as superseded (15, applied):** these only exist to feed the dropped stories or are tied to issues closed as not planned.
`epic-10-deferred-10.32-device-findings-for-10-33`, `epic-10-deferred-10.32-no-cube-metering` (metering delivered by #477), `epic-10-deferred-10.34-lenovo-device-gate`, `issue-397-deferred-short-frame-device-check`, `issue-403-deferred-skipped-frame-device-check`, `issue-409-deferred-device-alignment-screenshot`, `issue-409-deferred-use-in-10-33-matrix`, `issue-414-deferred-use-in-413-and-10-33`, `issue-415-deferred-device-before-after`, `gh-412-revalidate-frame-interval-scaling`, `gh-405-verify-partial-balanced-solve`, `gh-473-low-saturation-stickers`, `issue-477-deferred-hold-before-exposure-settles`, `issue-477-deferred-clutter-fit-stretches-region`, `issue-477-deferred-lenovo-stuck-scan`.

**Bucket B, stay open (48):** code-hygiene and test items about code that stays in the app (detector `close()`, analyzer error backstop, mapper cell freeze, test gaps, parity tooling, tiny-window layout, TalkBack, release build gates). They are not about the dropped scope, so closing them would hide real defects. They remain for story 12.18 to triage.

**Not touched here:** `scp-2026-11-24-quick-scan-raise-preconditions` (question 1).

## 6. Decisions (product owner, 2026-12-01)

1. **QUICK_SCAN stays on and is labelled BETA** to collect field feedback: it works now but is not very reliable; the plan is to gather more failing cases by hand, collect more training data, and improve it over the coming months. `scp-2026-11-24-quick-scan-raise-preconditions` is closed as a PO waiver. This matches the live 0.11.0 store description, which already marks Quick Scan beta.
2. **Bucket B:** not changed by the product owner's answer, so it stays open (the recommendation).
3. **Wording:** stories 10.33, 10.36 and 10.37 are marked `done` rather than dropped; only 10.38 is dropped.

## 7. Implementation handoff

Moderate scope: a Developer agent applies sections 3 and 5 after approval, in one docs PR (`Refs` only; the stories carry no GitHub issue that is still open), and runs `sprint_plan.py validate`. Success: validation passes, epic 10 reads `done`, 10.38 no longer appears in `sprint-status.yaml`, and the 15 items read `done` with the supersede note.
