# GH #505: Recognize a Case follow-ups

The follow-ups Story 12.18 (post-release follow-ups) deferred. All proof is JVM or Robolectric tests; no emulator or
physical device was used. No feature flag, content string or planning artifact changed (`FeatureFlagLevels.kt` and
`en.json` are unchanged).

## Issue item to proof

The five checklist items of GitHub #505, in the issue's order.

| Item | Status | Change | Named tests |
|------|--------|--------|-------------|
| `epic-11-deferred-11.2-two-look-chooser-numbering` | Done | `PlacementScreen.kt` numbers the Course and the 2-look mini-Course each from 1, as Learn does | `AppShellPlacementTest`: *choosing 2-look PLL skips the whole Course and opens PLL detail* (exact row texts "1." to "7.", "1. 2-look OLL", "2. 2-look PLL") |
| `epic-11-deferred-11.3-matcher-main-thread` | Done for the Recognize matcher; the Placement matcher remains (below) | New `RecognizeCaseHolder`: built only when a Recognize input waits, on `Dispatchers.Default`, once per catalog; `AppShell.kt` uses it | `RecognizeCaseHolderTest`: `nothingIsBuiltUntilAskedThenOnceOffTheCallerThread`, `aCatalogThatCannotBuildGivesNullAndIsNotRetried`; `AppShellRecognizeTest` (results unchanged, now awaited) |
| `epic-11-deferred-11.3-silent-shutter` | Calibration half done; shutter-feedback half open (below) | `GuidedScanActivity` makes the corner capture only for a calibration that passes `StickerClassifier.isValid`; otherwise Color Calibration opens | `CaseRecognitionRouteTest`: `anUnusableSavedCalibrationOpensColorCalibrationThenStartsTheCornerCapture`, `closingTheCalibrationOpenedForAnUnusableOneReturnsToLibrary` |
| `epic-11-deferred-11.3-solved-ll-unseen-sticker` | Done | `LastLayerMatcher.fitsSolved` treats unread stickers as wildcards; `RecognizeCase` reads a two-corner capture as solved when no Case fits the merged view and solved fits it and each corner | `RecognizeCaseTest`: `aSolvedLastLayerWithAnyOneStickerUnreadIsSolved`, `aTopStickerNeitherCornerReadsAndSeveralUnreadSidesAreStillSolved`, `aCornerThatCannotBeSolvedNeverLetsThePairReadAsSolved`, `solvedIsNeverDeducedWhileACaseFitsOrFromOneCorner` |
| `epic-11-retro-item-105-extract-placement-and-recognize-flow-wir` | Not done: excluded by the request | None; the Placement and Recognize wiring stays in `AppShell.kt` | None |

## Remaining: the Placement matcher is still built on the main thread

`AppShell.kt` still builds `placementMatcher` (`LastLayerMatcher.of`) inside composition, on the main thread, for every
loaded catalog, whatever the feature flags say. The request excluded moving or gating it.

## Open gap: the shutter on an incomplete corner stays silent

The shutter-feedback half of `epic-11-deferred-11.3-silent-shutter` is **not** changed. A manual shutter
tap on an incomplete corner view still does nothing, because no UX or planning document defines what it should show: spec 11.1 limits corner coaching to glare, blur and low
light; Story 10.19 shows "Try a plain, light surface." only after about 3 s without a detection; the spec 11.3 review
rejected shutter feedback as added UI.

Recommendation for the product owner: on a rejected manual tap, show that existing line ("Try a plain, light surface.")
at once. GitHub #505 stays open for this point until it is built or decided.

## Test output

`./gradlew --no-daemon spotlessCheck build` (JDK 25, 2026-12-03, after the review edits): BUILD SUCCESSFUL in 3m 40s, 276
actionable tasks.

| Test class | Tests | Failures, errors, skipped |
|------------|-------|---------------------------|
| `RecognizeCaseTest` | 8 | 0 |
| `RecognizeCaseHolderTest` | 3 | 0 |
| `AppShellPlacementTest` | 46 | 0 |
| `AppShellRecognizeTest` | 13 | 0 |
| `CaseRecognitionRouteTest` | 6 | 0 |
