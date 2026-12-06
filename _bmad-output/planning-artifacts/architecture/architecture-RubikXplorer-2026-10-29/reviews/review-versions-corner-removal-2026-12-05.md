# Reality check: spine update for the corner-code removal (GH #559), 2026-12-05

Lens: every factual statement added or changed in the uncommitted spine diff, checked against code and build-logic in this worktree (code commit c03532ce). Static reading only; no Gradle run.

## Verdict

PASS. No changed statement is contradicted by the code or build-logic. Two low wording notes on the diff; two stale statements that predate it.

## Verified

| Changed statement | Evidence |
| --- | --- |
| AD-9: Case recognition reads a whole cube from the Guided 6-face Scan or Manual Cube Editor through LastLayerMatcher; no model | RecognizeFlowViewModel (inputs Scan, Manual); RecognizeCase.fromCube is the only entry |
| AD-9: corner source set, LiteRtCornerDetector and two-corner Case capture removed | app/src/camera/corner/ absent; CornerLocator, StickerBlobDetector, CaseCaptureContract, CaseCapture, CornerHold, fromCorners deleted in c03532ce; no live Kotlin reference to the deleted types (only comments, and the diagnostics names onCaseCaptured/discardCaseCapture, now used for the guided scan) |
| AD-9: model moved to tools/corner-model/ for offline tooling; no build composes it | tools/corner-model/corner_keypoints.tflite (406,100 B); used by corner-model scripts, tools/sticker-model, tools/label-audit; no reference in Gradle or build-logic main |
| AD-9 / AD-10: remaining torch-less readers; load() only for the live continuous fallback and calibration screen | GuidedScanActivity.kt:180-183; MainActivity.kt:262 (partial Quick Check); CalibrationRepository.kt KDoc lists the same readers |
| AD-18: LiteRT added when isLiteRtEnabled (continuous model composed); one model source set | FeatureFlagLevels.isLiteRtEnabled = isContinuousModelEnabled; ReleaseConventionPlugin composes only src/camera/continuous |
| AD-18: release and benchmark ship at most one model | Only two .tflite files in the tree; only the sticker-center one is under app/src; both build types use releaseLevels |
| AD-18: the named gates enforce composition and size rules in CI | ci.yml:228 runs checkCameraSize, check{Release,Benchmark}CameraClasspath and ShadowReader |
| AD-18: cornerR8 remains an opt-in, never-shipped R8 test build of the sticker-center detector | ReleaseConventionPlugin (-Pcubentia.cornerR8=true, testBuildType); ci.yml:273 assembles it; run-cornerr8-instrumentation.sh runs LiteRtStickerCenterDetectorDeviceTest |
| History: SCP 2026-12-04 had kept the corner code for debug and cornerR8, removal deferred | SCP 2026-12-04 sections 2 and 4 |
| Stack row: continuous set gated on QUICK_SCAN, 369.4 KB, LiteRT 2.3.2 | asset is 378,288 B; libs.versions.toml:41 |
| Source tree: StickerCenterDetector seam under camera kotlin; corner line removed | app/src/camera/kotlin/dev/cubentia/app/camera/StickerCenterDetector.kt; BindsOptionalOf in CameraModule.kt |

## Findings

1. Low, introduced by the diff. AD-18 note says the corner source set "is removed with its model" and the Stack row says "legacy corner source set and model removed", while AD-9 says (correctly) that the model file moved to tools/corner-model/. "Removed from the app build" would avoid reading it as deleted.
2. Low, introduced by the diff (rewording). "Ships at most one model" is true by composition, but the three gates named next to it do not reject an arbitrary second .tflite: ShadowReaderPolicy matches only sticker_reader*.tflite, CameraClasspathPolicy checks dependencies, CameraSizePolicy checks size and forbidden artifacts. The sentence now claims only "composition and size rules", so it is not false; no change required.
3. Low, predates the diff. Deferred section (spine line ~579): "Release keeps every camera flag OFF until Story 10.11 raises one." FeatureFlagLevels has release CAMERA_SCAN and CASE_RECOGNITION at GA, QUICK_SCAN and PLACEMENT at BETA.
4. Low, predates the diff. AD-18 composition bullet and the source tree list app/src/camera/assets/; the directory does not exist (build-logic still registers the path; the only asset directory is continuous/assets).

Note, no action needed: after #559, LastLayerView.partial has only test callers; AD-19 "Partial views return the full candidate set" remains a true property of the matcher.
