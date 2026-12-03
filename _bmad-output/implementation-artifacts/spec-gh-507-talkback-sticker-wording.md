---
title: 'GitHub #507: one TalkBack sentence order for set and unset stickers'
type: 'bugfix'
created: '2026-12-03'
status: 'done'
baseline_revision: '86d816da1a2b6a4bc115f0414a9aea17cd2c9782'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: []
deferred:
  - summary: >-
      With Color-blind glyphs on, TalkBack also speaks the glyph letter after a set sticker ("capital R") and reads the fixed centre as only "capital W".
    evidence: |-
      docs/evidence/gh-507-wording/speech/glyphs-on.txt (steps 11 and 13). The Code Map's "the set sticker glyph is already silent" holds only with glyphs off. Not changed: this spec excludes the set sticker.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/editor/StickerReviewNet.kt (StickerGlyph call sites)
    severity: medium
  - summary: >-
      Other color-blind glyph sites (editor palette swatches, paint mode, recognition diagram, 2D net) may speak their letter too.
    evidence: |-
      Unverified: ManualCubeEditor.kt Swatch draws StickerGlyph inside a clickable node. Settled by focusing each with TalkBack and Color-blind glyphs on.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/editor/ManualCubeEditor.kt (Swatch) and other StickerGlyph call sites
    severity: medium (unverified)
  - summary: >-
      It is not established that the glyph is why the fixed centre sticker reads only "capital W".
    evidence: |-
      Unverified: no glyphs-off capture focuses the centre. Settled by that capture.
    location: >-
      docs/evidence/gh-507-wording/speech/glyphs-on.txt
    severity: medium (unverified)
  - summary: >-
      Scan review's Selected line reads set and blank stickers in two shapes ("Selected: White sticker, up face, position 1" against "Up face, position 4, needs a color").
    evidence: |-
      ScanReviewScreen.kt SelectedStickerLine; EXPERIENCE.md Accessibility specifies the blank form. Outside the tracked seeded-editor item.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/scan/ScanReviewScreen.kt
    severity: low
---

<intent-contract>

## Intent

**Problem:** In the seeded Manual Cube Editor TalkBack reads an unset sticker as "Up sticker 1, not set" and a set one as "White sticker, up face, position 1", and speaks the blank well's "?" glyph as "Question mark" (GitHub #507 item `issue-321-deferred-talkback-face-naming`, evidence `docs/evidence/gh-507/speech/321-face-naming.txt`).

**Approach:** Product owner decision 2026-12-03: set and unset stickers use the same sentence order, so unset reads "Not set sticker, {face} face, position {position}" (the set sentence with "Not set" where the colour goes, as recommended in `docs/evidence/gh-507/README.md`), and the "?" glyph is drawn but no longer exposed to accessibility. Record the changed planning decision through bmad-correct-course, and prove the speech with TalkBack on an emulator.

## Boundaries & Constraints

**Always:** the changed string stays in `en.json` under key `msg.editor.sticker-not-set`; the face word is the same lower-case word the set sentence uses (`FACE_NAMES`); the "?" stays visible with its current size and colour; the "Selected: {sticker}" line follows the same sentence; scan review's blank sticker keeps "Blank sticker, {face} face, position {position}" and "Color needed".

**Never:** no new Learner text in `strings.xml`; no change to the set sticker sentence, face tabs, or any other screen's wording; no hand edit of `prd.md`, `ARCHITECTURE-SPINE.md`, `.memlog.md`, `_bmad/`, `.claude/skills/`; no physical devices; no push or PR.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Unset sticker | Seeded editor, Right face position 1 | Description "Not set sticker, right face, position 1"; no "?" semantics node | No error expected |
| Selected unset | Same, selected | "Selected: Not set sticker, right face, position 1" | No error expected |
| Set sticker | White, up face, position 1 | Unchanged: "White sticker, up face, position 1" | No error expected |
| Scan review blank | Unread sticker in review | Description and "Color needed" unchanged; no "?" semantics node | No error expected |

</intent-contract>

## Code Map

