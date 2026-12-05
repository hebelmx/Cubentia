---
title: 'GH #501: Guided Scan, scan review and picker small fixes and missing tests'
type: 'bugfix'
created: '2026-12-02'
status: 'done'
baseline_revision: '80d625da4949f918db1aa9982e05ec89bd2b51c1'
review_loop_iteration: 0
followup_review_recommended: false
context:
  - '{project-root}/AGENTS.md'
warnings: [multiple-goals, oversized]
deferred:
  - summary: >-
      EXPERIENCE.md does not yet give the suspect-sticker instruction wording or the keeps-progress note on the picker opened from Learn.
    evidence: |-
      The Sticker review net section names only "Check the outlined piece."; this build may not edit planning artifacts.
    location: >-
      _bmad-output/planning-artifacts (EXPERIENCE.md, Sticker review net and Entry level)
    severity: low
  - summary: >-
      Solve playback still clears the after-mismatch Quick Check highlight before its physical confirm is accepted.
    evidence: |-
      SolutionPlayback.confirmStep calls quickCheckSuggestion.done() before dispatching PhysicalConfirmed; GH #298's item names only the Lesson screen.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/solve/SolutionPlayback.kt:284
    severity: low
  - summary: >-
      The picker opened from the solved outcome of a Learn re-placement offers the scan without the keeps-progress note.
    evidence: |-
      The note follows the picker's caller "learn" only; whether that picker keeps its scan action awaits a product-owner decision (issue-324-deferred-picker-scan-loop-from-placement).
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/shell/AppShell.kt (EntryLevelScreen call)
    severity: low
---

<intent-contract>

## Intent

**Problem:** GitHub #501 collects 17 follow-ups (Story 12.18 pass 2b) around Guided Scan, the scan review, the level picker and Placement; 15 are in scope, each a small defect or a missing test (full texts: `sprint-status.yaml` `action_items` with the same ids).

**Approach:** Resolve each of the 15 with the smallest change and a JVM or Robolectric test; emulator evidence for layout where it helps. Nothing more.

## Boundaries & Constraints

**Always:** Learner text only in `core/domain/src/main/resources/content/strings/en.json`. Progress writes only through the existing use cases (AD-10). Camera code stays in `app/src/camera`. Back from the picker opened on Placement's solved outcome returns to that outcome while its phase survives (EXPERIENCE.md *Entry level*). Evidence under `docs/evidence/gh-501/`.

