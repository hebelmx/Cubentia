# Adversarial review: saved-calibration torch rule and run-scan colors (2026-12-03)

Target: `git diff -- ARCHITECTURE-SPINE.md` (two bullets under AD-9 at lines 272-273, one Ownership Matrix row at line 448).
Lens: two units one level down that each obey every AD and still build incompatibly. The diff claims to document existing behaviour, so each gap was checked against the code on this branch. Static reading only; no tests or builds were run.

Code paths are relative to the repository root. `CAM` = `app/src/camera/kotlin/dev/cubentia/app/camera`.

## Verdict

**Changes requested.** One sentence is contradicted by the code (F1). Four others admit two incompatible readings (F2-F5). The Ownership Matrix row agrees with the code: `SessionHost.dispatch` is the only assignment of the held colors (`SessionHost.kt:208`, `:769-774`). The AD-9 torch bullet also agrees with the AD-10 reader list (lines 303-304) on which screens call `load()` and `loadTorchless()`.

## F1 (High): "only to anchor" is false for the continuous Quick Scan's review

Text (line 272): "The continuous Quick Scan uses the saved calibration only to anchor the cube's orientation, and only while the tag equals the torch the camera reports applied"

Evidence:
- `CAM/GuidedScanActivity.kt:1064-1066`: `reviewCalibration(handoff)` is the hand-off's six centres when valid, else `saved`. No tag check.
- Used by the completed review (`:1022`), *Review and Correct* (`:1045`) and the face-by-face switch with nothing left to capture (`:1081`).
- The hand-off has no calibration when it does not hold all six centres or is not anchored (`core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt:689`, `:705`, `:744-749`), the normal early-review case.
- A retake from that review reads with `before.calibration` (`CAM/GuidedScanFlow.kt:375-379`), and retakes are torch-off. So a torch-on saved calibration can classify torch-off retake samples.
- `scan.saved` here came from `load()` (`CAM/GuidedScanActivity.kt:183-185`).

Divergent pair: unit A builds the continuous review from the sentence and passes no saved calibration (or tag-gates it). Unit B follows the code and AD-10 line 304 and passes `load()` untagged. Retake stickers differ.

Suggested wording: limit "only to anchor, only on an equal tag" to the live continuous reader, and add that the continuous Quick Scan's review (and its retakes) falls back to the latest saved calibration, without comparing the tag, when the hand-off has no valid six centres.

## F2 (Medium): torch change omits revocation, and "Reset" is ambiguous

Text (line 272): "a torch change after centre evidence exists turns it off until Reset."

Evidence: `core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt:793-812`: the change sets `calibrationOff` **and** calls `revokeCalibrationAnchor()`, which clears the orientation, centre prototypes and net a calibration anchor built. Built-in and six-centre anchors stay. "Reset" is the mapper reset (`:446`, `:472`), not `ResetCalibration`, which AD-10 line 302 calls "the calibration reset".

Divergent pair: unit A stops consulting the calibration but keeps the net already anchored by it. Unit B revokes it. A third reader waits for `ResetCalibration`.

Suggested wording: "... turns it off until the Quick Scan map is reset, and revokes an orientation (and its net) that the calibration had anchored."

## F3 (Medium): run-scan colors have an unrecorded re-supply path, and a start-scan event without colors is unstated

Text (line 273): "They are set and expired only inside `SessionHost.dispatch` on the reducer's confined dispatcher: set when a start-scan event (...) is applied ... dropped when a session starts, restores or ends or goes idle (unless that same start event sets new ones)"

