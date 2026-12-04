---
title: 'GH-499: Quick Scan screen behaviour, small windows and accessibility follow-ups'
type: 'bugfix'
created: '2026-12-03'
status: 'done'
baseline_revision: 'd794ff77051329b8ddc5d512acb368376eec499b'
review_loop_iteration: 0
followup_review_recommended: true
context: []
warnings: ['multiple-goals', 'oversized']
deferred:
  - summary: >-
      Outlines placed on the old preview stay after a resize and are averaged into the first current frame.
    evidence: |-
      ContinuousQuickScanFlow.next averages a new quad with the stored one; nothing clears outlines when the preview changes.
    location: >-
      app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanFlow.kt
    severity: low
  - summary: >-
      Enter colors instead on the camera-unavailable card reached during a Quick Scan hand-over opens a blank Editor.
    evidence: |-
      GuidedScanFlow.fallbackStickers returns null for GuidedScanPhase.Unavailable although the hand-over's reading is still held.
    location: >-
      app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanActivity.kt
    severity: low
  - summary: >-
      The calibration panel offered from a review still scrolls, although it is a scan screen.
    evidence: |-
      Unchanged from base; found while removing this story's scrolling (docs/evidence/gh-499/README.md, Deferred).
    location: >-
      app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanScreen.kt
    severity: low
  - summary: >-
      On a landscape phone at 200% font the hand-over viewfinder draws its small net as a dot.
    evidence: |-
      docs/evidence/gh-499/screens/emulator-handover.png; this story did not change that screen.
    location: >-
      app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanScreen.kt
    severity: low
---

<intent-contract>

## Intent

**Problem:** GitHub #499 lists open Quick Scan follow-ups: the conflict/twist haptic is unlimited and equals the completion pulse on API 29; a calibration saved from an early review carries that review's corrections into later scans; *Enter colors instead* in the hand-over Guided viewfinder drops what Quick Scan read of faces it did not keep; a frame in flight across a preview resize draws old-size outlines; a *Scan face by face* tap before the calibration load is reset; and landscape-at-200%-font reachability and TalkBack speaking the unavailable card once are unproven.

**Approach:** Fix the five behaviour defects in the camera source set with tests, then record emulator evidence for the two proof items (fixing the layout only if a button cannot be reached).

## Boundaries & Constraints

**Always:** Camera code stays in `app/src/camera/`. Evidence uses the main app from its real entry point (Solve tab > Quick Scan), headless emulator on port 5580 only, every adb call with `-s emulator-5580`. Gradle always with `--no-daemon`. Visible changes get before/after evidence under `docs/evidence/gh-499/` with a short README. Product-owner decisions 2026-12-03: *Enter colors instead* from the Guided viewfinder pre-fills the editor with what Quick Scan read; emulator TalkBack evidence is accepted for the unavailable card; its forcing method is a temporary, never committed, corrupt model asset.

**Never:** Out of scope: `epic-10-deferred-10.32-talkback-device-pass` and the already ticked items (a saved calibration still restarts Quick Scan with an empty map; no 2-corner code moves; tiny-window items; first-open flash). No physical devices. No edits to planning artifacts, `sprint-status.yaml`, `_bmad/`, `.claude/skills/`. No new Learner text. Never fill a sticker Quick Scan did not read. No debug-only launcher as acceptance path.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Flapping conflict | cue enters conflict/twist again < 2 s after the last Reject | no Reject; Tick/Confirm unaffected | none |
| Later conflict | >= 2 s after the last Reject | one Reject | none |
| API 29 | Reject pulse | two long presses 150 ms apart; Confirm stays one long press | haptics setting off: nothing |
| Early review save | correction in an early review (after a retake offers calibration), calibration saved | later reviews do not carry it; corrections kept by an earlier completed-review save stay | none |
| Completed review save | as today | corrections still carried | none |
| Hand-over, no face kept | anchored map with only unkept faces, no Guided capture, *Enter colors instead* | Editor seeded with Quick Scan's confirmed stickers (same as the live screen's button) | unanchored or empty export and no capture: blank Editor |
| Hand-over, some kept / captured | kept and/or newly captured faces | those faces as today; every other face from Quick Scan's confirmed stickers | unread stays blank |
| Stale frame | preview resized, replaced or camera stopped after the frame's analysis began | map, count, cues from the mapper and completion apply; outlines, framing cue count and debug overlay stay unchanged | none |
| Tap before load | reopened unavailable card, *Scan face by face* before calibration load ends (also across a recreation) | stays on the hand-over viewfinder; Back returns to the card | none |

