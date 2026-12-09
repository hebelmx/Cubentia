- source_spec: `_bmad-output/implementation-artifacts/spec-10-22-quick-scan-captures-promptly-once-the-cube-is-in-view.md`
  summary: Applying the exposure and white-balance lock options to the camera is executed by no test.
  evidence: Needs a bound camera; verify in the Story 10.22 device session with a recorder burst showing one exposure level per hold and the observed-lock diagnostics line.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-22-quick-scan-captures-promptly-once-the-cube-is-in-view.md`
  summary: A locked exposure that leaves the faces unreadable has no re-meter trigger (unverified, would be medium).
  evidence: Settle it with a device hold: `steadyRestart reason=quality` repeating under `lock=on` until the cube is lost means the hold stalled.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-22-quick-scan-captures-promptly-once-the-cube-is-in-view.md`
  summary: White balance is locked on a settle signal that follows exposure only (unverified, would be medium).
  evidence: Settle it by logging the AWB state at lock time on both devices; an unconverged state at lock confirms it.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-22-quick-scan-captures-promptly-once-the-cube-is-in-view.md`
  summary: Hand-held capture needs all three faces ACCEPTABLE; in burst handheld-2 one face is readable in 21 of 120 frames, so no steady window completes as recorded.
  evidence: Pre-existing quality gate, outside Story 10.22; it is the likely blocker for the 10 s hand-held target and needs a PO decision.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-22-quick-scan-captures-promptly-once-the-cube-is-in-view.md`
  summary: The hold-2 turn check has no recorded evidence of a really turned logo cube capturing (unverified, would be medium).
  evidence: Settle it with hold-2 timelines (poseRejected / poseAccepted / capture) from the device session on the stickered Rubik's cube.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-22-quick-scan-captures-promptly-once-the-cube-is-in-view.md`
  summary: The steady, settle and re-meter thresholds are fitted and checked on five bursts from one Lenovo.
  evidence: Re-check on Galaxy S24 FE bursts during the device session; neither re-meter bound has a recorded case that should trigger it.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-37-e9-saved-calibration-anchor.md`
  summary: The continuous session recorder stores neither the torch state nor the saved calibration of each frame, so a scan anchored by the saved calibration does not replay identically (replayContinuousSession runs the calibration-less path).
  evidence: `frames.jsonl` has no torch or calibration field; changing the session format is out of scope for E9. Add both if a calibration-anchored recording must replay.
  closed: 2026-12-07, superseded by Story 10.42. The saved-calibration anchor and the mapper replay (`replayContinuousSession`) are removed; the free-order reader reads no saved calibration and no torch state, so a recording has nothing of them to replay.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-37-e9-saved-calibration-anchor.md`
  summary: The exported `CalibrationCenters` of a continuous scan (`ContinuousScanHandoff.calibration`) carries no torch tag. Today it is only read in memory, by the review's calibration and the Guided hand-over, and no path persists it.
  evidence: `exportHandoff` builds `CalibrationCenters` without `torchOn`. Risk only for a future save path: a calibration saved from it under a lit torch would count as torch-off and never match with the torch on.
  closed: 2026-12-07, superseded by Story 10.42. The mapper's `exportHandoff` is removed; the free-order scan's export carries no calibration (`ContinuousScanHandoff.calibration` is null), so there is nothing untagged to save.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-37-e9-saved-calibration-anchor.md`
  summary: A printed logo on a centre sticker may make the saved-calibration match fail, because every observed centre is judged and none is skipped as guarded.
  evidence: Unverified (medium if true; it fails safe). Settle with a device recording of a logo cube, comparing the logo centre's standard Lab with its saved centre against `MAX_CENTRE_DELTA_E`.
  closed: 2026-12-07, superseded by Story 10.42. The saved-calibration match (`SavedCalibrationAnchor`, `MAX_CENTRE_DELTA_E`) is removed; the live scan compares no centre with a saved calibration.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-37-e9-saved-calibration-anchor.md`
  summary: No test or measurement shows that a calibration saved by the calibration screen passes the continuous scan's match, whose Lab comes from a different sampling path.
  evidence: Unverified (medium if it never passes). The tests build calibrations from the mapper's own Lab. Settle with a calibration saved on the Lenovo and a recording of the same cube under the same light.
  closed: 2026-12-07, superseded by Story 10.42. The continuous scan's match is removed with the mapper; the live scan no longer reads the saved calibration at all.

