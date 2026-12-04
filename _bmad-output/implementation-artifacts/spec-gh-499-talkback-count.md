---
title: 'Quick Scan: TalkBack hears the side count promptly (pace the cue announcements)'
type: 'bugfix'
created: '2026-12-04'
status: 'done'
baseline_revision: '44e492f3b45b127aa8f71a9f684575f8d26eb37a'
review_loop_iteration: 0
followup_review_recommended: false
context: ['{project-root}/AGENTS.md']
warnings: []
deferred: []
---

<intent-contract>

## Intent

**Problem:** GitHub #499 item `talkback-device-pass`. On a Galaxy S24 FE with TalkBack (2026-12-04) Quick Scan requested "Sides mapped" 4/6, 5/6 and 6/6 once each, but only 6/6 was spoken, about 16 s late: the cue line is a polite live region whose text changes constantly (about 430 speak requests in 67 s), so TalkBack's speech backlog crowds out the count.

**Approach:** Pace what TalkBack is told about the cue: a cue is announced only after it has been stable for a short time, not more often than an utterance takes to speak, and never right on top of a count increase. The visible cue still changes at once; the count announcement is unchanged.

## Boundaries & Constraints

**Always:** Pacing logic is a pure, JVM-testable class taking the time as an argument. The visible cue text updates immediately. The count announcer keeps its behaviour (immediate, once per increase). TalkBack gets at most one cue node to read on swipe (no new double reading).

**Never:** Change layout, sizes or the camera pane size/shape (it changes recognizer input); a new node must take no space (e.g. `matchParentSize` inside a `Box` around the cue). Do not change the mapper, cue choice, haptics, Guided scan, or Learner strings. No `announceForAccessibility`. No physical devices.

## I/O & Edge-Case Matrix

Constants: stable 1000 ms, least interval between cue announcements 4000 ms, quiet after a count increase 3000 ms.

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Stable cue | cue A from t=0, unchanged | nothing before 1000; A announced at 1000 | No error expected |
| Flapping cue | A/B alternate every < 1000 ms | nothing new announced | No error expected |
| Interval | A announced at t=1000, B from t=1500 | B announced at 5000, not earlier | No error expected |
| Count rise | count increases at t=T, cue changes with it | no cue announced before T+3000; then the current stable cue | No error expected |
| Same cue returns | A announced, B briefly (not announced), A again | no second announcement of A | No error expected |
| Scan complete | cue is the final one (snapshot Complete) | no stability or interval wait; still not within 3000 ms of a count increase | No error expected |

</intent-contract>

## Code Map

- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanScreen.kt` -- `styledCue` (about line 165) is the visible cue `Text` with `liveRegion = Polite`, tag `quickScan:cue`. `styledCount` right below shows the existing invisible-announcer pattern (tag `quickScan:announcement`; a node known to TalkBack before its content changes). `cue`/`styledCue` is used by both portrait (custom `Layout`) and side-by-side arrangements; `rememberSidePanelArrangement.head` computes heights, so the cue's size must not change.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanFlow.kt` -- read-only inputs: `cueText: Text`, `count`, `snapshot is ContinuousScanSnapshot.Complete`.
- New file beside them for the pacer, e.g. `CueAnnouncer.kt`.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/ContinuousQuickScanScreenTest.kt` -- `onlyTheCueAndIncreasingCountArePoliteLiveRegions` (about line 147, asserts polite on `quickScan:cue`), the framing-cue live-region test (about line 639), and the unavailable-card list of absent tags (about line 128).
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/ContinuousQuickScanLargeFontTest.kt` -- line ~162 asserts polite on `quickScan:cue`.
- `app/src/testDebug/kotlin/dev/cubentia/app/ContinuousQuickScanRouteTest.kt` -- many `assertTextEquals` on `quickScan:cue` (visible text; must keep passing).

## Tasks & Acceptance

**Execution:**
- `app/src/camera/kotlin/dev/cubentia/app/camera/CueAnnouncer.kt` -- pure immutable state: observe(cue, count, final, nowMs), the due time of the current cue (null when nothing is owed, including when it equals the last announced one), and at(nowMs) that announces it when due -- testable pacing.
- `app/src/camera/kotlin/dev/cubentia/app/camera/ContinuousQuickScanScreen.kt` -- drive the pacer from a `LaunchedEffect(cueText, count, final)` using a clock that follows the Compose test clock (`withFrameMillis`) and `delay`; remove the live region from the visible `Text` and hide it from accessibility (`hideFromAccessibility`, keeping its test semantics); overlay a zero-footprint node (tag `quickScan:cueAnnouncement`, `matchParentSize`, polite live region present from the start) whose `contentDescription` is the last announced cue, absent before the first -- one node for TalkBack, no layout change.
- `app/src/testDebug/kotlin/dev/cubentia/app/camera/CueAnnouncerTest.kt` -- unit tests for every matrix row.
- The two screen tests above -- update the live-region assertions; add a Compose test that the visible cue changes at once while the announcer waits, and that a count increase is announced immediately while the cue is held.

**Acceptance Criteria:**
- Given Quick Scan on screen, when the cue changes, then the visible text changes in the same frame and no live region carries it until the pacer allows.
- Given a count increase, when it happens, then `quickScan:announcement` carries the new count at once and the cue announcer does not change for 3000 ms.
- Given the change, when layouts are measured (existing fit tests), then they pass unchanged.

## Spec Change Log

## Review Triage Log

