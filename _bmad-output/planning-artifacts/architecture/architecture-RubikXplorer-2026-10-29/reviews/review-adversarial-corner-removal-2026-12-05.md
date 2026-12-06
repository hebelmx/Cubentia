# Adversarial review: spine diff for the corner-capture removal (GH #559, c03532ce)

Date: 2026-12-05. Scope: the uncommitted diff of ARCHITECTURE-SPINE.md. Question: can two units each obey the changed ADs and still build incompatibly because of this diff?

## Verdict

PASS with minor fixes. No critical or high hole. The diff matches the code: no `app/src/camera/corner/`; `continuousModelFlags = {QUICK_SCAN}` and `liteRtFlags` equals it; `cornerR8` composes the sticker-center detector; `StickerCenterDetector` is in `app/src/camera/kotlin`; the model is at `tools/corner-model/corner_keypoints.tflite`; `RecognizeCase` has only `fromCube`. The calibration reader lists (AD-9, AD-10) lose no live reader, because Case recognition falls under the Guided 6-face Scan.

## Findings

### 1. Low-medium. "At most one model" is stated as a consequence, not a rule, and nothing checks it. Introduced by the diff (rewrite of the AD-18 "Thus" bullet).

The old sentence named what must be absent (`0` `corner_keypoints.tflite` bytes). The new one says release and benchmark ship "at most one model", derived from "one model source set". It does not follow: `app/src/camera/assets/` (and `app/src/main/assets`) are composed into releases and no rule forbids a model there. Unit A adds a second `.tflite` to `app/src/camera/assets/` for a camera feature and passes every named gate: `ShadowReaderPolicy` rejects only `sticker_reader*.tflite`, `CameraClasspathPolicy` looks at dependencies, and the size checks react only to the budget. Unit B builds on "one model, in `continuous/`, gated on `QUICK_SCAN`". The next sentence claims only "composition and size rules", so it does not overclaim, but the invariant has no owner.

Fix: make it a rule, for example "The only model any build composes is in `app/src/camera/continuous/assets/`; another model or model source set needs an AD-18 amendment." Say it is not gate-enforced, or leave a gate to a story.

### 2. Low. AD-9 lets Interpreter code live anywhere in `app/src/camera/`, but LiteRT is on the classpath only with `continuous/`. Predates the diff.

AD-9 (Quick Scan bullet, unchanged): "All `org.tensorflow.lite.Interpreter` calls live inside `app/src/camera/`". AD-18: LiteRT is added only when the continuous model is composed. A unit that puts an Interpreter helper in `app/src/camera/kotlin` obeys AD-9 and breaks a camera build with `QUICK_SCAN` OFF (the `CASE_RECOGNITION`/`CAMERA_SCAN`-only composition). The corner set had hidden nothing here, but with one model source set the rule can now simply say `app/src/camera/continuous/` (check the R8 keep-rule wording with it).

### 3. Low. The Case recognition path has no stated acceptance or session-isolation rule. Predates the diff (SCP 2026-12-04 amendment).

AD-9 says Case recognition reads "a whole validated cube". The UNCERTAIN-sticker and revision gates are written as reducer rejections of `ScanAccepted`, which Recognize never dispatches. SCP 2026-12-04 also requires that recognizing never writes the Learner's solve or lesson session; the spine does not say so ("Only the caller dispatches it" permits the caller to dispatch). The code obeys both intentions as far as read here for the session (`RecognizeFlowViewModel`: the accepted cube "goes nowhere else"). Two later callers of the scan flow could differ. Fix, if wanted: one clause in the Case recognition bullet, "the caller dispatches nothing; the cube is accepted under the scan review's confirmation rule".

### 4. Note. Stale neighbour text. Predates the diff.

Under Deferred, "Release keeps every camera flag OFF until Story 10.11 raises one" contradicts the AD-18 and Stack text on shipped `QUICK_SCAN`/`CASE_RECOGNITION` levels. Not caused by the removal.

## Checked, no hole

- Torch rule and `loadTorchless()` reader lists: the removed entry had no entry point; the remaining wording is consistent between AD-9 and AD-10.
- `cornerR8`: the diff states its remaining purpose, so the misleading name does not invite deletion or a revived corner set.
- No other spine mention of the corner pipeline reads as current (remaining ones are dated history).
- The `.memlog.md` entry matches the diff (no AD added or renumbered).
- Not verified: no Gradle run; the Guided review's UNCERTAIN gate for the Recognize caller was not traced in code.
