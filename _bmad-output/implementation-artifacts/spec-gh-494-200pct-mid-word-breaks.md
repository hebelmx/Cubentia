---
title: 'GH #494: no mid-word breaks in the Learn stage header, Library title and tab row at 200% font'
type: 'bugfix'
created: '2026-12-02'
status: 'done'
baseline_revision: '402c5276612dd936e666369ea9d33d5718f1e4bb'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: []
deferred:
  - summary: >-
      Learn Stage list rows still break "Cube fundamentals" inside the word on a 384 dp portrait screen at 200% font.
    evidence: |-
      docs/evidence/gh-494/after-portrait-learn.png shows "fundame / ntals"; StageRow keeps a weight(1f) title beside StageStatusBadge. FasterLastLayerRow has the same shape (not observed breaking).
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/shell/LearnScreen.kt StageRow
    severity: medium
  - summary: >-
      You tab Stage rows break "Cube fundamentals" inside the word on the Galaxy S24 FE in portrait at 200% font.
    evidence: |-
      docs/evidence/12-18/pass2/screens/sheet-galaxy-s24fe-font2.0.png, dark portrait row, You tab shows "fundamental / s"; YouScreen keeps a weight(1f) title beside StageStatusBadge.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/shell/YouScreen.kt
    severity: medium
  - summary: >-
      On a 320 dp portrait screen at 200% font the "Library" tab label breaks inside the word.
    evidence: |-
      GH #558 added the 320 dp runs of NarrowPortraitWordBreakTest and fixed the Stage header, Learn top bar and Recognize case breaks they found; the tab row is not asserted there. TalkBack order of the stacked header is not asserted.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/shell/AppShell.kt NavigationBar
    severity: low
---

<intent-contract>

## Intent

**Problem:** On a narrow portrait phone (Galaxy S24 FE, 1080 px at 450 dpi, 384 dp) at 200% system font, the Learn Stage detail header breaks "Cube fundamentals" as "fundam / entals" and the Library title breaks as "Librar / y", because each title only gets the width left beside a trailing item.

**Approach:** When a title's longest word does not fit beside its trailing item (Stage status badge, *Recognize case* button), place the trailing item below the title so the title gets the room; keep today's side-by-side layout whenever the longest word fits. Cover narrow portrait at 200% with a JVM Compose test and emulator screenshots.

## Boundaries & Constraints

**Always:** No word in the Stage detail header, the Library title or the tab row breaks inside a word at 200% font in portrait. The tab row is the bottom navigation bar; the Learn tab's top bar (heading and *Find my place*) is verified too. Existing test tags, heading semantics, reading order (back, title, status) and text styles stay. The Product owner accepts emulator evidence (AVD GalaxyS24FE_API36, 1080x2340 at 450 dpi) for this layout issue.

**Never:** No shrinking, capping, truncating or hyphenating text; no new Learner text; no changes to other screens or rows (Stage list rows, Lesson rows, chips, tiles); no new dependency or module.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Narrow, large type | 384 dp portrait, font 2.0, every Course and 2-look Stage header, every status | Title words stay whole; badge moves below the title when needed | No error expected |
| Library with Recognize | 384 dp, font 2.0, Recognize shown, with and without BETA | "Library" on one line; button below it, still tappable | No error expected |
| Room available | 384 dp at font 1.0, or landscape | Trailing item stays beside the title, as today | No error expected |
| No trailing item | Library without Recognize | Title takes the full width | No error expected |
| Tab row | 384 dp, font 2.0 | Each of Learn, Solve, Library, You on one line | No error expected |

</intent-contract>

## Code Map

