---
title: 'TalkBack reads the Lesson Demonstration MoveNote while it is scrolled out of view'
type: 'bugfix'
created: '2026-12-04'
status: 'done'
baseline_revision: '44e492f3b45b127aa8f71a9f684575f8d26eb37a'
review_loop_iteration: 0
followup_review_recommended: false
context: []
warnings: []
deferred:
  - summary: >-
      Solution Playback (and possibly Algorithm detail) keep the visible note as the live region inside a scrolling pane, so TalkBack may stay silent there too.
    evidence: |-
      SolutionPlayback.kt puts its note live regions inside playbackControlsScroll(), the arrangement that silenced the Demonstration. Unverified: needs a TalkBack run on a 1080x2340, 450 dpi phone showing whether those notes scroll out of view.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/solve/SolutionPlayback.kt
    severity: medium (unverified)
  - summary: >-
      It is not shown that TalkBack speaks every note during Play at 2x, where the announcer holds each note about 150 ms.
    evidence: |-
      The emulator run covered a one-Move Demonstration without Play. Settled by a TalkBack speech log of a multi-Move Demonstration played at 2x.
    location: >-
      app/src/main/kotlin/dev/cubentia/app/ui/lesson/DemonstrationPlayer.kt
    severity: medium (unverified)
---

<intent-contract>

## Intent

**Problem:** GitHub #507 item `ai-b4-deferred-device-demo-movenote-talkback`: on a 1080x2340, 450 dpi phone at 100% font the Lesson Demonstration transport pane scrolls the MoveNote (a polite live region) out of view, and TalkBack announces nothing (0 of 6 Step forward taps, `docs/evidence/gh-507/README.md`).

**Approach:** The Lesson Demonstration announces the note from an always-composed, visually empty 1dp node placed outside the scrolling transport pane, and its visible note stops being a live region so nothing is spoken twice.

## Boundaries & Constraints

**Always:** The note is announced after each Move even when the visible note is off screen; exactly one live region carries the note in a Demonstration; the visible note stays readable by swiping; the announced text is the same resolved `MoveNote` the transport shows; other users of `PlaybackTransport` (Solution Playback, Algorithm detail) keep their current behaviour.

**Never:** No visual or layout redesign; no new Learner text; no `announceForAccessibility`; no change to `PlaybackController`, the renderer or the session; no fix of other screens.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Entry | Demonstration just composed | Silent: the announcer has no live region or text | No error expected |
| First Step forward | Position 0 to 1; visible note text does not change | The note is announced | No error expected |
| Later Move | Step forward/back, play, scrub | Announcer holds the note of the shown Move | A newer Move replaces a pending announcement |
| Same note twice | Two Moves with one note in a row | Announcer empties, then holds the note again | No error expected |
| Quiet again | About 1.5 s after the announcement | Announcer is empty, so not a swipe stop | No error expected |
| No Moves | Empty Demonstration | Silent | No error expected |

</intent-contract>

## Code Map

- `app/src/main/kotlin/dev/cubentia/app/ui/lesson/DemonstrationPlayer.kt` -- `DemonstrationPlayer` composes `PlaybackTransport(... .playbackControlsScroll(), note = ...)` with `isTraversalGroup`/`traversalIndex = 2f`; `state.position` and `state.currentMove` identify the shown Move.
- `app/src/main/kotlin/dev/cubentia/app/ui/playback/PlaybackTransport.kt` -- the `note?.let` Text with tag `playback:note` and `liveRegion = Polite`; the note text is unchanged on the first Step forward (position 0 already shows the first Move).
- `app/src/main/kotlin/dev/cubentia/app/ui/editor/PaintMode.kt` -- `PaintAnnouncer`: the pattern to follow (1dp Box, `clearAndSetSemantics` when quiet, polite live region with `contentDescription` for about 1.5 s).
- `app/src/test/kotlin/dev/cubentia/app/ui/lesson/DemonstrationPlayerTest.kt` -- Robolectric tests; `the MoveNote of the shown Move sits under it in a polite live region` changes; `demo(entry, steps)` helper builds multi-Move Demonstrations.
- Read-only: `LessonScreen.kt` (~705) is the Demonstration's caller; `AlgorithmDetailScreen.kt` and `SolutionPlayback.kt` call `PlaybackTransport` with the default.

## Tasks & Acceptance

**Execution:**
- `PlaybackTransport.kt` -- add a parameter (default true) that controls whether the visible note is a live region -- avoids double speech.
- `DemonstrationPlayer.kt` -- wrap the transport in a non-scrolling Box (traversal semantics move to the Box), add the announcer keyed on (submitted revision, position, note), so Restart after the first Move is announced, silent on entry, with a gap over Compose's 100 ms accessibility event interval before it fills; pass false to the transport -- the fix.
- `DemonstrationPlayerTest.kt` -- cover the matrix, and a short window where the visible note is outside the transport viewport.