- source_spec: `{project-root}/_bmad-output/implementation-artifacts/spec-10-11-raise-a-camera-feature-above-off-for-a-release.md`
  summary: AGENTS.md summary and policy still say release camera flags stay OFF; refresh through bmad-project-context after 0.11.0 merges.
  evidence: An agent following the stale rule could revert the release levels.
- source_spec: `{project-root}/_bmad-output/implementation-artifacts/spec-10-11-raise-a-camera-feature-above-off-for-a-release.md`
  summary: PR CI runs no release/benchmark ELF alignment check, release unit tests or release lint although release now ships native camera and LiteRT libraries.
  evidence: ci.yml app-release-checks; both ELF alignment tasks passed locally 2026-11-30.
- source_spec: `{project-root}/_bmad-output/implementation-artifacts/spec-10-11-raise-a-camera-feature-above-off-for-a-release.md`
  summary: No automated test runs LiteRT sticker-center inference against R8 output on the release path.
  evidence: Release smoke only launches the app; PR CI only assembles cornerR8.
- source_spec: none
  summary: Add *Exp +* and *Exp −* exposure compensation buttons to the continuous Quick Scan and the Guided Scan (GitHub #477).
  evidence: Split from the cube-metering change by the product owner on 2026-12-01, to be built after it; #477 stays open for both.

- source_spec: `_bmad-output/implementation-artifacts/spec-gh-477-meter-exposure-focus-on-cube.md`
  summary: A false face fitted on the background could stretch or move the area the camera meters in continuous Quick Scan.
  evidence: Unverified (medium if true). No detached or tiny second face appears in the four 2026-12-01 recordings; settle with a recording on a cluttered background.

- source_spec: `_bmad-output/implementation-artifacts/spec-gh-477-meter-exposure-focus-on-cube.md`
  summary: The deferred *Exp +* and *Exp −* buttons entry (GitHub #477) is not to be built for now.
  evidence: Product owner, 2026-12-01: exposure controls deemed not needed at the moment; #477 is closed.

- source_spec: `_bmad-output/implementation-artifacts/spec-gh-545-editor-advance-to-unset.md`
  summary: Paint mode can leave the selection on a sticker it just filled, so a plain tap after leaving paint mode repaints it.
  evidence: ManualCubeEditorState.paintAt keeps the selection (approved #249 behaviour) whether or not it filled it; pre-existing.

- source_spec: `_bmad-output/implementation-artifacts/spec-10-39-free-order-face-scan-reader-in-core-domain.md`
  summary: The side tiles of a free-order scan keep their place and number, but their colours still change between decodes and a face split in two groups can count as two sides; Story 10.40 must show them as provisional.
  evidence: After `FreeFaceTiles` (2026-12-07) the count no longer drops (0 of 563 decodes on the 56 in-repo recordings, 5 before). On the 33 recordings that finish, a tile's centre colour still changes in 147 of 1,406 tile updates, as the first palette gives way to the named colours and as groups form and dissolve. Decodes and accepts are not affected.

- source_spec: `_bmad-output/implementation-artifacts/spec-10-40-quick-scan-screen-runs-on-the-free-order-reader-debug-build.md`
  summary: When a side seen earlier drops out of the reads the scan keeps, the screen shows "Sides seen: 6/6" with the cue "Turn the cube to show every side (6 of 6 seen)."
  evidence: The tile count never goes down (Story 10.39) while the reader's cue follows the last decode; on the 56 in-repo recordings this happened in 2 of 563 decodes. A fix needs a new text or a change in the reader.

- source_spec: `_bmad-output/implementation-artifacts/spec-10-41-fix-mirror-pair-accept.md`
  summary: The free-order reader still accepts a wrong cube when the wrong two-face votes are well coloured and the same for three decodes in a row; the vote threshold (colour margin 5) rests on three reads of one session. The three decodes are not independent: the reader accumulates its reads, so consecutive decodes count largely the same votes and the rule is close to a short delay, which is why stable wrong votes are not caught.
  evidence: 2 simulated wrong accepts remain of 250 near-solved cubes simulated from the first-round recordings (3 before the fix), both from source `20261207-124915-sm-s721u1`, whose own truth is in doubt; 0 wrong of 2,550 near-solved cubes from the 34 older sources. `FreeFaceAssemblerTest` pins the case (a uniform face read clearly as red settles the mirror, flagged `uniqueByVotes`). Settle with the re-record; if it recurs, the options are a higher vote count or votes from more than one view.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-41-fix-mirror-pair-accept.md`
  summary: No recording shows what the fixed reader does after the frame the first reader accepted on: the scan the Lenovo accepted wrong and three near-solved scans it accepted right are "not accepted within the recording" in the replay.
  evidence: `scoreFreeOrderSessions` on `docs/evidence/quick-scan-2026-12/free-order-2026-12-07`: replay 13 right, 0 wrong, 5 not accepted (device: 16, 1, 1). Recordings end at the device's accept. Only the re-record on both devices shows it, and whether the median stays under 15 s with near-solved cubes (about 2 s later in simulation).
- source_spec: `_bmad-output/implementation-artifacts/spec-10-41-fix-mirror-pair-accept.md`
  summary: While a cube that is unique only by votes waits for its third decode, the screen keeps the cue "Tilt the cube so two sides show at once."; the spec allowed no new cue.
  evidence: `FreeFaceCue.ShowTwoSides` now has four reasons. The wait is two decodes (about 2 s) when the reads stay the same. Judge it in the re-record; a different text would be a UX change.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-41-fix-mirror-pair-accept.md`
  summary: The session recorder now writes the reader revision (`readerRevision`) into the manifest and `uniqueByVotes` into a decode line; neither has been written by a device yet, and the decode time with the second search is not measured on a device.
  evidence: Unit tests only (`FreeOrderSessionTest` for the format; `ContinuousSessionWriterTest` in the app asserts that a saved free-order session has `readerRevision` equal to the reader's and is not excused from its replay check). Check the first re-recorded session: manifest `"readerRevision": 2`, replay check 0 differing, and `decodeMs` in the stage timings against the 10.40 numbers.

- source_spec: `_bmad-output/implementation-artifacts/spec-10-42-release-uses-the-free-order-reader-the-continuous-mapper-is-removed.md`
  summary: The kept-face hand-over from Quick Scan to the Guided scan is fed by no live path. *Scan face by face* still opens the hand-over viewfinder, but always with an empty hand-off (the free-order reader places no face before it accepts the cube), so Guided asks for all six faces.
  evidence: Still in the code, but never reached with a kept face (the `:core:domain` parts keep their tests in `ContinuousHandoffTest`; the app's tests of a kept-face hand-over went with the mapper): the kept-face branches of `ScanAssembler.assembleHandover`, `GuidedScanController.handOver` and `handoverReview`/`handoverCenters`, `ContinuousScanHandoff.toFallbackStickers`, and `keptColors` on the viewfinder. Left in place because Story 10.42 may not change the Guided 6-face Scan; removing them is a separate decision.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-42-release-uses-the-free-order-reader-the-continuous-mapper-is-removed.md`
  summary: Scan Review keeps two things only the removed *Review and Correct* route used: `ScanReview.checkFirst` (the stickers to check first) and `ScanReviewScreen`'s `onBack` (Back leaves an early review at once). No caller passes either any more.
  evidence: `GuidedScanActivity` was their only caller. They are in `:core:domain` and `app/src/main` with their own tests; removing them changes Scan Review, which was outside Story 10.42.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-42-release-uses-the-free-order-reader-the-continuous-mapper-is-removed.md`
  summary: Mapper-era sessions (44 device recordings under `docs/evidence/quick-scan-2026-12/` and the two synthetic sessions in `Fixtures/continuous/`) can no longer be replayed to their recorded `snapshots.jsonl`: nothing reproduces the mapper's snapshots.
  evidence: Their files still decode (`ContinuousSessionJsonTest`), their frames still run through the free-order reader (`FreeFaceParityTest`, `replayFreeFace`), and `scoreFreeOrderSessions` names them as mapper-era and does not score them. A question about what the mapper did on a frame can only be answered from the recorded snapshots or from a checkout before Story 10.42.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-42-release-uses-the-free-order-reader-the-continuous-mapper-is-removed.md`
  summary: The Quick Scan screen keeps the place of *Review and Correct* as an invisible, disabled button (not drawn, not tappable, no TalkBack node), so the tiles and the other actions sit where they sat before; `btn.quick-scan.review-and-correct` stays in `en.json` because that place is sized by its label.
  evidence: The free-order screen already had the hidden button taking its place (Story 10.40). Removing the place moves the tiles and buttons on screen, which Story 10.42 may not decide: it needs a product-owner call and new layout and large-font evidence.
  closed: 2026-12-08, done by product-owner order. The place and its label measuring are removed from `ContinuousQuickScanScreen` and `btn.quick-scan.review-and-correct` from `en.json`; the screen has three actions (Reset, Scan face by face, Enter colors instead), pinned by `ContinuousQuickScanScreenTest` and `ContinuousQuickScanLargeFontTest`.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-42-release-uses-the-free-order-reader-the-continuous-mapper-is-removed.md`
  summary: The debug timing lines (`quickScan timing`) keep a `mapMs=` field that is now always `-`.
  evidence: `evaluateQuickScan` (`QuickScanMeasurement`) parses the fixed field order and older logs have a value there; dropping the field needs the parser and its fixture changed together.
- source_spec: `_bmad-output/implementation-artifacts/spec-10-42-release-uses-the-free-order-reader-the-continuous-mapper-is-removed.md`
  summary: The device test `LiteRtStickerCenterDetectorDeviceTest` keeps its p50 limits (50 ms on the Lenovo, 20 ms on the Galaxy) over 60 frames, although the free-order reader decodes at most about once a second, so a slow decode cannot fail it.
  evidence: A median over 60 frames holds only one or two frames with a decode. In Story 10.42 the test was moved to the free-order pipeline and compiled (`:app:compileDebugAndroidTestKotlin`), not run on a device. A limit on the decode needs a p95 or a per-decode check and a device run.
- source_spec: `_bmad-output/implementation-artifacts/spec-gh-506-plan-move-feedback-and-half-turns.md`
  summary: In Physical mode, a Move entered after the Learner reports a mismatch keeps the mismatch evidence Diagnosis even when it follows the Guided recovery plan.
  evidence: Reduce.kt commitPhysical builds `own` from evidenceDiagnosis when `reported`, independent of planLeft; pre-existing on the reported path (review 2026-12-09).
- source_spec: `_bmad-output/implementation-artifacts/spec-gh-506-plan-move-feedback-and-half-turns.md`
  summary: A Move that replaces a confirmed plan Move on the mismatch ladder is matched against the plan that already advanced past the replaced Move.
  evidence: planAfter(state, move) reads the plan from `state`, while the replaced history comes from `base`; isPlanMove did the same before GH-506 (review 2026-12-09).
- source_spec: `_bmad-output/implementation-artifacts/spec-gh-507-glyph-letters-silent.md`
  summary: The 2D net's stickers (Net2DRenderer, Free Cube and Solution Playback 2D view) have no spoken colour description; with glyphs on they used to expose only a bare letter, now nothing.
  evidence: Net2DRenderer Sticker sets only custom semantics (stickerColor, stickerGlyphInk), no contentDescription; whether a parent describes the net as a whole was not checked. A spoken net is new UX for the PO.
- source_spec: `_bmad-output/implementation-artifacts/spec-gh-507-glyph-letters-silent.md`
  summary: EXPERIENCE.md says only that "a review net sticker's glyph is drawn only"; it should say every colour-blind glyph is drawn only (amend through bmad-ux).
  evidence: GH #507 glyph change of 2026-12-09 silences the glyph at StickerGlyph and in SeenStrip, for all sites.
