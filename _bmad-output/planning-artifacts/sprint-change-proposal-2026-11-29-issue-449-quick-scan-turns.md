# Sprint Change Proposal — Continuous Quick Scan after an early layer turn

- **Status** Approved by the product owner on 2026-11-29
- **Implementation** Story 10.38 (safe Quick Scan recovery after a layer turn)
- **Date** 2026-11-29
- **Refs** [GitHub #449](https://github.com/hebelmx/RubikXplorer/issues/449) · Story 10.30 (continuous mapper) · Story 10.32 (Quick Scan capture and review) · Story 10.34 (session recording and replay) · Story 10.36 (device recordings and recognition improvements)

## 1. Issue summary

Quick Scan can combine observations from before and after a layer turn and show the resulting stickers as read. No reported case reached automatic completion. The replay establishes what the mapper published and exported. It did not drive the Review and Correct screen. That screen uses the partial handoff, so a mixed handoff can reach the learner even when automatic completion never occurs.

The reproduction uses the second `SyntheticCubeStream` scenario, seed 202, 120 frames, automatic white balance drift disabled, and a fresh mapper without saved calibration. It covers all six quarter turns at frames 45 and 60 on stickered, stickerless and pastel palettes. Only R is visible at frame 45, and only R and B are visible at frame 60. The existing detector checks for an outer line changing against prior samples of that same face. A turn can therefore leave no distinguishing observation at the time it happens.

On default-branch commit `1c3431c59da31eb713fdc0bfeee04d721b1512e4`, **17 of 36** cases showed a mixture in both the live net and the exported handoff, first at frame 107. Six of those cases latched the turn at frame 112, and 11 never latched. No case completed automatically. The count requires at least one sticker matching only the pre-turn state and one matching only the post-turn state. It excludes mismatches that do not establish a mixture. For example, pastel B at frame 45 had mismatches against both states, but the strict check did not confirm a mixture.

For L at frame 45, all three palettes produced exactly the same mapper observations as the matching no-turn run through frame 53. The first input difference was frame 54. This confirms the visibility limit for that case. Other missed turns can already change the observations on the turn frame and need separate analysis before choosing implementation thresholds.

The diagnostic probe and both Gradle XML reports are local to this repository. The location is `bmad-orchestrate-issue/evidence/449/` under the directory printed by `git rev-parse --path-format=absolute --git-common-dir`. In an isolated checkout of the baseline commit, copy `Issue449ProbeTest.kt` into `core/domain/src/test/kotlin/dev/cubentia/domain/recognition/continuous/` and run:

```sh
./gradlew :core:domain:test --tests '*Issue449ProbeTest' --tests '*ContinuousStressScenariosTest' --console=plain --max-workers=4
```

The probe logs observations and handoff results. Its passing status means the diagnostic ran. The follow-up story will add an assertion-based regression to the repository. The baseline covers one synthetic camera path with one layer turn per scan. Device behavior, repeated turns and other paths still need their own evidence.

## 2. Impact

| Area | Impact |
|---|---|
| Epic 10, camera scan input | Add one follow-up story for safe partial results after early turns. The original continuous mapper story is shipped, and Story 10.37 (detection, lattice and tracking enhancements) has its own approved scope. |
| Story 10.36, device recording and improvement | Use its existing recording route and reference devices for targeted corroboration. Record the starting scramble, turn or rigid rotation, first changed view, and final cube state for each targeted clip. |
| FR-22, Quick Scan | Clarify what the app does when the camera cannot yet establish that observations belong to one cube state. Preserve the zero silent wrong commits target. |
| AD-9, camera scan processing | The existing mapper and handoff own the decision. The design needs to define when a sticker can be published or exported as confirmed and when retained evidence must be rechecked. |
| Quick Scan capture and fallback experience | The live net, Review and Correct, Guided 6-face Scan and manual entry inherit the same decision about which stickers are safe to keep. A confirmed turn still uses the existing hold-layers-fixed and rescan cue. |
| Release | Bring the evidence to Story 10.11 (camera release decision). The product owner records the Quick Scan release level through the existing process, including any unresolved device evidence. |

## 3. Recommended approach

Add a focused Epic 10 story for re-observing uncertain stickers. When the scan is about to combine earlier and later observations and the available evidence cannot support a common cube state, withhold or reopen the uncertain stickers before publishing the combined result. Reuse the existing face prompt if the mapper can localize the uncertainty. Otherwise ask the learner to re-show faces or offer reset. A confirmed turn pauses the scan and uses the existing rescan cue.

A sticker can be kept if it is known to be unaffected or has been re-observed and verified against the current cube state. If the mapper cannot isolate the affected observations, it keeps the uncertain carried-over stickers blank. A physically legal net is required for completion. Completion also requires evidence that its stickers describe the same observed cube state.

Estimated effort and risk are medium. The trade-off is extra scanning when evidence is weak. Measure whether clean scans need an extra pass, whether glare or regrips trigger false turn cues, and whether existing timing and completion targets hold. Rolling back the mapper would remove the continuous scan experience and would leave the visibility limit unresolved. The existing device recording story can supply corroboration while a JVM replay proves the reported synthetic defect deterministically.

## 4. Proposed edits

### Epic 10 acceptance criteria

Current coverage proves a representative visible turn in the domain mapper and separately measures real-device quality. Add a follow-up story with these acceptance criteria.

1. **Prove the original failure.** Add tracked replay assertions for all 36 turn cases and three matching no-turn controls. Run the controls through the mapper. Label the turn frame, both exact cube states and the first input difference from the corresponding control. Demonstrate that the mixed-net and mixed-handoff assertions fail on the baseline.
2. **Reject mixed or stale results.** Assert zero mixed frames in both the live net and the exported handoff, using the pre-turn-only and post-turn-only sticker test. Track color misclassifications separately. Compare any automatic completion against the exact labelled state for the recorded scan or recovery segment, including a regression for a physically legal output that disagrees with that label. For matching input prefixes, require identical mapper output and cues. The implementation must make publication decisions from available observations. In labelled recovery segments where the input distinguishes the current state, assert that affected pre-turn-only stickers are blank or refreshed before the next net or handoff is published. Verify that retained samples cannot republish a reopened sticker without fresh supporting evidence.
3. **Prove recovery and progress.** When fresh observations resolve an inconclusive scan, a replay must complete with the exact post-turn stickers. When observations stay inconclusive, the scan remains partial and offers a path to re-show faces or reset. A confirmed turn pauses. After reset, a labelled fresh scan of the turned cube starts without prior sticker data and completes with all 54 correct stickers. Every clean control must still complete with all 54 correct stickers on its existing camera path, without an extra pass or manual reset. Exercise rigid regrip and glare controls to catch false turn cues.
4. **Verify the actual learner routes.** From Solve-tab Quick Scan, test before and after reopening stickers, including a frame arriving as the learner taps an action. Compare the shown cue and net with the handoff for the same scan state. Review and Correct seeds confirmed stickers and leaves reopened ones blank. Verify the existing eligibility rule on both sides of the mapped-face and sticker-count thresholds and confirm Back cannot restore invalidated data. Guided 6-face Scan retains only whole confirmed faces and requests any face with a reopened sticker. Manual entry seeds only safe, confirmed stickers. A normal completed scan still opens review automatically.
5. **Run the existing gates.** Pass the established clean stress scenarios and the full recorded corpus without losing previously passing scans or adding wrong commitments. Record intentional mapper parity differences in the parity fixture and mapper documentation. Run `./gradlew spotlessCheck build`. During Story 10.36 (device recordings and recognition improvements), compare before-and-after completion, extra face requests and latency on matching recordings. Apply the existing limits, including zero silent wrong commits and the Lenovo TB128XU 50 ms median analyzer budget. Route any proposed clean-scan usability trade-off to the product owner.

### Product requirements and experience

| Section | Current behavior | Proposed wording |
|---|---|---|
| FR-22, Quick Scan consequences | Describes pausing and rescanning for a detected mid-scan turn and keeping confirmed faces on Guided handoff. | Pause and ask the learner to hold layers fixed and rescan when there is evidence of a layer turn. Before combining observations whose consistency cannot be established, keep uncertain stickers unconfirmed. Ask the learner to show the affected face when it can be identified and give them a way to continue checking or reset when it cannot. Keep confirmed stickers available to the existing fallback routes. |
| AD-9, continuous scan assembly | Describes evidence-based conflict reopening and validation before completion. | Apply the same confirmation decision to the live net and all partial handoffs. Reopen affected stickers when observations from different times cannot be reconciled into one supported scan. |
| EXPERIENCE.md, Quick Scan capture | The live net fills with read stickers, and early review and fallback routes use confirmed data. | A sticker that needs rechecking appears blank in the live net and in any handoff. Derive early review availability from the safe live net. Guided Scan keeps only fully confirmed faces. Use the existing conflict prompt when a face can be identified and the existing layer-turn cue when a turn is confirmed. |

## 5. Implementation handoff

**Scope** Moderate. The product owner approved the confirmation and recovery behavior. Story 10.38 (safe Quick Scan recovery after a layer turn) is in the Epic 10 backlog. The developer owns the failing baseline replay, the mapper and route changes, and verification. The device session owner collects an early visible turn, an early turn away from the camera and a matching rigid control through Story 10.36 (device recordings and recognition improvements). Record the results for the product owner’s Story 10.11 (camera release decision). That decision uses the existing device and release gates.

Use `Refs #449` on planning or partial delivery. Close the issue after the fix merges and the deterministic replay and Solve-tab route tests prove the reported behavior. Record that evidence on the issue. Track device corroboration in the follow-up story and release evidence.