**Acceptance Criteria:**
- Given TalkBack on a 1080x2340, 450 dpi phone at 100% font with a Lesson Demonstration whose note is below the fold, when Step forward is activated, then TalkBack speaks the note once.
- Given a display tall enough to show the note, when Step forward is activated, then the note is spoken once, not twice.

## Spec Change Log

## Review Triage Log

### 2026-12-04 — Review pass
- verdicts: 23 findings — high 0, medium 6, low 13, false 0, maybe-false 4
- findings:
  - `[medium]` `[patch]` (blind) Step Back announces the inverse Move's note first — seen on the emulator; the announcer now takes the playback's current Move (`settledMove`).
  - `[medium]` `[patch]` (blind) The Step Back test skipped the turn window — added a frame-by-frame sampling test.
  - `[maybe-false]` `[defer]` (blind) Fast and queued playback uncovered — queued steps are now sampled; speech at 2x deferred; End and chip selection use the same submit and position paths and are not worth more tests.
  - `[low]` `[reject]` (blind) Emulator evidence uses a one-Move Demonstration — later Lessons are locked on a fresh install; JVM tests cover differing notes; recorded as residual risk.
  - `[low]` `[patch]` (blind) Evidence README not updated — updated.
  - `[maybe-false]` `[defer]` (blind) Solution Playback has the same arrangement — deferred, needs a TalkBack run.
  - `[low]` `[reject]` (blind) The announcer is a duplicate swipe stop for 1.5 s — same as the paint announcer; removing it needs more complexity than the harm warrants.
  - `[low]` `[patch]` (blind) `NetPlayback.revision` wider than needed — made internal.
  - `[low]` `[patch]` (blind) Note comment reads as unconditional — reworded.
  - `[low]` `[reject]` (blind) Spec verification record empty — the fix would edit this build's spec (filled at finalize).
  - `[medium]` `[patch]` (edge) Step Back turn outlasts the gap — same fix as the first row.
  - `[medium]` `[patch]` (edge) A queued earlier Move is announced again — same fix.
  - `[low]` `[patch]` (gap) Scrub-only return to entry unpinned — test added.
  - `[medium]` `[patch]` (gap) Animated Step Back asserts only the final note — same sampling test.
  - `[low]` `[patch]` (gap) Silence on a replaced player state unpinned — test added.
  - `[low]` `[patch]` (gap) README still says gap — updated.
  - `[maybe-false]` `[defer]` (gap) Solution Playback live regions in a scrolling pane — deferred.
  - `[maybe-false]` `[defer]` (intent) Other transport screens may scroll the note away — deferred.
  - `[medium]` `[patch]` (intent) Step Back passes through the inverse note — same fix as the first row.
  - `[low]` `[reject]` (intent) JVM off-screen test uses an artificial window — the reported geometry was run on the emulator.
  - `[low]` `[reject]` (intent) Emulator run covers one Move and no Play or scrub — recorded as residual risk.
  - `[low]` `[reject]` (intent) Swipe users see two nodes for 1.5 s — as the swipe-stop row above.
  - `[low]` `[patch]` (intent) Record does not reflect the fix — README updated and the speech file rewritten from the final build.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL

**Manual checks (if no CLI):**
- Headless AVD `GalaxyS24FE_API36` on port 5570 with TalkBack: speech log for Step forward taps at phone size and with a tall display.

## Auto Run Result

Status: done

**Change:** the Lesson Demonstration announces the MoveNote of the playback's current Move from an invisible 1dp polite live region outside the scrolling transport pane; its visible note is no longer a live region. Other transport users are unchanged.

**Files:** `DemonstrationPlayer.kt` (announcer, wrapping Box); `PlaybackTransport.kt` (`announceNote` parameter, `revision` as internal snapshot state); `DemonstrationPlayerTest.kt` (announcer tests); `docs/evidence/gh-507/` (verdict, speech log); `sprint-status.yaml` (action item done).

**Changes found by the emulator run:** Restart after the first Move was silent (position and note unchanged), so the announcer is also keyed on the submitted revision.

**Review:** one medium entry patched (inverse or earlier note announced during turns), five low patched; two deferred (see frontmatter); rejected rows and reasons are in the triage log. Follow-up review: not recommended.

**Verification:** `./gradlew --no-daemon spotlessCheck build` BUILD SUCCESSFUL on the final code. Headless GalaxyS24FE_API36 with TalkBack: 6 of 6 double taps spoke the note exactly once at 1080x2340 and again at 1080x3100.

**Residual risks:** TalkBack speech is emulator only (no physical device); the emulator Demonstration has one Move, so different notes, Play and scrub are covered by JVM tests only.
