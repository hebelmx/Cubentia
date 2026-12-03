---
title: 'GH-505: Recognize a Case follow-ups'
type: 'bugfix'
created: '2026-12-03'
status: 'done'
baseline_revision: '55106d6b9119aa26f35d7be41e0a42607e62fc2d'
review_loop_iteration: 0
followup_review_recommended: false
context:
  - '{project-root}/AGENTS.md'
warnings: ['multiple-goals']
deferred:
  - summary: >-
      The shutter-feedback half of epic-11-deferred-11.3-silent-shutter is open: a manual shutter tap on an incomplete corner view still does nothing.
    evidence: |-
      No UX or planning document defines what a rejected tap shows (spec 11.1 limits corner coaching; Story 10.19 shows "Try a plain, light surface." only after about 3 s undetected). Recommendation: show that existing line at once on a rejected tap, pending a product owner decision.
    location: >-
      core/domain/src/main/kotlin/dev/cubentia/domain/recognition/CaseCapture.kt (onShutter)
    severity: low
  - summary: >-
      The Placement matcher is still built in composition on the main thread for every loaded catalog, whatever the feature flags say.
    evidence: |-
      Pre-existing; AppShell.kt placementMatcher calls LastLayerMatcher.of inside remember(ready). The GH-505 item names the Recognize matcher only, and PLACEMENT is BETA in release.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/shell/AppShell.kt (placementMatcher)
    severity: low
  - summary: >-
      An invalid saved calibration is still treated as present outside Recognize capture (run start-scan colors and the Quick Check face selection).
    evidence: |-
      Pre-existing; GuidedScanActivity loads scan.saved unfiltered and both checks test only for null. It needs a corrupt stored row, since UpdateCalibration rejects implausible centers.
    location: >-
      app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanActivity.kt (calibration load)
    severity: low
---

<intent-contract>

## Intent