- `core/domain/src/main/resources/content/strings/en.json:813` -- `msg.editor.sticker-not-set` = "{face} sticker {position}, not set".
- `app/src/main/kotlin/dev/cubentia/app/ui/editor/StickerReviewNet.kt:353-373` -- sticker description; picks `FACE_LABELS` (capitalized tab labels) for the editor blank, with a comment saying so. `:437-444` draws the blank "?" via `StickerLabel` (a plain `Text`, so TalkBack reads it). The net is shared with scan review. KDoc `:~225` describes `blankDescriptionKey`.
- `app/src/main/kotlin/dev/cubentia/app/ui/editor/ManualCubeEditor.kt:572-590` -- `SelectedStickerLine` builds the unset line with `FACE_LABELS`; `FACE_LABELS` (`:95`) stays used by tabs.
- `app/src/main/kotlin/dev/cubentia/app/render/StickerGlyph.kt:39` -- `StickerLabel(text, color, cell, modifier, maxSize)`; the set sticker glyph is already silent.
- Tests: `app/src/test/.../ui/editor/ManualCubeEditorTest.kt:~976-993` (asserts "Right sticker 1, not set" and `hasText("?")` child); `app/src/test/.../ui/scan/ScanReviewScreenTest.kt:~814,~855` (find the blank "?" child by text and measure its bounds); `app/src/testDebug/.../SolveFromScanRouteTest.kt:251` (asserts "Up sticker N, not set"). Silencing with `clearAndSetSemantics` removes the Text semantics, so these tests need a test tag (follow the `sticker:$index:glyph` / `sticker:$index:cue` tag pattern) instead of `hasText("?")`.
- Planning text to change via correct-course: `_bmad-output/planning-artifacts/epics.md:873` (Story 3.5 unset-sticker AC), `.../ux-designs/ux-RubikXplorer-2026-10-29/EXPERIENCE.md:141` ('read by TalkBack as "not set"'). Previous SCP format: `sprint-change-proposal-2026-12-03-gh-503-decisions.md`; memlog appended with `uv run _bmad/scripts/memlog.py append`.
- `_bmad-output/implementation-artifacts/sprint-status.yaml:2756` -- the tracked item.
- Emulator: AVD `GalaxyS24FE_API36`, headless, `-port 5580`; physical devices are attached to adb, so every adb call uses `-s emulator-5580`.

## Tasks & Acceptance

**Execution:**
- `core/domain/src/main/resources/content/strings/en.json` -- set `msg.editor.sticker-not-set` to "Not set sticker, {face} face, position {position}" -- same order as the set sentence.
- `app/src/main/kotlin/dev/cubentia/app/ui/editor/StickerReviewNet.kt` -- use `FACE_NAMES` for both blank keys; clear the blank "?" label's semantics, keeping a test tag; fix comment/KDoc.
- `app/src/main/kotlin/dev/cubentia/app/ui/editor/ManualCubeEditor.kt` -- unset selected line uses `FACE_NAMES`.
- the three test files -- update expected strings, locate the "?" by tag, assert it exposes no text; cover the matrix.
- planning docs -- Sprint Change Proposal `sprint-change-proposal-2026-12-03-gh-507-wording.md` plus the minimal `epics.md` and `EXPERIENCE.md` edits and memlog entry (product owner, 2026-12-03).
- `docs/evidence/gh-507-wording/` -- TalkBack speech capture and short README.

**Acceptance Criteria:**
- Given a scan-seeded editor with TalkBack on, when focus lands on an unset sticker, then it speaks "Not set sticker, <face> face, position <n>" and never "Question mark".
- Given the same editor after painting that sticker, when focus lands on it, then it speaks "<Colour> sticker, <face> face, position <n>".
- Given the change, when `./gradlew --no-daemon spotlessCheck build` runs, then it passes.

