---
title: 'GitHub #507: colour-blind glyph letters are never spoken'
type: 'bugfix'
created: '2026-12-09'
status: 'done'
route: 'oneshot'
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** `StickerGlyph` (`app/src/main/kotlin/dev/cubentia/app/render/StickerGlyph.kt`) is a plain `Text`, so outside the review net (silenced in 12.18 pass 3) its letter W Y R O G B stays in the semantics tree: the scan prompt swatch exposes a bare "W" node, the 2D net and recognition diagram stickers expose one per sticker, and the editor palette swatch merges its letter into "White" (action item `issue-507-deferred-talkback-glyph-letters`).

**Approach:** Make the glyph decorative at its source: `StickerGlyph` clears its own semantics, so every call site (present and future) draws the letter but never exposes it; callers may still add a test tag through `modifier`. Colour descriptions stay as each site has them today (editor swatch "White", recognition diagram description, scan prompt text naming the colour); no new Learner text.

</frozen-after-approval>

## Implementation Notes

- `StickerGlyph` appends `clearAndSetSemantics { getTextLayoutResult { … } }` after the caller's modifier: the letter leaves the
  tree (alone and merged), the caller's test tag stays, and the text layout stays reachable for overflow and style checks
  (TalkBack does not read it). `SilentGlyph` (review net) keeps its own clearing; it is now redundant but harmless.
- Call sites checked: scan prompt `Swatch` (GuidedScanScreen) and the 2D net sticker exposed a bare letter; the recognition
  diagram (merged, described) and the editor palette swatch (clickable, described "White") merged it in; quick scan tiles,
  paint chip and the review net were already silent. No description added or changed; no new Learner text.
- Editor swatch glyph tagged `swatch:<COLOR>:glyph` for tests. Tests changed: `ManualCubeEditorTest` (0 letters, tag present,
  swatch description is the colour name), `ManualCubeEditorCompactTest` (glyph by tag), `AlgorithmTileTest` (glyphs counted by
  text layout; diagram node has no Text). New `StickerGlyphSemanticsTest`.
- Not done: TalkBack speech on a device. Emulator speech is "emulator only" under the PO's 2026-12-03 rule, so the real
  TalkBack pass stays with the PO.
- Verification (after review patches): `./gradlew spotlessCheck :app:lintDebug :app:testDebugUnitTest` BUILD SUCCESSFUL, 2154
  tests, 0 failures; `./gradlew detekt` (advisory in CI) reports nothing in the changed files. First pass had failed
  `AlgorithmTileTest` (2 tests counted glyph Text nodes in the recognition diagram, which proved the leak); they now count
  glyphs by text layout and assert the diagram node has no Text.
- Review patch: `SeenStrip.kt` (Lesson "what I saw" strip) drew its glyph as a raw `Text` beside the described sticker, so
  TalkBack could focus a bare letter; it is now `clearAndSetSemantics { testTag = "seen:glyph" }`. No test drives SeenStrip
  with glyphs on (it needs a session with a partial observation).


## Review Triage Log

Blind Hunter only (one-shot route).

- Net2D and scan-prompt swatch now silent, no description -- scan swatch: false, the prompt text beside it names the colour(s). 2D net: medium, pre-existing: with glyphs off the net stickers never had a description, the letter was a glyphs-on accident; giving the net a spoken description is new UX, deferred.
- No test per call site; "bare" node unasserted -- low; patched the bare-node assertion. Per-site tests rejected: the fix is at the source, and quick-scan tiles and the paint chip were already cleared by their parents.
- Editor tests no longer prove which letter a swatch draws -- low; patched, the compact test reads the glyph's text layout.
- `SilentGlyph` duplicates the clearing -- low; patched, it now only adds the test tag.
- Tracking records not updated -- sprint item: patched in this commit. EXPERIENCE.md glyph wording: deferred (bmad-ux).
- Spec status / verification loose -- patched, full suite re-run after the patches.
- Semantics and layout lambdas rebuilt on every recomposition -- low; patched with `remember`.
- Diagram Text assertion inside the colour loop -- low; patched, moved out.
- `glyphCount` may undercount silently -- false: every use asserts an exact count, so an undercount fails.
- `SeenStrip` draws a raw-`Text` glyph -- medium; patched (see Implementation Notes).