Evidence:
- A style restart of the same run survives its own drop only because the caller reads the held colors outside `dispatch` and passes them back in: `app/src/main/kotlin/dev/cubentia/app/ui/shell/AppShell.kt:482-484`. `SolvePlaybackStarted` is otherwise a drop (`app/src/main/kotlin/dev/cubentia/app/session/RunScanColors.kt:42-49`).
- Sibling restart *Use my cube* sends `fromAcceptedScan = true` with no colors, so they are dropped (`AppShell.kt:539`).
- `EditorEntered` is not in `startsOrRestores`, so a manual-editor `EditorEntered` with no colors on a physical session keeps the earlier ones (`RunScanColors.kt:33-49`; `app/src/main/kotlin/dev/cubentia/app/ui/lesson/LessonScreen.kt:1008`).
- `dispatch(runScanColors, event)` accepts any `CalibrationCenters` (`SessionHost.kt:759-773`). Copies also travel through `SolveFlowViewModel.kt:176`, `:219` and Intent extras (`app/src/main/kotlin/dev/cubentia/app/scan/RunScanColorsExtra.kt:8-21`).

Divergent pair: unit A adds a playback restart as a plain start event and loses the colors (obeys the rule). Unit B re-supplies `runScanColors()` (as `:483` does), a read-then-dispatch that the confined dispatcher does not make atomic, although the text says they are set only from an accepted scan's measurement. Likewise, one unit treats a colorless `EditorEntered` as replacing the colors with none; another keeps them.

Suggested wording: state that a restart of the same physical run's playback keeps them only by passing the held colors back with its start event, that a start-scan event without colors follows the keep/drop rules (so `EditorEntered` keeps them), and that callers pass only an accepted scan's measurement or that re-supply.

## F4 (Medium): the light guard's unit of rejection is wrong or ambiguous

Text (line 273): "a face read with them is evidence only when the captured centres show the light unchanged."

Evidence: `CAM/GuidedScanFlow.kt:49` returns an empty observation for the whole capture, and `:79` re-asks every captured face. `lightUnchanged` (`:116-127`) requires at least one plain centre and **every** plain centre within `StickerClassifier.CLOSE_CALL_DELTA_E` of the run color it claims; logo-only captures fail.

Divergent pair: unit A drops only the face whose centre drifted (or accepts a logo-centre face beside no probe). Unit B rejects all faces. The two give different Quick Check evidence for the same frames.

Suggested wording: "no face of a capture read with them is evidence unless at least one plain centre was captured and every plain centre is within the close-call ΔE of its run color."

## F5 (Medium): the tag rule does not bind swatch light to the tag

Text (line 272): "a saved calibration is tagged with the torch actually lit when it was saved"

Evidence: the tag is read at save time (`CAM/GuidedScanActivity.kt:1203-1204`, `CAM/GuidedScanFlow.kt:301-305`). It describes the six swatches only because the toggle is locked from the first kept swatch and *Keep* is blocked while a torch change is pending or failed (`CAM/GuidedScanFlow.kt:279-295`). `UpdateCalibration` checks plausibility only (`core/application/src/main/kotlin/dev/cubentia/application/usecase/UpdateCalibration.kt:11-12`) and accepts any tag, including none.

Divergent pair: a second calibration capture surface lets the torch change between swatches and tags at save. It obeys the rule, and `loadTorchless()` then serves torch-lit swatches as torch-off, or the reverse.

Suggested wording: add "all six swatches are sampled under that one torch state (the toggle locks from the first kept swatch, and no swatch is kept while a torch change is not yet applied)".

## Lesser notes (not counted)

- "only when `loadTorchless()` finds no calibration (a saved one always wins)": a `CalibrationLoad.Failed` is also treated as none, so the run colors are used (`app/src/main/kotlin/dev/cubentia/app/MainActivity.kt:272`, `:281`; `CAM/GuidedScanActivity.kt:184-187`). Another reader could block on a failed read.
- "The Guided 6-face Scan ... never light[s] the torch": true of its capture. A calibration opened from its review shows a working torch toggle that starts off (`CAM/GuidedScanActivity.kt:410-412`).
- "the camera reports applied": an unknown state counts as off, and it is sampled when the frame is processed (`CAM/ScanFrameSource.kt:747-756`).