</intent-contract>

## Code Map

All under `app/src/camera/kotlin/dev/cubentia/app/camera/`:
- `ContinuousQuickScanFlow.kt` -- `next(frame, nowMs)` and `pulsesSince` (Reject on cue change to ResolveConflict/LayerTwist); `fallback(handoff)` is the live screen's Editor seed; framing counts advance only on `frame.analysed`.
- `ContinuousQuickScanScreen.kt` -- `hapticFor(pulse, sdk)` (~l.453) and `ContinuousQuickScanHaptics`.
- `GuidedScanActivity.kt` -- `onCreate` has two `phase = scan.capturePhase()` resets (before and after calibration load) that also hit a hand-over `Viewfinder`; `analyze` posts continuous frames to main (it sets `analysisHeld` on the analyzer thread, so a stale frame must not be dropped whole); `fallBackToEditor()`; `GuidedScanViewModel.switchToFaceByFace` / `backOutOfHandOver` / `saveCalibration` (assigns `corrections = calibration.fromReview?.corrections` for early reviews too) / `backOutOfEarlyReview` KDoc.
- `ScanFrameSource.kt` -- `ScanFrame`; `CameraXFrameSource.read` reads `viewSize` first; `preview()` layout listener; `stop()`.
- Tests in `app/src/testDebug/kotlin/dev/cubentia/app/`: `ContinuousQuickScanRouteTest.kt` (FakeFrames, `quickScanActivity`, hand-over tests ~l.1291, recreation-before-load ~l.909, calibration-from-review ~l.1218), `camera/ContinuousQuickScanFlowTest.kt`, `camera/ContinuousQuickScanScreenTest.kt` (haptics ~l.645), `camera/CameraXFrameSourceTest.kt`, `camera/ContinuousQuickScanLargeFontTest.kt` (`landscapePhone` is fontScale 1 only).
- Evidence method: `docs/emulators.md`; TalkBack speech capture as in `docs/evidence/gh-507/README.md`.

## Tasks & Acceptance