**Problem:** Four Story 12.18 deferrals (GitHub #505) remain: the Placement Stage chooser numbers the 2-look Stages 8 and 9 while Learn numbers them 1 and 2; the shell builds the Recognize matcher on the main thread even with `CASE_RECOGNITION` OFF; Recognize's shutter ignores an incomplete corner silently and an unusable saved calibration can never capture; a solved last layer with an unread sticker reports "couldn't match".

**Approach:** Number the chooser's 2-look rows as Learn does; build the Recognize matcher only when a Recognize input waits, off the main thread; open Color Calibration for an unusable saved calibration (the existing "without one, calibration runs once first" path); match the solved last layer with unread stickers as wildcards.

## Boundaries & Constraints

**Always:** Existing UX/planning documents decide behaviour and wording. All matching stays in `LastLayerMatcher` (AD-19). `:core:*` stays pure JVM. Prefer JVM/Robolectric tests.

**Never:** Add or change Learner copy, or new shutter feedback: no UX/planning document defines what a manual shutter on an incomplete corner view shows (report as gap with a recommendation). Do not enable `CASE_RECOGNITION` or change `FeatureFlagLevels.kt`. Do not extract AppShell wiring (retro item 105). Do not edit planning artifacts, `sprint-status.yaml`, `_bmad/` or `.claude/skills/`. Do not move or gate the Placement matcher. Never delete tracked files.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| Chooser numbering | *Choose another Stage* list | Course rows "1."–"7.", then "1. 2-look OLL", "2. 2-look PLL" | — |
| Recognize idle or OFF | catalog ready, no Recognize input pending | matcher not built | — |
| Recognize input | capture or editor cube pending | matcher built once per catalog, off the main thread, then the same result as today | catalog that cannot build → NoFit, as today |
| Solved, one unread | two corners of a solved (any AUF) last layer, one non-center sticker unread (side or top) | `LastLayerSolved` | — |
| Corners disagree | solved pair where one corner reads a sticker in a way that cannot be solved | not `LastLayerSolved` | stays NoFit |
| Cases still fit | so much unread that some Case fits | candidates as today, never "solved" | — |
| One extra corner | single corner with earlier candidates, not fully seen | never "solved" from the wildcard | as today |
| Unusable calibration | saved calibration fails `StickerClassifier.isValid`, Recognize capture opens | Color Calibration opens; after saving, the corner capture starts | closed unsaved → Library, as today |

</intent-contract>

## Code Map

- `app/src/main/kotlin/dev/cubentia/app/ui/placement/PlacementScreen.kt` ~L100-118 -- chooser: `(stages + twoLookStages).forEachIndexed`, `msg.placement.stage-row` "{number}. {stage}". Learn's rule: `ui/shell/LearnScreen.kt` numbers each list from 1 (spec-9-7; DESIGN.md Stage row "reused for the 2-look mini-Course").
- `app/src/main/kotlin/dev/cubentia/app/ui/shell/AppShell.kt` ~L353-363 -- `recognizeCase = remember(ready) { RecognizeCase.of(...) }` in composition; only reader is the `LaunchedEffect(ready, recognitionPending, ...)` calling `recognizeFlow.evaluate`. `placementMatcher` just below stays as is.
- `app/src/main/kotlin/dev/cubentia/app/ui/recognize/` -- home for a small holder (lazy, injected dispatcher) so "not built until asked, built off the caller thread, once" is JVM-testable. `RecognizeFlowViewModel.evaluate` ignores a call with nothing pending.
- `core/domain/src/main/kotlin/dev/cubentia/domain/lastlayer/LastLayerMatcher.kt` -- `isSolvedUpToAuf` needs every sticker seen; `SOLVED_ORBIT`, `encode(view, CaseSet.PLL)`, `candidates`.
- `core/application/src/main/kotlin/dev/cubentia/application/usecase/RecognizeCase.kt` -- `fromCorners` merges two corners (disagreeing stickers become unseen) and `recognize` checks solved first. Wildcard solved only for a two-corner capture, only when no Case fits the merged view and each corner alone also fits solved.
- `core/application/src/test/kotlin/dev/cubentia/application/usecase/RecognizeCaseTest.kt` -- `corners(state)`, `mask` helpers.
- `app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanActivity.kt` ~L189-194 -- `CaseCaptureController(saved, corners)` made for any non-null `saved`; with it null `capturePhase()` gives `Calibration`, and `saveCalibration` then creates the controller. `SideLight.calibrated(saved)` is the existing validity check.
- `app/src/testDebug/kotlin/dev/cubentia/app/CaseRecognitionRouteTest.kt` -- route tests with a fake `CalibrationRepository`.
- `app/src/test/kotlin/dev/cubentia/app/ui/shell/AppShellPlacementTest.kt`, `AppShellRecognizeTest.kt` -- Robolectric shell tests.

## Tasks & Acceptance

**Execution:**
- `ui/placement/PlacementScreen.kt` + `AppShellPlacementTest.kt` -- number Course and 2-look lists each from 1; assert the row texts.
- `ui/recognize/` new holder + `ui/shell/AppShell.kt` + JVM test -- build on demand off main; keep `AppShellRecognizeTest` green (wait for the async result where needed).
- `LastLayerMatcher.kt`, `RecognizeCase.kt`, their tests -- wildcard solved per the matrix.
- `GuidedScanActivity.kt` + `CaseRecognitionRouteTest.kt` -- unusable saved calibration opens Color Calibration.
- `docs/evidence/gh-505/README.md` -- map each item to its proof; record the silent-shutter gap and recommendation.

**Acceptance Criteria:**
- Given `PLACEMENT` on, when *Choose another Stage* opens, then 2-look rows carry the same numbers as in Learn.
- Given the shipped release flag levels, when the work is done, then `FeatureFlagLevels.kt` and `en.json` are unchanged.

## Spec Change Log

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 18 findings — high 0, medium 0, low 15, false 3, maybe-false 0
- findings:
  - `[low]` `[defer]` (blind) Placement matcher still built on main with Recognize OFF — true, pre-existing and outside the item text (RecognizeCase.of); deferred.
  - `[low]` `[reject]` (blind) No busy state while the matcher builds — real but the window is one short background build; a busy state or input block adds UI no document defines.
  - `[low]` `[reject]` (blind) First build now falls inside the capture-to-result interval — true; one build of 78 Case patterns once per catalog, and warming it adds complexity. Not measured on a device.
  - `[low]` `[reject]` (blind) Shell wiring, cancelled build and reset-during-build untested — build-once after cancel is Kotlin lazy; evaluate ignores a call with nothing pending; a shell seam adds surface. Default dispatcher covered by the patch below.
  - `[false]` `[reject]` (blind) Calibration gate is narrower than ColorPlausibility — the capture is blocked only by StickerClassifier.isValid (ScanAssembler.cornerView), so a row passing it can capture.
  - `[low]` `[defer]` (blind) Invalid calibration still treated as present elsewhere — pre-existing, needs a corrupt row; deferred.
  - `[low]` `[reject]` (blind) Chooser shows two rows "1." with no group heading — the titles read "2-look OLL/PLL"; a heading is new UI the chooser documents do not define.
  - `[low]` `[patch]` (blind) Evidence README omits item 105 and mislabels the gap — README now maps all five items.
  - `[low]` `[patch]` (blind) Wildcard tests assert only "not solved"; unread lower rows and two-corner prior untested — exact results now asserted (NoFit; Unique PLL Jb for the lone corner). Unread lower rows and solved-before-prior are unchanged behaviour.
  - `[low]` `[reject]` (edge) Back while the matcher builds with phase Idle leaves the input pending — needs a Back within one short build; fix adds a guard.
  - `[low]` `[reject]` (edge) Scan denial or editor fallback during the build could be overwritten — needs a second scan to launch and return within one short build; unreachable in everyday use.
  - `[low]` `[patch]` (verification-gap) Production default dispatcher and on-demand wiring unverified — added theDefaultDispatcherBuildsOffTheCallerThread; the shell condition has no seam and is left to reading (AppShell.kt LaunchedEffect).
  - `[low]` `[defer]` (intent) Placement matcher still built on main — grouped with the blind row; deferred and disclosed in the README.
  - `[low]` `[reject]` (intent) Tests exercise the holder, not the shell — carried with the shell-wiring row above.
  - `[low]` `[defer]` (intent) Silent shutter feedback unresolved — the intent forbids inventing it; recorded as gap with recommendation.
  - `[low]` `[patch]` (intent) README calls silent shutter the fourth item — fixed.
  - `[false]` `[reject]` (intent) Solved proof only at use-case level, single extra corner excluded — the shell renders by Recognition result, and a lone corner could never read solved before; results rest on both corners.
  - `[false]` `[reject]` (intent) Chooser and matcher changes reach the release — an accurate observation (PLACEMENT is BETA), not a defect; the numbering change is the requested one.

## Design Notes

57 OLL plus 21 PLL Cases cover every unsolved last layer, so "no Case fits and the seen stickers fit solved" is a deduction, not a fill from expectation. A single extra corner is excluded: results rest on both corners.

Silent shutter, shutter-feedback half: spec 11.1 limits corner coaching to glare, blur and low light; Story 10.19 shows "Try a plain, light surface." only after about 3 s undetected; spec 11.3 review rejected shutter feedback as added UI. Recommendation for the PO: on a rejected manual tap, show that existing line at once.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL

## Auto Run Result

Status: done

**Summary:** The Placement Stage chooser numbers the 2-look Stages 1 and 2; the Recognize matcher is built only when an input waits, off the main thread; an unusable saved calibration opens Color Calibration; a solved last layer with unread stickers from a two-corner capture reads as solved. The shutter-feedback half of the silent-shutter item is a gap awaiting a product owner decision.

**Files changed:**
- `PlacementScreen.kt` — Course and 2-look rows each numbered from 1.
- `RecognizeCaseHolder.kt` (new), `AppShell.kt` — on-demand, off-main matcher.
- `GuidedScanActivity.kt` — corner capture only for a valid saved calibration.
- `LastLayerMatcher.kt`, `RecognizeCase.kt` — wildcard solved match.
- Tests: `RecognizeCaseTest`, `RecognizeCaseHolderTest` (new), `AppShellPlacementTest`, `AppShellRecognizeTest`, `CaseRecognitionRouteTest`.
- `docs/evidence/gh-505/README.md` — item-to-proof map.

**Review findings:** 18; patched 4 rows (all low); deferred: Placement matcher on main, invalid calibration on other paths, shutter feedback; the rest rejected with reasons in the triage log.

**Follow-up review recommended:** false.

**Verification:** `./gradlew --no-daemon spotlessCheck build` BUILD SUCCESSFUL after the review edits; the five touched test classes ran with 0 failures and 0 skips. No emulator or device used.

**Residual risks:** the first Recognize result waits for the background build (not timed on a device). The chooser renumbering is visible in release, since `PLACEMENT` is BETA.