### 2026-12-04 — Review pass
- verdicts: 20 findings — high 0, medium 1, low 15, false 3, maybe-false 1
- findings:
  - `[low]` `[reject]` Edge: a cue that fell due can be replaced before its frame runs — a window of one frame after 1 s of display; guarding it adds ordering logic for no audible gain.
  - `[maybe-false]` `[reject]` Edge: a due cue may be announced in the frame that delivers a count increase — needs a device frame trace of effect versus recomposition order; if true it is a one-frame coincidence, low.
  - `[low]` `[reject]` Edge: recreation loses the pacer, so a cue can be repeated — one repeat after a rotation; hoisting the state is more than a correction.
  - `[low]` `[reject]` Edge: cues that never hold 1000 ms are never announced — stability gating is what the intent asks; the 2026-12-04 request log replayed through the rules still yields 8 cue announcements in 64 s.
  - `[low]` `[reject]` Edge: the layer-twist cue waits like any other — it is latched, so it is announced within the interval, and the reject haptic is immediate.
  - `[medium]` `[patch]` Verification gap: the screen's `complete` wiring had no test — added `theFinalCueOfACompleteScanIsAnnouncedAtOnce`.
  - `[low]` `[reject]` Blind: unbounded silence while cues flap — same as the edge finding above.
  - `[low]` `[patch]` Blind: no accessible cue before the first announcement — the visible line is now hidden from accessibility only once the announcer is described.
  - `[low]` `[reject]` Blind: a swipe can read an older cue — accepted trade-off against reading the cue twice; clearing it would re-announce on every flap.
  - `[low]` `[reject]` Blind: Reset does not reset the pacer — the new scan's first different cue replaces it within seconds; resetting adds a path.
  - `[low]` `[reject]` Blind: urgent cues get no priority — as the edge twist finding; priority is a design choice the intent does not ask for.
  - `[low]` `[reject]` Blind: "All 54 stickers verified." is dropped when it arrives with the sixth side — the count takes precedence per the intent; Review opens 1 s later.
  - `[low]` `[patch]` Blind: the final wiring has no UI test — same added test.
  - `[low]` `[reject]` Blind: real TalkBack speech is unverified — true; the intent leaves that confirmation to the owner and #499's box stays unticked.
  - `[low]` `[reject]` Blind: follow-up and evidence not recorded in sprint-status — the owed check is already the unticked #499 item.
  - `[low]` `[reject]` Blind: a cue requested just before a count can be ahead of it — a count cannot be predicted; the interval bounds this to one utterance.
  - `[false]` `[reject]` Intent: quiet ignores count decreases — nothing is announced on a fall.
  - `[false]` `[reject]` Intent: the interval and equality rules exceed the intent — the intent offers its rules as an example, and stability alone leaves a backlog.
  - `[low]` `[reject]` Intent: tests exercise semantics, not speech — owner's device check, as above.
  - `[false]` `[reject]` Intent: the layout could change — the full build's fit tests pass unchanged and the new node only matches its parent.

## Design Notes

TalkBack speaks each distinct queued utterance for 2-4 s, so stability alone would still build a backlog; the least interval bounds it to at most one cue utterance ahead of a count. Accepted trade-offs: a swipe over the cue reads the last announced cue (a few seconds old at worst, longer only while cues flap); the final "all verified" cue is dropped when it arrives with the last count increase, because Review opens first.

## Verification

**Commands:**
- `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk; ./gradlew --no-daemon spotlessCheck build` -- expected: BUILD SUCCESSFUL. Always `--no-daemon`; never `./gradlew --stop` (other builds run in parallel).

**Manual checks (if no CLI):**
- Real TalkBack confirmation on a device with a cube is owed to the owner.

## Auto Run Result

Status: done

**Change:** TalkBack's cue announcements are paced (stable 1 s, 4 s apart, 3 s quiet after a count increase); the visible cue and the count announcement are unchanged. The visible line is hidden from accessibility once the paced node is described (not before the first announcement, a review patch to the task wording).

**Files:** `CueAnnouncer.kt` (new, pacing rules); `ContinuousQuickScanScreen.kt` (wiring and overlay node); `CueAnnouncerTest.kt` (new); `ContinuousQuickScanScreenTest.kt`, `ContinuousQuickScanLargeFontTest.kt` (assertions and two Compose tests).

**Review:** patched 1 medium, 2 low (two are the same missing test); nothing deferred; rejections with reasons in the triage log. Follow-up review recommended: no.

**Verification:** `./gradlew --no-daemon spotlessCheck build` BUILD SUCCESSFUL after the patches. Offline replay of the 2026-12-04 speak-request log (431 lines, 64 s) through the same rules gives 8 cue announcements beside the 3 counts.

**Residual risks:** real TalkBack on a device is owed to the owner; a swipe may read an older cue; cues that never hold 1 s are not announced; the final "all verified" cue is dropped when it arrives with the sixth side.

### Gate fix (2026-12-04)

An adversarial gate failed commit e205c62a on two medium findings, both confirmed. The empty overlay covered the cue line, so Compose pruned the line from the platform accessibility tree until the first announcement (the review patch recorded above as keeping it readable did not work). The node is now a 1 dp dot until it is described and covers the line only afterwards. `theCueIsReachableOnTheAccessibilityTreeBeforeAndAfterTheFirstAnnouncement` walks the `AccessibilityNodeProvider` tree (native graphics, which the pruning needs); it failed on e205c62a (nothing read the cue) and passes with the fix. The gate's two low findings are left as accepted.
