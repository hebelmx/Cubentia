# Reality-check review: AD-9 saved-calibration torch rule and run-scan colors

- **Date:** 2026-12-03
- **Lens:** every factual statement in the uncommitted ARCHITECTURE-SPINE.md diff checked against the Kotlin code (`app/src/main`, `app/src/camera`, `core/*`).
- **Scope:** the two new AD-9 bullets and the new Ownership Matrix row only.
- **Not done:** no Gradle run (tests read, not executed), no device check, no web research (no technology or version claim).

## Verdict

**PASS WITH FIXES.** The run-scan colors set and expiry rules and the Ownership Matrix row match the code apart from small gaps. Two statements in the torch rule are broader than the code: Quick Scan does use the saved calibration for more than anchoring, and the Guided 6-face Scan can light the torch in its calibration phase. No critical finding.

## Findings

Paths: `A` = `app/src/camera/kotlin/dev/cubentia/app/camera`, `M` = `app/src/main/kotlin/dev/cubentia/app`, `D` = `core/domain/src/main/kotlin/dev/cubentia/domain`.

### F1 (high): Quick Scan does not use the saved calibration "only to anchor"

Text: "The continuous Quick Scan uses the saved calibration only to anchor the cube's orientation, and only while the tag equals the torch the camera reports applied".

This holds for the live mapper only (`D/recognition/continuous/ContinuousFaceletMapper.kt:1650-1656`, `SavedCalibrationAnchor.kt:46-47`). Quick Scan's own review also reads it, with no tag check:

- `A/GuidedScanActivity.kt:1064-1066` `reviewCalibration`: `handoff.calibration?.takeIf(isValid) ?: saved`. It is used by completion (`:1022`), *Review and Correct* (`:1045`) and the no-steps-left hand-over (`:1081`). `saved` comes from `load()` (`:183-185`).
- A retake from that review (offered in Quick Scan, `:429-433`) classifies the new faces with it: `A/GuidedScanFlow.kt:372-387` (`saved = before.calibration`) into `D/recognition/ScanReview.kt:225-248` (`SelfCalibration.from(merged, fallbackSaved)`). It also drives the calibration offer (`GuidedScanFlow.kt:382`).

An early review has no valid hand-off calibration unless all six centres were measured (`ContinuousFaceletMapper.kt:744-752`), so a torch-on saved calibration can supply colors to a torch-off retake. The reader list ("hand-over and Case capture ... do not compare its tag") therefore omits Quick Scan's review and its retakes. A builder could add a tag check there believing it restores the rule, or assume none of these paths exist.

**Fix:** "The live continuous reader uses it only to anchor ... Quick Scan's review (when the hand-off has no six-centre calibration) and its retakes, the face-by-face hand-over and Case capture read the latest saved calibration (`load()`) and do not compare its tag."

### F2 (medium): "never light the torch" is false for the calibration phase opened from a Guided 6-face Scan

Text: "The Guided 6-face Scan (a full Quick Check included) and the partial Quick Check never light the torch".

Face capture never lights it. But the Guided review offers calibration; it opens with the torch off (`A/GuidedScanActivity.kt:402-416`), shows the toggle on a flash device (`GuidedScanFlow.kt:268-276`, `GuidedScanScreen.kt:350-357`), and the Learner can turn it on until the first kept swatch (`GuidedScanActivity.kt:280`, `:366-367`, `:663`). That is why `guidedCalibration` exists for a torch-on save from that screen (`GuidedScanFlow.kt:36`, `GuidedScanActivity.kt:1210-1212`). The code comments at `:411` and `GuidedScanFlow.kt:32` use the same shorthand. The partial Quick Check has no review, so the claim holds for it. "Never use a torch-on one" and "a torch-on save keeps the torch-off one" are true (`M/data/RoomCalibrationRepository.kt:22-34`, `CalibrationDao.kt:74-75`).

**Fix:** "never light the torch to capture faces (the calibration phase opened from a Guided review starts with it off; the Learner may turn it on)".

### F3 (low): a failed read also counts as "no saved calibration"