- `app/src/main/kotlin/dev/cubentia/app/ui/shell/LearnScreen.kt` -- `StageDetailScreen` header Row: close `IconButton`, weight(1f) title Row (`stageDetail:title`, number + title), `StageStatusBadge`. This is the broken header. `TwoLookLockedContent` has the same header shape ("Faster last layer" + Locked badge). `StageListContent` top bar `learn:topBar`.
- `app/src/main/kotlin/dev/cubentia/app/ui/library/LibraryScreen.kt` -- title Row: heading Text weight(1f) `headlineLarge` beside optional Recognize `OutlinedButton` (`library:recognize`, optional BETA label).
- `app/src/main/kotlin/dev/cubentia/app/ui/components/` -- home for a small shared composable.
- `app/src/main/kotlin/dev/cubentia/app/ui/shell/AppShell.kt` -- `nav:bar` `NavigationBar` (about line 1167). Read-only unless the test shows a mid-word break.
- `app/src/test/kotlin/dev/cubentia/app/ui/a11y/DynamicType200Test.kt` -- existing 200% audit at w360dp; does not check word breaks. `ScreenAudit.kt` has the `fontScale200` helper.
- `app/src/test/kotlin/dev/cubentia/app/ui/library/LibraryScreenTest.kt` -- shows how to launch `LibraryScreen` with the shipped bundle and read `TextLayoutResult`.
- `docs/evidence/12-18/pass2/screens/galaxy-s24fe/font2.0-dark-portrait-{learn,library}.png` -- the defect.

## Tasks & Acceptance

**Execution:**
- `app/src/main/kotlin/dev/cubentia/app/ui/components/TitleWithTrailing.kt` -- add a layout that puts the trailing item beside the title when the title's min intrinsic width (longest word) fits next to it, else below -- one rule for both screens.
- `app/src/main/kotlin/dev/cubentia/app/ui/shell/LearnScreen.kt` -- use it in the Stage detail header and the 2-look locked header.
- `app/src/main/kotlin/dev/cubentia/app/ui/library/LibraryScreen.kt` -- use it for the title and Recognize button.
- `app/src/test/kotlin/dev/cubentia/app/ui/a11y/NarrowPortraitWordBreakTest.kt` -- native-graphics Robolectric test at w384dp portrait, font 2.0: assert from `TextLayoutResult` that no line ends inside a word for the matrix surfaces; assert the side-by-side case at font 1.0.
- `docs/evidence/gh-494/` -- before/after emulator screenshots (Stage header, Library title, tab row; portrait and landscape; 200% font) and a short README.

**Acceptance Criteria:**
- Given the S24 FE screen size in portrait at 200% font, when the Learner opens the *Cube fundamentals* Stage or the Library, then every word of the header, title and tab labels is whole.
- Given the same device in landscape at 200% font, when those screens open, then no word breaks and nothing is lost.
- Given the fix is reverted, when the new test runs, then it fails.

## Spec Change Log

## Review Triage Log