## Spec Change Log

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 19 findings — high 0, medium 1, low 14, false 1, maybe-false 3
- findings:
  - `[low]` `[patch]` (blind) Tests no longer proved the "?" is drawn — both blank tests now assert the laid-out text is "?".
  - `[maybe-false]` `[defer]` (blind) Glyph deferral too narrow (swatches, other sites) — settled by TalkBack focus on those sites; deferred and added to the action item.
  - `[low]` `[reject]` (blind) Code Map says the set glyph is already silent — the fix edits this spec; the correction is in `deferred`.
  - `[low]` `[patch]` (blind) Gaps untracked and stale branch name in the resolution — branch name removed; no item for physical TalkBack, since the product owner accepts emulator TalkBack for the color editor.
  - `[low]` `[reject]` (blind) Scan review silencing recorded only in an Editor row — that row is "Editor, Scan review" and names Scan review's blank; the SCP records it too.
  - `[low]` `[patch]` (blind) SCP tracking omitted the new action item — section 5 lists both open items.
  - `[low]` `[patch]` (blind) `last_updated` not bumped — bumped.
  - `[low]` `[patch]` (blind) No pointer between old and new evidence — new README links the baseline; the old README stays as a historical record.
  - `[low]` `[patch]` (blind) Tested build not identified — README names commit `b8b1e95b` as the product code captured.
  - `[maybe-false]` `[defer]` (blind) No glyphs-off control for the centre sticker — settled by that capture; noted in README and deferred.
  - `[low]` `[reject]` (blind) Test support adds production semantics code — Editor and Scan review share the one composable; a different measurement seam is more than a direct correction.
  - `[low]` `[patch]` (verification-gap) The visible "?" was unpinned — same fix as the first row.
  - `[low]` `[defer]` (intent-alignment) Scan review's Selected line has two shapes — pre-existing; action item added.
  - `[medium]` `[defer]` (intent-alignment) With glyphs on a set sticker also speaks its letter — pre-existing, shown in `speech/glyphs-on.txt`.
  - `[maybe-false]` `[reject]` (intent-alignment) The certainty chip's "?" may be spoken — settled by TalkBack on the chip; if true it is low and outside the sticker item.
  - `[low]` `[patch]` (intent-alignment) Exact string and Scan review scope attributed to the product owner — planning text and memlog now separate the decision from the implementation choices; this spec's intent contract is left as written.
  - `[low]` `[reject]` (intent-alignment) Set and unset sentences live in two files — tests pin both; moving the set sentence is beyond a direct correction.
  - `[low]` `[patch]` (intent-alignment) Evidence did not name port or shutdown — README states both.
  - `[false]` `[reject]` (intent-alignment) The diff cannot show correct-course ran or the build passed — the SCP exists and the build was rerun after the patches and passed.

## Design Notes

"Not set sticker, up face, position 1" mirrors "White sticker, up face, position 1": state or colour first, then face, then position.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL.

**Manual checks (if no CLI):**
- TalkBack utterances from logcat on `emulator-5580` for an unset sticker, a painted sticker and the "Selected:" line.

## Auto Run Result

Status: done (2026-12-03)

**Summary:** unset stickers and the *Selected:* line read "Not set sticker, {face} face, position {n}", the set sticker's order; the blank "?" is drawn with its semantics cleared. The product owner decided the shared order and no spoken "Question mark"; the exact string and covering Scan review's blank are implementation choices.

**Files changed:**
- `en.json` -- new unset sentence.
- `StickerReviewNet.kt`, `ManualCubeEditor.kt` -- lower-case face name; silent blank "?".
- `StickerGlyph.kt` -- `onTextLayout` passthrough so the silent label can still be measured.
- `ManualCubeEditorTest.kt`, `ScanReviewScreenTest.kt`, `SolveFromScanRouteTest.kt` -- new expectations.
- SCP `gh-507-wording`, `epics.md`, `EXPERIENCE.md`, UX memlog, `sprint-status.yaml` -- planning and tracking.
- `docs/evidence/gh-507-wording/` -- TalkBack speech, screenshots, README.

**Review:** 4 patched entries, all low (the "?" assertion; attribution; tracking; evidence README). Deferred: see frontmatter. Rejected findings and reasons: see the Review Triage Log. Follow-up review recommended: no.

**Verification:** `./gradlew --no-daemon spotlessCheck build` passed after the patches. TalkBack on a headless `emulator-5580` (shut down) in `docs/evidence/gh-507-wording/`.

**Residual risks:** with Color-blind glyphs on, glyph letters are still spoken; Scan review's blank was not captured with TalkBack; no physical device (Samsung TalkBack).
