---
title: 'GH #556 leftovers: camera card, skip-check warnings and unsaved pass lose nothing without warning'
type: 'bugfix'
created: '2026-12-05'
status: 'done'
route: 'oneshot'
review_loop_iteration: 0
context: ['{project-root}/AGENTS.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** After PR #564, GitHub #556 still has five ways to lose scanned faces, a Lesson, a practice or a passed check without being told. The user asked on 2026-12-05 to fix them in order of importance.

**Approach:** (1) *Enter colors instead* on the camera-unavailable card after the live Quick Scan carries what it read; (2) *Close*/Back on that card asks before dropping faces and restores the review under a retake or review-opened calibration; (3) a Stage skip check over a live practice or 2-look Lesson warns; (4) a level choice that ends a live Course Lesson says so; (5) an unsaved passed check survives a process death by the system. Reuse the wording the product owner already accepted.

</frozen-after-approval>

## Implementation Notes

- `GuidedScanActivity`: the card acts on the phase it replaced (`shownOrReplaced`); `exportContinuous` also runs from the card that replaced the live scan; `switchToFaceByFace` is guarded against a stale tap there.
- Wording reused: `msg.entry-level.check-ends-lesson`, `check-ends-practice`, `choice-ends-lesson`. EXPERIENCE.md updated.
- `PlacementFlowViewModel` keeps the unsaved pass in `SavedStateHandle` (not across a force stop or swipe from recents on every device).
- No layout or camera input change.
- Closed and pruned the five `spec-gh-556-nothing-lost-without-warning.md` entries in `deferred-work.md`.

## Verification

2026-12-05: `./gradlew --no-daemon spotlessCheck build :app:compileDebugAndroidTestKotlin` passed. No device, emulator or TalkBack run.

**Residual limits:** a pass that fails to save after the Activity has stopped may not reach the saved state; Back or Close on the card over a review-opened calibration has no test; the state restoration test does not round-trip a Bundle.

## Review Triage Log

Blind Hunter, 2026-12-05.

- Back left a calibration still saving: low, patch.
- Stale *Reset* tap could wipe the map behind the card: low, patch.
- Debug recording session not told of a camera failure: low, reject (debug only).
- Back on the card during a hand-over asks instead of returning to Quick Scan: false as a defect; there is no camera to return to, and asking is the intent.
- A completed scan whose camera fails before the review skips it: low, reject; a window of moments, and the Editor gets every sticker.
- Death during the first write, a backgrounded failure, or two concurrent check writes can lose the saved pass: low, reject; each needs a failing database write plus a further rare event.
- No Bundle round trip in the restoration test: low, reject (library behaviour).
- The new `objectiveMet` filter removed the 2-look level line in a case that had it: medium, patch (filter removed).
- Warning rule written twice: low, patch.
- Missing tests for calibration-card and hand-over variants: low, reject; recorded above.
- Records out of step: low, patch.
