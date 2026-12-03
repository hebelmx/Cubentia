# Sprint Change Proposal: one TalkBack sentence order for set and unset stickers (GitHub #507)

Date: 2026-12-03 · Mode: Batch, unattended · Status: **APPROVED by the product owner on 2026-12-03** · Scope: Minor (one string, one silenced glyph, planning text)

## 1. Issue summary

In the Manual Cube Editor seeded from a Solve-tab scan (Story 10.15, #321), TalkBack named stickers two ways: an unset one as "Up sticker 1, not set" and a set one as "White sticker, up face, position 1". It also read the blank well's "?" as "Question mark". This is the GitHub #507 item `issue-321-deferred-talkback-face-naming`; emulator speech is in `docs/evidence/gh-507/speech/321-face-naming.txt`.

## 2. Impact analysis

- **Epics:** one acceptance criterion of Story 3.5 (unset sticker speech). No story added, removed or re-ordered.
- **UX:** `EXPERIENCE.md` row *Invalid entered state*. `DESIGN.md` is unchanged: the blank well looks the same.
- **PRD, architecture:** no change. Neither sets this sentence.
- **Code:** `msg.editor.sticker-not-set` in `en.json`; the face word in the editor net and the *Selected:* line; the "?" label's semantics (shared by the Editor and Scan review); tests.
- **MVP:** unaffected.

## 3. Recommended approach

Direct adjustment (effort low, risk low). No rollback and no scope review.

## 4. Detailed change proposals (product owner, 2026-12-03)

| Artefact | Before | After |
|---|---|---|
| Story 3.5 AC, `EXPERIENCE.md`, `msg.editor.sticker-not-set` | "{face} sticker {n}, not set", face as on the tabs ("Up") | "Not set sticker, {face} face, position {n}", face as in the set sentence ("up") |
| Blank well "?" (Editor and Scan review) | Drawn and read as "Question mark" | Drawn, not exposed to accessibility |

Unchanged: the set sticker sentence, the face tabs, and Scan review's "Blank sticker, {face} face, position {n}" with "Color needed".

## 5. Tracking

`sprint-status.yaml`: `issue-321-deferred-talkback-face-naming` records the decision. No epic or story entry changes. GitHub #507 holds other items, so it stays open (`Refs #507`).

## 6. Implementation handoff

Minor: Developer agent, branch `fix/issue-507-talkback-sticker-wording`. Success: `spotlessCheck build` and `sprint_plan.py validate` pass, and TalkBack on an emulator speaks the new sentence with no "Question mark" (`docs/evidence/gh-507-wording/`).