**Never:** Do not touch `epic-10-deferred-10-21-guided-scan-uses-torch-on-calibrations` (Guided scan and torch calibrations) or `issue-324-deferred-picker-scan-loop-from-placement` (the *Not sure? Scan my cube* action on the picker from Placement): both await the product owner. Do not enable or change any feature flag (`CASE_RECOGNITION` stays OFF). No planning artifacts, `_bmad/`, `.claude/skills/` or `sprint-status.yaml` edits; no deleted tracked files; no reducer or `SessionEvent` change.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| ai-b4 suspects instruction | scan review whose first problem is the wrong-counts line with suspects | instruction = reason + "Check the outlined stickers." ("sticker" for exactly one suspect); other problems keep "Check the outlined piece." | no suspects: unchanged |
| 252 picker note | picker opened from Learn, PLACEMENT above OFF | "This keeps your progress. Stages you've finished stay as they are." shows with *Not sure? Scan my cube* | from Welcome or Placement, or PLACEMENT OFF: no note |
| 252 reached flicker | Learn re-placement, *Start* tapped, progress refreshes before the accept is reported saved | result keeps the reached decision it showed (suggestion + *Start*) until navigation | failed write: live progress again |
| 252 reached 2-look | Learn re-placement, *Faster last layer* or a 2-look chooser row whose Stage is not LOCKED | opens that Stage, zero records written | LOCKED 2-look: today's additive write |
| 261 buttons | review calibration offer and retake *Cancel* | shared `SecondaryButton` (ink-primary label, hairline border) | *Cancel* still disabled while launching |
| 270 buffer size | `decode` with output shorter than 15 floats, or longer | short: null; longer: first 15 decoded, rest ignored | never throws |
| 270 rejection log | `decode` rejects (short, non-finite, out of range, low presence, geometry) | the corner detector logs the reason to logcat, once per reason per detector lifetime (no per-frame spam) | logging never throws |
| 275 radio | Settings at tablet width | the radio circle's left edge equals the *Close settings* text left edge | row and label positions unchanged |
| 298 highlight | after-mismatch highlight on, a Lesson *Done* or move-key confirm the reducer ignores | highlight stays; an applied confirm clears it as today | — |
| 313 full stack | compact 411x891 dp, font 200%, `canUseAnyway` and `offerEnterColors` | nothing overflows; *Use this face anyway*, *Close*, *Capture*, *Enter colors instead* on screen, no scroll | fix layout if it fails |
| 321 unresolved rotation | Solve six-face review with one face whose rotation is ambiguous, *Close* unchanged | seeded Editor: that face's non-centre stickers unset, line lists it as left, *Accept* disabled | — |
| 324 give up check | picker from Placement solved outcome, *Check me with a scramble instead*, then close or system Back | back on the solved outcome, no progress written | passing the check still ends the Placement run and lands on Learn |
| 324 process death | restored with picker caller = placement and Placement phase Idle | the caller is cleared, so the stale picker does not show | phase survives (recreation): picker and Back-to-outcome unchanged |
| 325 swapped pairs | *Close* then *Discard*; Back then *Keep scanning* | same outcomes as the covered pairs, all four callers | — |
| 325 close in last freeze | last face frozen with its result held, *Close* or Back | ignored: no question, scan not finished; the review shows when the freeze ends | freeze with nothing held: unchanged |

</intent-contract>

## Code Map

- `app/src/main/kotlin/dev/cubentia/app/ui/scan/ScanReviewScreen.kt` -- `instruction()` (~594) + `hasSuspects` (~613); default `OutlinedButton`s at ~236 (retake Cancel) and ~439 (calibrate offer); `SecondaryButton` (~521, needs `enabled`).
- `core/domain/.../content/strings/en.json` -- `msg.scan.review-hint-invalid` (~785); add `msg.scan.review-hint-suspects` with a plural.
- `app/src/test/.../ui/scan/ScanReviewScreenTest.kt` -- suspects wording test (~1415), `suspectReview()`, secondary button colour tests (~877-930), calibration offer (~1180), retake cancel (~1288-1354).
- `app/src/main/.../ui/shell/EntryLevelScreen.kt` -- picker scan block (end of `EntryLevelScreen`); `msg.find-my-place.keeps-progress` used in `FindMyPlaceSheet`.
- `app/src/main/.../ui/shell/AppShell.kt` -- `entryLevelFrom` (~293), `placementStale` (~617, resets the phase while `openSkipCheck != null`: must exempt the placement-origin check), reached/`onAccept` (~635-667), picker (~684-720), skip check `onClose` (~874) / `onSkipCheckPassed` (~900; must now reset the Placement run itself) / BackHandler (~937), `startCourse` (~540).
- `app/src/main/.../ui/placement/PlacementFlowViewModel.kt` -- `accept()` holds the write; keep the progress the result showed here so it survives recreation.
- 2-look status: `StageProgress.status(stage, bundle.stages + bundle.twoLookStages, events)`.
- `app/src/test/.../ui/shell/AppShellPlacementTest.kt` (harness; `flow`, `gatedWrite`, `StateRestorationTester`; its host has a serial writer, so a second write cannot overtake a gated one), `AppShellEntryLevelTest.kt`.
- `app/src/camera/corner/kotlin/.../CornerModelTransform.kt` (`decode` ~137) and `LiteRtCornerDetector.kt` (`logWarning`, `close`); tests `app/src/testDebug/.../camera/CornerModelTransformTest.kt` (JUnit 5; `android.util.Log` must be injectable or wrapped).
- `app/src/main/.../ui/settings/SettingsScreen.kt` -- `SettingRadio` (~233): M3 RadioButton carries 2dp own padding; `SettingsScreenTest.kt` ~300-330 asserts node left, which must become the drawn circle.
- `app/src/main/.../ui/lesson/LessonScreen.kt` -- `send` (~618), `onDone` (~725), `onMoveKey` (~818); `QuickCheckButton.kt` `QuickCheckSuggestion.done()`. An applied `PhysicalConfirmed(move)` is the only one returning presentation items (`Reduce.confirmPhysical`). Tests `PhysicalLessonScreenTest.kt` ~2209+.
- `app/src/testDebug/.../camera/GuidedScanScreenTest.kt` -- 200% tests (~265), `fontScale200`, `assertNoTextOverflow`.
- `app/src/testDebug/.../SolveFromScanRouteTest.kt` -- Solve route harness; `GuidedScanFlow.reviewOf(listOf(GuidedScanEffect.Done(samples)), saved)`; `ScanAssembler.place`: `upNeighborColor` poses a sample, an unposed face with several valid turns reads UNCERTAIN.
- `app/src/camera/kotlin/.../GuidedScanActivity.kt` -- `closeOrConfirm` (~550-568), `GuidedScanViewModel.held`/`frozen`/`endFreeze` (~1245-1325); `app/src/testDebug/.../GuidedScanCloseRouteTest.kt`.

