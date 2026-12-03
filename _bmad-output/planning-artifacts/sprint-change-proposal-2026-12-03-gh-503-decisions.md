# Sprint Change Proposal: product-owner decisions on the GitHub #503 follow-ups

Date: 2026-12-03 · Mode: Batch, unattended · Status: **APPROVED by the product owner on 2026-12-03** · Scope: Minor (one string, planning notes and tracking)

## 1. Issue summary

The work for GitHub #503 (small fixes and missing tests in practice, Quick Check, entry level and solution styles) changed some earlier planning decisions. Its review (gate on branch `fix/issue-503-practice-and-styles`) asked the product owner to confirm them.

## 2. Impact analysis

- **Epics:** notes on Stories 14.1, 14.2 and 15.3. No story added, removed or re-ordered.
- **UX:** `EXPERIENCE.md` rows Learn, Solution Playback, Physical controls and Entry level.
- **PRD, architecture:** no change. No requirement names these behaviors, and AD-3 (revision echo) still holds: a re-issued build is a new Effect and the old result is discarded.
- **Code:** one learner string in `en.json` and its tests.

## 3. Recommended approach

Direct adjustment: record the decisions and reword one hint. Low effort and risk.

## 4. Decisions (product owner, 2026-12-03)

| # | Before | Decision |
|---|---|---|
| 1 | Story 14.1 spec: the *Faster last layer* summary row keeps its mastery status | Accepted: it reads *Skipped* when not completed and both 2-look Stages are skipped |
| 2 | Story 15.3 answer 3: a method solution is kept per input state | Accepted: the cache key also includes the set of preferred Algorithms |
| 3 | Story 15.3 spec: a mode switch cancels a pending build | Accepted: the mode switch re-issues the pending build |
| 4 | A Lesson Checkpoint resumed even if its Stage had since been skipped | Accepted: Lessons of since-skipped Stages (by choice, check or Placement) are not reopened; nothing is deleted |
| 5 | Story 14.1 spec: picker copy never depends on existing progress | Accepted: "Starting the check ends your open lesson." |
| 6 | Second locked-style hint "Close and solve your cube again to change style" | Reworded to exactly "To change style, close and start a new solve." |
| 7 | Epic 14 retro item 226: test *I did something else* and the mismatch ladder inside Algorithm practice (the controls do not exist) | **Not planned** |

Decision 7 does not close GitHub #503: the real-cube playback check is still owed.

## 5. Tracking

`sprint-status.yaml`: `epic-14-retro-item-226-add-an-algorithm-practice-test-that-driv`, `issue-503-deferred-playback-no-something-else` (both not planned) and `issue-503-deferred-skipped-lesson-not-resumed` (reach accepted) read `done` with the decision in `resolution`. The tooling has no "not planned" status.

## 6. Implementation handoff

Minor: Developer agent, on the #503 branch (`Refs #503`). Success: `spotlessCheck build` and `sprint_plan.py validate` pass.