Text: "when it read without a saved calibration (none saved, or only a torch-on one)" and "only when `loadTorchless()` finds no calibration (a saved one always wins)".

`CalibrationLoad.Failed` (`M/data/RoomCalibrationRepository.kt:38-45`) is cast away to null at `A/GuidedScanActivity.kt:184-187` and `M/MainActivity.kt:269-281`. After a failed read, a Guided scan returns run-scan colors (`GuidedScanActivity.kt:839`, `:1158`) and a partial Quick Check uses them, even though a calibration may be saved.

**Fix:** "(none saved, only a torch-on one, or the read failed)".

### F4 (low): a start-scan event sets colors only when it carries measured ones

Text: "set when a start-scan event (`EditorEntered`, or `SolvePlaybackStarted` with `fromAcceptedScan`) is applied and leaves an active session that is not awaiting confirmation".

`M/session/SessionHost.kt:769-774` also requires `runScanColors != null`. An `EditorEntered` without colors, such as the Lesson's manual editor (`M/ui/lesson/LessonScreen.kt:1008`), keeps the held colors (it is not in `startsOrRestores`, `RunScanColors.kt:42-49`). A `SolvePlaybackStarted` without colors drops them. Relatedly, an accepted full Quick Check that answers a pending request is dispatched as `QuickCheckObserved`, and its measured centres are discarded (`MainActivity.kt:200-235`); only the awaiting-confirmation path (`:203-211`) passes them.

**Fix:** "set when a start-scan event that carries measured centres ... is applied".

### F5 (low): the cited SCP is not in the tree

Both new bullets cite "SCP 2026-12-03 po-decisions-508-documents". No `sprint-change-proposal-2026-12-03-po-decisions-508-documents.md` (nor any file matching `*po-decisions-508*`) exists in this worktree, and `git log --all` shows none. Only the spine, UX documents and memlogs name it.

**Fix:** add the SCP in the same change, or confirm where it lands.

## Statements verified as true

- Tag = torch actually lit at save (flash unit, wanted, applied): `GuidedScanFlow.kt:301-305`, `GuidedScanActivity.kt:1203-1204`. Untagged counts as torch-off: `SavedCalibrationAnchor.kt:47`, `CalibrationDao.kt:74`.
- The mapper gets the applied torch (`ScanFrameSource.kt:748-757`); a change after centre evidence turns the calibration off until `reset()` and revokes its anchor (`ContinuousFaceletMapper.kt:471-472`, `:793-801`).
- Guided 6-face Scan, full and partial Quick Check read `loadTorchless()` (`GuidedScanActivity.kt:183-184`, `MainActivity.kt:272`). Hand-over (`GuidedScanActivity.kt:599`, `:843`) and Case capture (`:193-198`) use the `load()` result with no tag comparison (`D/recognition/CaseCapture.kt:29-75`). `QuickScanClassification.match`, which compares the tag, has no app caller.
- Run-scan colors: one `@Volatile` field in `SessionHost` (`:208`), written only in `dispatch` on the `limitedParallelism(1)` dispatcher (`:113`, `:763-775`), before the state is published; not in snapshot, Checkpoint or any store.
- Keep and drop rules match `RunScanColors.kt:14-49` (ignored event keeps; inactive, start, restore, end, awaiting confirmation, switch back to virtual drop).
- Consumers: only the partial Quick Check uses them as a reference (`MainActivity.kt:281`, `QuickCheckCapture.kt:48-53`, `GuidedScanActivity.kt:187`, `:832`, `:1188-1190`). `AppShell.kt:482-484` reads them only to carry them over a solution-style restart. The light-unchanged guard is `GuidedScanFlow.kt:49`, `:79`, `:116-128`.
- The continuous Quick Scan never receives them: its intent carries no extra (`ScanLauncher.kt:27`, `CameraScanLauncher.kt:42`), and the frame source is fed `scan.saved` only (`GuidedScanActivity.kt:670-671`).
- Ownership Matrix row: writer and "memory only (never persisted)" are correct.
