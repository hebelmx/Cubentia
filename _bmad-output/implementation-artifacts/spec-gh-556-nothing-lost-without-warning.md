---
title: 'GH #556: scan, skip check and editor lose nothing without warning'
type: 'bugfix'
created: '2026-12-05'
status: 'done'
route: 'oneshot'
review_loop_iteration: 0
followup_review_recommended: true
context: ['{project-root}/AGENTS.md']
warnings: ['multiple-goals']
---

<intent-contract>

## Intent

**Problem:** GitHub #556 lists six cases where the Learner can lose work or progress, or get a wrong result, without being told.

**Approach:** Fix each with the smallest behaviour consistent with EXPERIENCE.md and a test.

</intent-contract>

## Implementation Notes

Route: oneshot; the caller asked for the fixes unattended, so no approval checkpoint was held.

- Freeze: *Enter colors instead* is ignored while a finished result is held (same rule as *Close*, GH #501). Two route tests that read the hand-over fallback during that freeze now read it from the review that follows.
- Skip checks: every exit goes through `ShellCourse.endCheck`, which runs `SessionHost.endCheck` in `PlacementFlowViewModel`'s scope.
- Failed pass save: dialog with *Try again* and *Discard result*; kept in the view model, so it does not survive process death.
- Picker warnings: a line for a live practice under the check, and a line under a level that would newly skip the live 2-look Lesson's Stage (`ChooseEntryLevel.wouldSkip`).
- Editor: palette and paint-mode paints are ignored while a paint waits for its turn search; sticker selection still works.
- Camera failure: the replaced phase is remembered, so *Enter colors instead* reads it (hand-over, plain viewfinder and retake).
- No layout change to the camera preview.

## Verification

2026-12-05: `./gradlew --no-daemon spotlessCheck build :app:compileDebugAndroidTestKotlin` BUILD SUCCESSFUL. The new freeze, camera-failure and paint-hold tests fail with the old `GuidedScanActivity` and `ManualCubeEditor`; the Stage-check resume and failed-save tests fail with the exit write reduced to end-and-record. No device, emulator or TalkBack run.

**Residual risks:** a camera failure during a retake or a review-opened calibration, an Activity recreation mid-write and the new dialog and picker lines at 200% font are untested.

## Spec Change Log

## Review Triage Log

Blind Hunter layer, 2026-12-05.

- Stage-detail check over a live practice or 2-look Lesson gives no warning: medium, defer (not named by #556; only a LESSON has a Checkpoint). EXPERIENCE.md sentence narrowed: patch.
- *Not now* silently gave the pass up: low, patch (label *Discard result*, message says nothing is skipped).
- Failed save still navigates: low, reject; needs a local database write failure, the dialog tells the Learner, and the fix reorders three callers' navigation.
- Unsaved pass lost on process death: low, defer.
- Retry has no pending state: low, reject; a local write lasts milliseconds, and ending a Lesson in a passed Stage is the intended result.
- Save flag mixes session handling: false; `endCheck` returns only the `passSkipCheck` result, and Checkpoint read failures are caught inside `resumeCheckpoint`.
- Hand-over capture not covered under camera failure: low, patch (route test added).
- Retake and review-calibration camera failure, mid-write recreation and different-Stage retry untested: low, reject; recorded as not verified.
- Spec had no verification record: low, patch.
- Ignored input has no feedback: low, reject; same rule as the face transition (GH #546) and *Close* during the freeze (GH #501).
- Picker warning recomputed per recomposition: low, reject; nine Stages, one screen.
- `replacedByUnavailable` never cleared: false; the card offers only *Enter colors instead* and Close, so no later card can follow. Run line without the review after a camera failure: low, reject (debug log only).

## Product owner decision (2026-12-05)

The product owner accepted the new wording on 2026-12-05: the two level-picker lines and the failed-save dialog.