### 2026-12-02 — Review pass
- verdicts: 18 findings — high 0, medium 3, low 13, false 2, maybe-false 0
- findings:
  - `[medium]` `[defer]` Blind: Stage list row (and FasterLastLayerRow shape) still breaks the same title — real and pre-existing; the intent names the Stage header, Library title and tab row only.
  - `[low]` `[patch]` Blind: identical before/after pairs not explained — README now says so.
  - `[low]` `[reject]` Blind: no device shot of locked 2-look header or BETA button — both covered by JVM tests; reaching them needs app-state setup.
  - `[low]` `[reject]` Blind: close button centres on title plus badge when stacked — cosmetic; fix adds conditional alignment.
  - `[low]` `[reject]` Blind: TitleWithTrailing unsafe with unbounded width — both callers are bounded; fix adds branches.
  - `[low]` `[defer]` Blind: nothing covers widths below 384 dp — outside the named device; baseline breaks there too.
  - `[low]` `[reject]` Blind: heading/reading order not asserted — semantics modifiers are unchanged and heading is covered by AppShellTest; order follows layout position.
  - `[low]` `[reject]` Blind: 2-look and hyphenated placement under-tested — word wholeness, the intent, is asserted; extra placement cases add little.
  - `[low]` `[reject]` Blind: wholeWords assumes space-separated words and repeats text/style — English-only content, two local callers.
  - `[low]` `[defer]` Edge: longest word exceeds full width at 320 dp or split screen — same root as the below-384 dp row.
  - `[low]` `[reject]` Edge: stacked button makes the non-scrolling Library header taller — before shot already used two title lines, so height barely changes; making the header scroll is a redesign.
  - `[low]` `[reject]` Edge: unbounded max width throws — no caller; fix adds branches.
  - `[low]` `[reject]` Edge: 8 dp gap makes the button move below slightly earlier — intended gap.
  - `[low]` `[patch]` Verification gap: vertical centring beside the title not asserted — both beside assertions now check centres.
  - `[medium]` `[defer]` Intent: Learn list row still broken — same entry as the first row.
  - `[medium]` `[defer]` Intent: You tab rows break the same title — confirmed on the 12.18 contact sheet; not a surface the intent names.
  - `[false]` `[reject]` Intent: Product owner acceptance of emulator evidence unconfirmable — the caller's dispatch states it for layout behaviour.
  - `[false]` `[reject]` Intent: changes beyond the two symptoms — each is a Stage header variant or support for the fix or its verification; no other behaviour changes.

## Verification

**Commands:**
- `./gradlew :app:testDebugUnitTest --tests '*NarrowPortraitWordBreakTest'` -- expected: pass
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL

**Manual checks (if no CLI):**
- Emulator screenshots at font_scale 2.0, portrait and landscape.

## Auto Run Result

Status: done

**Summary:** A new `TitleWithTrailing` layout moves the Stage status badge or the *Recognize case* button below the title when the title's longest word does not fit beside it, so the Stage detail header, the locked 2-look header and the Library title keep words whole at 200% font on a 384 dp portrait screen. The tab row needed no change.

**Files changed:**
- `app/src/main/kotlin/dev/cubentia/app/ui/components/TitleWithTrailing.kt` -- new layout and `wholeWords` modifier (hyphenated compounds count as one word).
- `app/src/main/kotlin/dev/cubentia/app/ui/shell/LearnScreen.kt` -- Stage detail and locked 2-look headers use it.
- `app/src/main/kotlin/dev/cubentia/app/ui/library/LibraryScreen.kt` -- Library title and *Recognize case* use it.
- `app/src/test/kotlin/dev/cubentia/app/ui/a11y/NarrowPortraitWordBreakTest.kt` -- 8 narrow-portrait, 200% font tests.
- `app/src/test/kotlin/dev/cubentia/app/ui/a11y/A11yAssertions.kt` -- optional scope for `assertNoMidWordBreaks`.
- `docs/evidence/gh-494/` -- emulator before/after screenshots and README.

**Review:** 2 patches (both low): README note on identical pairs, vertical-centre assertions. 3 items deferred (see frontmatter). Rejected findings and reasons are in the Review Triage Log.

**Follow-up review recommended:** false (patched: high 0, medium 0, low 2).

**Verification:** `./gradlew --no-daemon spotlessCheck build` succeeded after the patches; `NarrowPortraitWordBreakTest` 8/8. The implementation run reported that 3 of the 8 fail with the two screen files reverted. Emulator screenshots on GalaxyS24FE_API36 at font_scale 2.0, portrait and landscape.

Physical check after commit `9073f556` (benchmark APK, `adb install -r`): Galaxy S24 FE portrait and landscape and Lenovo TB128XU portrait at font scale 2.0, see `docs/evidence/gh-494/device/`.

**Residual risks:** the Learn list and You tab Stage rows still break the same title (deferred).

**Pruned 2026-12-05 (GitHub issue 558, branch fix/558-large-font-and-small-windows):** the 320 dp deferral is narrowed to the tab label and TalkBack order.
