# Rubric review: saved-calibration torch rule and run-scan colors (2026-12-03)

Scope: only the uncommitted diff of `ARCHITECTURE-SPINE.md` (two bullets under AD-9 "Color Calibration", one Ownership Matrix row). Lens: good-spine rubric. Checked against the code in this worktree by reading; nothing was built or run.

## Verdict

**PASS WITH FIXES.** No contradiction with AD-3, AD-10 or AD-18, and no new decision found in the diff. One reader of the saved calibration is missing, and two rules are looser than the code.

## Rubric

| Check | Result |
| --- | --- |
| Prevents divergence | Mostly. The reader list is incomplete (F1); the anchor and light-guard conditions would admit a weaker implementation (F2, F3). |
| Enforceable | Yes in the main: private `heldRunScanColors` with one write site (`SessionHost.kt:208,769-774`), two named repository reads, a mapper-owned torch latch. |
| AD-3 | No contradiction. Run-scan colors are outside `SessionState`; `reduce()` stays pure; the write is inside `withContext(confined)` before the state is published (`SessionHost.kt:763-775`). The matrix row satisfies the "State mutation" convention. |
| AD-10 | Consistent with the `loadTorchless()` / `load()` split (spine lines 302-304). The "torch-on save keeps the torch-off one" clause repeats AD-10 without conflicting. |
| AD-18 | No contradiction. The session holder in `app/src/main` holds only the neutral `CalibrationCenters`; nothing moves out of the camera source set. |
| Rest of spine | AD-9 line 271 (owner and writers of Color Calibration) is unchanged and compatible: run-scan colors are declared not to be Color Calibration. |
| Ratifies code | Yes except as in F1 to F4. |

## Findings

### F1 (Medium): the Quick Scan review and its retakes are a reader the rule leaves out

Text: "The continuous Quick Scan uses the saved calibration only to anchor the cube's orientation, and only while the tag equals the torch the camera reports applied". The closing sentence names only "Quick Scan's face-by-face hand-over and Case capture" as readers that do not compare the tag.

Code:
- `app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanActivity.kt`, `reviewCalibration`: `handoff.calibration?.takeIf(...isValid) ?: saved`. It is used by `completeContinuous`, `reviewAndCorrect` and the all-faces-kept branch of `switchToFaceByFace`. `saved` comes from `load()` in Quick Scan mode (lines 183-184, `readsLatest`); `reviewCalibration` is at line 1065, used at 1022, 1045 and 1081.
- `GuidedScanFlow.kt:372-379`: `reviewAfterRetake` defaults to `saved = before.calibration`; `core/domain/.../ScanReview.kt:215-233` classifies the retaken stickers with it.

So an early review without six measured centres reads with the latest saved calibration, torch-on or not, with no tag comparison, and a retake from it classifies with that calibration. A reader of the bullet would conclude that this is forbidden.

Fix: say that "only to anchor" is about the live continuous reader, and add: a continuous Quick Scan review without a valid six-centre hand-off calibration, and its retakes, read the latest saved calibration without comparing its tag.

### F2 (Medium): the anchor rule omits the limits that make it safe

Text: "uses the saved calibration only to anchor the cube's orientation, and only while the tag equals the torch the camera reports applied".

Code: `ContinuousFaceletMapper.kt`, `solveGlobalColorsAndNet` (from line 1554) and the I1037 note (from line 99): it is consulted only when the built-in anchor fails on 3 to 5 centres; the anchor is never latched; an ambiguous six-centre solve bars it. `SavedCalibrationAnchor.kt:41-82` also requires a mean and margin limit and every observed centre CONFIDENT and in range against the saved centres.

An implementation that prefers the saved calibration over the built-in anchor, latches it, or lets it break a six-centre tie satisfies the text. Story 10.21's rule was torch and face-centre match; only the torch half is restored in words.

Fix: add "only as a fallback when the built-in 3-5-centre anchor fails and every observed centre agrees with it; never latched, and never over a six-centre solve".

### F3 (Low): the run-scan light guard reads as per face; the code is all or nothing

Text: "a face read with them is evidence only when the captured centres show the light unchanged".

Code: `GuidedScanFlow.kt:49` returns an empty `Partial` for the whole check when `lightUnchanged` fails; `lightUnchanged` requires at least one plain captured centre and every plain centre within `CLOSE_CALL_DELTA_E`. A logo-only capture is therefore never evidence. Line 79 asks all faces again.

Fix: "no face of the check is evidence unless at least one plain centre was captured and every captured plain centre still matches".

### F4 (Low): "start-scan event" does not cover how `EditorEntered` behaves without colors

Text: "set when a start-scan event (`EditorEntered`, or `SolvePlaybackStarted` with `fromAcceptedScan`) is applied and leaves an active session that is not awaiting confirmation".

Code: `SessionHost.kt:771` sets only when the dispatch also carries non-null colors. `ui/lesson/LessonScreen.kt:1008` dispatches `EditorEntered` from the manual editor with none, and `RunScanColors.kt:28-49` then keeps the held colors. The bullet's name for the event suggests every `EditorEntered` starts a new run.

Fix: "set when such an event carries measured centres and is applied...; the same event without them keeps the held ones (`SolvePlaybackStarted` drops them)".

### F5 (Low): the cited change proposal is not in the tree

Text: "SCP 2026-12-03 po-decisions-508-documents" (both bullets). No `sprint-change-proposal-2026-12-03-po-decisions-508-documents.md` was found under `_bmad-output/planning-artifacts/` at review time; the worktree was still being edited, so it may be pending. It must exist before the commit. The 2026-11-27 PO decision is traceable (`sprint-status.yaml`, item `e9-restore-torch-rule-in-ad-9`, line 3813).

## Confirmed against code

- Tag is the torch lit at save, untagged is off: `GuidedScanFlow.savedTorchTag` (line 301), `SavedCalibrationAnchor.kt:47`.
- Torch change after centre evidence turns it off until reset: `ContinuousFaceletMapper.trackTorch` (about line 793).
- Guided 6-face Scan and partial Quick Check read `loadTorchless()`: `GuidedScanActivity.kt` (`readsLatest`), `MainActivity.kt:272`.
- Hand-over does not compare the tag: `ContinuousQuickScanFlow.kt:347-379`, `ScanAssembler.assembleHandover`.
- Saved calibration wins over run-scan colors; continuous Quick Scan never gets them: `MainActivity.kt:281`, `GuidedScanActivity.kt` (`scan.runScan` only when `saved == null`; `bindContinuous` passes `scan.saved` only).
- Expiry rules: `RunScanColors.kt:14-49`.