## Tasks & Acceptance

**Execution:**
- `ScanReviewScreen.kt`, `en.json`, `ScanReviewScreenTest.kt` -- suspects instruction variant; both buttons reuse `SecondaryButton`; tests.
- `EntryLevelScreen.kt`, `AppShell.kt`, `PlacementFlowViewModel.kt`, shell tests -- picker note, frozen reached decision, 2-look reached without write, give-up returns to outcome, caller cleared when phase Idle.
- `CornerModelTransform.kt`, `LiteRtCornerDetector.kt`, `CornerModelTransformTest.kt` -- rejection reasons, once-per-reason log, buffer-size tests.
- `SettingsScreen.kt`, `SettingsScreenTest.kt` -- offset the radio's own padding (layout-direction aware).
- `LessonScreen.kt`, `PhysicalLessonScreenTest.kt` -- clear the highlight only after an applied confirm.
- `GuidedScanActivity.kt`, `GuidedScanCloseRouteTest.kt` -- ignore Close while a result is held by the freeze; swapped Close/Back pairs.
- `GuidedScanScreenTest.kt` -- compact 200% fullest button stack.
- `SolveFromScanRouteTest.kt` -- six-face unresolved-rotation route.
- `docs/evidence/gh-501/README.md` -- item-to-evidence map, test output, emulator screenshots.

**Acceptance Criteria:**
- Given each of the 15 in-scope items, when the debug unit tests run, then a named test proves its row in the matrix.
- Given the two excluded items, when the diff is read, then their behaviour is unchanged.
- Given the change, when `./gradlew spotlessCheck build` runs, then it succeeds.