**Execution:**
- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanFlow.kt` -- record the last Reject time in `next`, allow a Reject only every `REJECT_MIN_INTERVAL_MS = 2000`; add a `viewCurrent` input to `next` that keeps outlines (still cleared on twist/complete), framing counts and debug overlay when false -- rate limit and stale frames.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanScreen.kt` -- below API 30 play Reject as two long presses 150 ms apart -- distinct from completion.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ScanFrameSource.kt` -- preview generation advanced by a new preview, a size change and `stop()`; each continuous `ScanFrame` carries a main-thread `viewCurrent` check bound to the generation read before `viewSize` -- tag stale frames.
- `app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanActivity.kt` -- pass `viewCurrent` to `next`; skip both calibration-load phase resets for a hand-over viewfinder; leave `corrections` unchanged when the calibration was opened from an early review; keep the hand-over export's `fallback` stickers and use them in `fallBackToEditor` for faces neither kept nor captured -- three route defects.
- `app/src/testDebug/kotlin/dev/cubentia/app/...` -- tests for every I/O row; add `ContinuousQuickScanLargeFontTest` landscape-phone cases at fontScale 2 (640x360 and 832x384 dp).
- `docs/evidence/gh-499/README.md` -- emulator evidence: S24 FE AVD landscape at font 2.0 on the real Quick Scan entry (every button tapped or shown whole); TalkBack speech log for the unavailable card (replacing the live scan, and on reopen) with a temporary corrupt model asset, removed before commit; before/after for visible changes. Fix the layout if a button cannot be reached.

**Acceptance Criteria:**
- Given Quick Scan opened from the Solve tab on a landscape phone at 200% font, when the live scan shows, then every button is reachable.
- Given a build whose model asset is corrupt and TalkBack on, when the unavailable card replaces the live scan or Quick Scan is reopened, then the speech log records what is spoken and the card's text is spoken once (a different result is reported as a gap).

## Spec Change Log

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 30 findings — high 0, medium 4, low 23, false 3, maybe-false 0
- findings:
  - `[low]` `[reject]` Blind: a twist within 2 s of a conflict buzz gets no buzz — real, but the learner just felt the identical Reject pulse and the cue line shows the twist; the intent asks to limit exactly this haptic, and exempting the twist means editing the spec's matrix.
  - `[low]` `[defer]` Blind: outlines placed on the old preview stay after a resize and are averaged into the first current frame — the stored outlines survived a resize before this change too.
  - `[medium]` `[patch]` Blind: a hand-over capture the assembler cannot place discards Quick Scan's read of that face — `handOverStickers` now falls back to Quick Scan for a captured face with no non-centre sticker (it holds no reading of its own, the row "unread stays blank" and the PO's pre-fill decision); unit test added.
  - `[low]` `[reject]` Blind: an earlier completed-review correction survives an early review that repainted or retook its face — needs a five-step path; the spec keeps earlier-save corrections and the early review contributes nothing. A trial patch that filtered them contradicted that row and was reverted.
  - `[low]` `[reject]` Blind: the scrolling side panel gives no scroll affordance — only a landscape phone at large font under a long cue; every button is reachable, and an affordance or pinned header is a design change.
  - `[low]` `[patch]` Blind: the large-font landscape test omitted `AllVerified` and the framing cues — added.
  - `[low]` `[patch]` Blind: README said the net has no height while a speck is visible — reworded; the unreadable net predates this change.
  - `[medium]` `[defer]` Blind: the TalkBack reopen gap had no tracked owner — added to `deferred`.
  - `[low]` `[patch]` Blind: `model-load-log.txt` shows no load failure line — header and README reworded.
  - `[low]` `[reject]` Blind: Robolectric renders have no committed harness, some taps lack artefacts, API 29 feel unverified — evidence limits stated in the README; an emulator cannot show vibration.
  - `[low]` `[patch]` Blind: haptics KDoc still said each pulse plays once — corrected.
  - `[low]` `[reject]` Edge: latched twist never buzzes after a conflict Reject — same as the first Blind row.
  - `[low]` `[defer]` Edge: old-size outlines stay on the new preview — same as the second Blind row.
  - `[low]` `[reject]` Edge: rotation within the 150 ms gap loses the second API 29 press — a 150 ms window; the fix needs state outside the effect.
  - `[low]` `[reject]` Edge: buttons move when the cue's line count changes while the panel overflows — overflow positions already depended on the cue before; reserving the tallest cue costs the space that is short.
  - `[low]` `[reject]` Edge: a new cue can be off screen when the panel is scrolled down — large font in landscape only; TalkBack still announces it; pinning is a design change.
  - `[low]` `[defer]` Edge: *Enter colors instead* on the camera-unavailable card during a hand-over opens a blank Editor — predates this change and is not the Guided viewfinder.
  - `[low]` `[patch]` Gap: no test that a replacement preview of the same size becomes current — assertion added.
  - `[low]` `[patch]` Gap: README overstated what the model-load log shows — reworded.
  - `[low]` `[reject]` Intent: the emulator cannot show *Review and Correct* or long cues, so the fix is proven there by Robolectric only — disclosed in the README.
  - `[low]` `[reject]` Intent: as opened, the last row is cut until scrolled — the intent's bar is that a button can be reached.
  - `[medium]` `[patch]` Intent: no landscape 200% check of the unavailable card — added; it found the last button squeezed; the shared scan card now scrolls; emulator before/after recorded.
  - `[false]` `[reject]` Intent: the side panel replaces the layout in every landscape window — where content fits the layout is the same; the existing landscape fit tests pass unchanged.
  - `[low]` `[patch]` Intent: model-load log header — reworded.
  - `[false]` `[reject]` Intent: "Double-tap to activate" precedes the card text in two runs — it is the previous focus's hint; the card text still occurs once.
  - `[medium]` `[defer]` Intent: the card is not spoken when Quick Scan is reopened — the reopen path is unchanged by this story; recorded as a gap.
  - `[false]` `[reject]` Intent: behaviour fixes are proven on the JVM only — the intent accepts code and tests.
  - `[low]` `[reject]` Intent: the tap-before-load test calls `switchToFaceByFace()` directly — it is the card button's only action.
  - `[low]` `[reject]` Intent: an inherited correction is kept by an early review's calibration — it is not that early review's correction.
  - `[low]` `[patch]` Intent: KDoc of `Review.early` still described the leak — corrected.

## Verification

**Commands:**
- `./gradlew --no-daemon :app:testDebugUnitTest` -- expected: pass
- `./gradlew --no-daemon spotlessCheck build` -- expected: pass
- `git status --short` -- expected: no model asset change

## Auto Run Result

Status: done

**Implemented:** shared 2 s limit on the conflict/twist haptic, two long presses for it below API 30; an early review's calibration no longer carries that review's corrections; hand-over *Enter colors instead* pre-fills faces neither kept nor captured from Quick Scan; a continuous frame analysed against an old preview leaves outlines, framing counts and debug overlay alone; *Scan face by face* before the calibration load survives it and a recreation; a landscape side panel too short for its normal look sets the actions in two rows of two (smaller text roles only if still needed), a scan card too tall stacked takes the width and sets its buttons side by side, and neither scrolls (the camera pane is unchanged); the unavailable card sets its pane title 600 ms after window focus, so TalkBack speaks it on replace and on reopen.

**Files:**
- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanFlow.kt` -- reject limit, stale-view input, hand-over Editor seed.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanScreen.kt` -- API 29 double press, no-scroll compact side panel, net not drawn below a 4 dp cell.
- `app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanActivity.kt` -- hand-over resets, early-review corrections, Editor seed, stale-frame check.
- `app/src/camera/kotlin/dev/cubentia/app/camera/GuidedScanScreen.kt` -- no-scroll scan card layout, delayed pane title, KDoc.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ScanFrameSource.kt` -- preview generation on continuous frames.
- `app/src/testDebug/kotlin/dev/cubentia/app/` -- tests for the above.
- `docs/evidence/gh-499/` -- emulator, TalkBack and Robolectric evidence.