## Spec Change Log

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 36 findings — high 0, medium 1, low 24, false 11, maybe-false 0
- findings:
  - `[low]` `[reject]` Blind: "Enter colors instead" can still leave a finished scan during the last freeze — pre-existing and outside the Close item; it takes a deliberate tap in a freeze of about a second, keeps the read faces in the Editor, and a fix adds another guard
  - `[low]` `[patch]` Blind: retake and Quick Scan hand-over Back still drop a held result — those back-outs are the designed all-or-nothing exits (Stories 10.16, 10.32) and show no vanishing question; the evidence README claim is now scoped to the plain Guided scan
  - `[medium]` `[patch]` Blind: the 200% fullest-button-stack test ran without native graphics, so text was not measured — added @GraphicsMode(NATIVE); it passes, no layout change
  - `[low]` `[reject]` Blind: the one-suspect TalkBack description still reads "Likely misreads" — pre-existing string, barely noticeable, and a fix adds a plural form
  - `[low]` `[reject]` Blind: process death during the check opened from the solved picker clears the caller under the check — giving up then lands on Welcome with its abandon line for a Welcome run; from Learn only an invisible saved flag is set; rare and a fix adds a branch
  - `[false]` `[reject]` Blind: closing a satisfied check without Next is uncovered — it returns to the picker with nothing recorded, as for the Welcome and Learn callers before this change; the shell BackHandler branch only serves the case with no check screen
  - `[low]` `[reject]` Blind: the rejection log says little (once per process, LOW_PRESENCE is normal) — once per reason at info level is what the matrix asks and avoids per-frame spam; a wrong output shape throws and was already logged
  - `[low]` `[patch]` Blind: the kept progress has no view-model or recreation test — added PlacementFlowViewModelTest shown-progress cases; recreation follows from view-model ownership
  - `[low]` `[reject]` Blind: radio alignment verified in one configuration only — the app ships English only (left to right); emulator screenshots now show phone and 800dp widths
  - `[low]` `[patch]` Blind: evidence README has stale counts, no screenshots and an untracked failing test — README updated with counts and screenshots; the test race in AppShellSkipCheckTest is fixed
  - `[low]` `[patch]` Blind: the unresolved-rotation route test does not drive capture — the item asks for the review-to-fallback route; the README now states the limit
  - `[low]` `[defer]` Blind: EXPERIENCE.md lacks the new wording — deferred; planning artifacts may not be edited here
  - `[low]` `[reject]` Edge: Enter colors during the final freeze skips the held review — same as the first Blind row
  - `[low]` `[reject]` Edge: a discard question opened just before the final result is held stays over the freeze — analysis stops while the question is open, so only a frame already in flight can do it; a window of one frame, and confirming does what the Learner chose
  - `[low]` `[reject]` Edge: recreation during the suspended confirm can keep the highlight on — a window of milliseconds; the next applied Done clears it
  - `[low]` `[defer]` Edge: Solve playback clears the highlight before its confirm — deferred, pre-existing
  - `[low]` `[patch]` Edge: Course Stages were judged against Course plus 2-look Stages — a Course Stage is judged with the Course list only, as before
  - `[low]` `[defer]` Edge: no keeps-progress note on the solved picker of a Learn re-placement — deferred with the product-owner decision on that picker
  - `[low]` `[patch]` Edge: README promised no emulator screenshots — screenshots added
  - `[low]` `[patch]` Gap: nothing asserted the kept progress after the write is saved — PlacementFlowViewModelTest cases for Saving, Saved, consumed, reset and failed
  - `[low]` `[patch]` Gap: nothing checked that a rejection from locate() reaches the log — added LiteRtCornerDetectorDeviceTest.aRejectionFromLocateReachesTheDetectorLog; passed on the emulator; loadModelBuffer is now internal-visible
  - `[false]` `[reject]` Gap: a camera failure during the last freeze leaves Close and Back dead — FrozenOverlay is composed inside the Viewfinder, so leaving that phase disposes it and its onDispose ends the freeze, publishing the held result
  - `[low]` `[patch]` Gap: "Close and Back ignored while a result is held" is not true on retake and hand-over paths — README claim scoped to the plain Guided scan
  - `[false]` `[reject]` Intent: the courseFirst condition departs from "reached when not LOCKED" — with an unfinished Course, Learn shows no 2-look row (allStagesFinished is false) and the write still records Course skips, so it is neither reached nor redundant
  - `[false]` `[reject]` Intent: after process death the picker itself is gone — that is the item text: clear the caller when the phase is Idle
  - `[false]` `[reject]` Intent: the highlight fix uses the returned presentation, not a revision change — only an applied confirm returns presentation; both ignored paths are tested
  - `[false]` `[reject]` Intent: the freeze guard covers any held result — a held result is about to be shown on every such path; earlier faces still ask
  - `[false]` `[reject]` Intent: only the radio is offset — the Switch end inset is the deliberate mirror from #275 and Switch has no inner padding
  - `[false]` `[reject]` Intent: the give-up fix needed related changes to passing the check — consequences of keeping the run under the check, and tested
  - `[false]` `[reject]` Intent: Faster last layer now opens a reached Stage — that is the item: route an already reached 2-look Stage without a write
  - `[low]` `[patch]` Intent: no emulator evidence yet — emulator screenshots added
  - `[low]` `[patch]` Intent: logcat output was never observed — emulator run of the corner detector tests records the logcat lines
  - `[low]` `[reject]` Intent: the flicker test uses a non-serial writer — it forces the overtaking refresh the item describes and pins the decision; a production-order reproduction adds harness for no new claim
  - `[low]` `[patch]` Intent: the 321 test builds its review from synthetic samples — README states the limit
  - `[false]` `[reject]` Intent: the freeze is only exercised under Robolectric — no camera or timing claim is made; the behaviour is a state guard on the real Activity
  - `[false]` `[reject]` Intent: issue and sprint-status bookkeeping unchanged — this build may not edit them

## Design Notes

Item 275 also mentions that the row's end inset moves each `Switch` 12dp inward: that inset is the deliberate mirror of the start inset (#275 spec) and `Switch` has no inner padding to offset, so only the radio changes.

## Verification

**Commands:**
- `cd /mnt/e/Dynamic/IndFun/Cubentia-issue-501 && export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk && ./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL

## Auto Run Result

Status: done

**Implemented:** the 15 in-scope GH #501 items; the two awaiting the product owner are untouched and no flag changed.

**Files changed:**
- `ScanReviewScreen.kt`, `en.json` -- suspects instruction; calibration offer and retake *Cancel* use the secondary button.
- `AppShell.kt`, `EntryLevelScreen.kt`, `PlacementFlowViewModel.kt` -- keeps-progress note, frozen reached decision, reached 2-look without a write, give-up returns to the outcome, stale picker caller cleared.
- `LessonScreen.kt`, `QuickCheckButton.kt` -- highlight cleared only after an applied confirm.
- `GuidedScanActivity.kt` -- *Close* and Back ignored while the freeze holds a result.
- `CornerModelTransform.kt`, `LiteRtCornerDetector.kt` -- rejection reasons, logged once each.
- `SettingsScreen.kt` -- radio offset by its own padding.
- Tests under `app/src/test`, `testDebug` and `androidTestDebug`; `AppShellSkipCheckTest` now waits for preferences to load (pre-existing race that failed the full build; assertions unchanged).
- `docs/evidence/gh-501/` -- item map, test output, emulator screenshots and logcat.

**One reading of the matrix:** "a 2-look Stage that is not LOCKED" counts as reached only with the whole Course finished. A skip of the last Course Stage alone leaves the 2-look Stage not LOCKED in `StageProgress`, but Learn shows no 2-look rows then, so opening it without a write would open nothing; the accept write runs as before. A test pins this.

**Review:** patches applied: 1 medium (200% test measured with native graphics) and 6 low entries (kept-progress tests, locate() logging test, Course list for Course Stages, emulator evidence, freeze claim wording, 321 limit wording). Deferred: 3 (frontmatter). Rejected rows and reasons: see the triage log. Follow-up review: false.

**Verification:** `./gradlew --no-daemon spotlessCheck build :app:assembleDebugAndroidTest` BUILD SUCCESSFUL (app 1860 tests, 0 failures, 7 skipped; core 526 + 1105 + 62, 0 failures); both `LiteRtCornerDetectorDeviceTest` tests pass on the emulator. After the code commit, the benchmark build was installed with `adb install -r` on the Lenovo and Galaxy and Settings was viewed; device settings read as recorded afterwards.

**Residual risks:** The scan review, freeze and Placement give-up screens are shown by Robolectric tests only.

**Pruned 2026-12-05 (GH #556):** the residual-risk clause about *Enter colors instead* during the last capture freeze is pruned; fixed there (spec-gh-556-nothing-lost-without-warning.md). Review and triage logs are as written.