**Review:** patches applied: 2 medium entries (centre-only captured face; unavailable card at landscape 200%) and the low entries (large-font test coverage, same-size preview test, evidence wording, two KDocs). Deferred: see frontmatter. Rejected findings and reasons: see the triage log.

**Fix after independent review (gate-issue-499):** the scrolling of the side panel and scan card was replaced by the no-scroll layouts, and the TalkBack reopen silence was fixed with the delayed pane title; the `deferred` entry for the reopen gap and the residual-risk clauses about it and about scrolling to the last row are pruned. The triage log above describes the earlier scrolling version.

**Follow-up review recommended:** yes. The no-scroll layouts, the delayed pane title and the centre-only face fallback were added after the review layers ran.

**Verification:** `./gradlew --no-daemon spotlessCheck build` passed on the final tree; `:app:testDebugUnitTest` 1999 tests, 7 skipped, 0 failed. No source sets moved, so cornerR8/release011 were not run. The tracked model asset is unchanged.

**Residual risks:** The TalkBack fix depends on timing and was measured on one emulator and TalkBack version. *Review and Correct* and long cues in landscape are shown by Robolectric, not the emulator. A twist within 2 s of a conflict buzz adds no second buzz. The API 29 pattern was not felt on a device. The behaviour fixes are JVM-proven only.

**Pruned 2026-12-03 (SCP 2026-12-03 po-torch-readers):** the residual-risk clause about the net not being drawn under the longest cues in short landscape is removed; the product owner accepted it, and it is recorded as an exception in the Quick Scan capture row of `EXPERIENCE.md`.
