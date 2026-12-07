# Sprint Change Proposal: Quick Scan reads faces in any order (new back end replaces the continuous mapper)

- **Date:** 2026-12-06
- **Trigger:** product-owner request of 2026-12-05 to find a Quick Scan that is reliable on Android devices and quicker than the Guided 6-face Scan, followed by a PC spike the PO approved step by step (2026-12-05 and 2026-12-06).
- **Mode:** Batch
- **Status:** APPROVED by the product owner on 2026-12-06 ("all recommended": option A on questions 1 to 6, the gate numbers of question 7 as written). The document amendments of section 4 are applied by the same PR; the code follows in Stories 10.39 to 10.42.
- **Scope:** Major. It changes the reader of record of Quick Scan (spine AD-9), the wording of FR-22, the Quick Scan screen's cues and fallbacks, and reopens Epic 10 with four stories.
- **Supersedes, once approved:** the reader-of-record part of SCP 2026-11-24 continuous-quick-scan, and decision 1 of SCP 2026-12-01 drop-continuous-quick-scan-stories only in its plan to improve the current mapper over months (Quick Scan stays BETA).

## 1. Issue summary

Quick Scan (FR-22) ships as BETA since 0.11.0. On 2026-12-01 the PO paused work on it: it works under some conditions and is slower than the Guided 6-face Scan. The 53 device recordings kept from that work show why. The current reader, `ContinuousFaceletMapper`, tracks faces from frame to frame and stitches them across shared edges. It finished 24 of the 53 scans (10 of 29 on the Lenovo TB128XU, the minimum device), took 13.0 s at the median when it finished, and one finished scan had 2 wrong stickers.

A PC spike replaced only that reader. The new one keeps no tracking between frames: every face read is used on its own, reads are grouped per face, colours are named by their order (not fixed values), frames showing two faces vote on how faces touch, and a cube is accepted only when it is legal exactly as read and the only one that fits. No sticker is ever corrected.

Evidence (`tools/quick-scan-freeface-spike/README.md`, branch `spike/quick-scan-free-face`):

| | Current reader | New reader |
|---|---|---|
| Finished, all 53 recordings | 24 | 37 |
| Finished, Lenovo (29) | 10 | 22 |
| Wrong stickers on a finished scan, where it can be checked | 2 (one scan) | 0 |
| Median time to finish | 13.0 s | 11.0 s |
| The 14 scans both finished, median | 18.2 s | 9.4 s (earlier in all 14) |
| Simulated other cubes from 36 recordings (6,372 scans) | not run | 5,275 accepted, 1 wrong |

The Kotlin port (`FreeFaceAssembler`, `FreeFaceScan` in `:core:domain`) gives the same result as the Python on all 1,273 decodes of the 65 recordings, and a build test keeps that true. It costs 5 to 10 ms per decode on the PC. Nothing in the app calls it yet.

What the evidence does not cover: a phone (speed and behaviour live), new lighting, other cube brands, other ways of holding the cube, a layer turned during the scan, and the 10 recordings the current reader finished but the new one did not (six of them stopped within 6 to 9 s). The acceptance rules were tuned on these recordings.

## 2. Impact analysis

### Epics and stories

- **Epic 10** is `done`. It reopens (`in-progress`) with four new stories, 10.39 to 10.42 (10.38 was used and dropped on 2026-12-01). No done story is rewritten; Story 10.32 (the Quick Scan screen) gets dated notes where its criteria name mapper states.
- **Story 10.11** (raising flags per release): `QUICK_SCAN` stays BETA. No run is needed for this proposal. A later move to GA would be a normal 10.11 run with the §4.8 targets.
- **Epic 12:** Story 12.18 (settle open action items) carries 48 open items about the current mapper's code ("bucket B" of SCP 2026-12-01). Those about code that Story 10.42 removes close as superseded when it merges; the list is made in 10.42, each item named.
- **Epic 11 and others:** not affected. Case recognition and Placement read the Guided 6-face Scan.

### PRD

FR-22 describes the mechanism ("tracks visible faces, stitches them across shared edges into a growing 6-face map") and three behaviours the new reader does not have: a growing sticker map, a message when a layer was turned mid-scan, and keeping confirmed faces when switching to *Scan face by face*. Its goal (turn the cube freely, get a verified 54-sticker result, never a guessed state, Guided fallback always there) is unchanged, and so are the §4.8 targets (GA: 95% valid, under 15 s) and the privacy rule.

### Architecture (spine)

AD-9 names `FaceLatticeFitter` + `ContinuousFaceletMapper` as Quick Scan's reader of record and describes the mapper's parts. The lattice fitter, the detector, the sampler and the neutral observation boundary stay as they are; only the mapper is replaced. The saved-calibration torch rule for the live continuous Quick Scan (AD-9, AD-10 `load()`) no longer has a reader, because the new reader names colours without a calibration. No module, port, persisted entity or `SessionEvent` changes. AD-13 (privacy), AD-18 (flags) and the release size gates are unaffected; the new code is pure Kotlin with no new dependency.

### UX (EXPERIENCE.md, Quick Scan capture)

The cue line, the count and the live net change (section 4.3). *Review and Correct* before completion, the conflict-face cue and the layer-turn cue have no source in the new reader. The framing cues, torch, unavailable card, layout rules, Close and Back rules and the hand-off to Scan Review after completion stay.

### Code and tests

- `:core:domain`: `recognition/freeface/` is added (done on the spike branch). `ContinuousFaceletMapper`, `ContinuousColorModel`, `ContinuousCubeGeometry`, `MapperDeviation`, `SavedCalibrationAnchor`, `UnreadSlot` (about 3,000 lines) and their tests, the mapper parity sessions under `Fixtures/continuous/mapper-parity/`, `tools/mapper-parity/` and the replay tooling are removed by the last story, not before.
- `:app` camera source set: `ContinuousScanPipeline`, `ContinuousScanEngine`, `ContinuousQuickScanFlow`, `ContinuousQuickScanScreen` and the debug session recording take their state from the new reader. The recorded session format keeps `frames.jsonl` unchanged, so every old recording stays replayable; `snapshots.jsonl` (the mapper's predictions) gets a new reader-neutral line or is left out for new sessions (decided in Story 10.40).
- Learner text: four cue strings are no longer used and two are added (`en.json`).

## 3. Recommended approach

**Direct adjustment: add four stories to Epic 10 and switch the reader behind the existing `QUICK_SCAN` flag, release last.**

1. Story 10.39 records the reader already built and adds what the screen needs from it (progress and cue).
2. Story 10.40 wires it into the Quick Scan screen. The debug build uses the new reader; **the release build keeps the current mapper** until the PO call in 10.41.
3. Story 10.41 is the device gate: fresh recordings on both devices and the PO's call.
4. Story 10.42 switches release and removes the old mapper and its tooling.

Why not the alternatives:

- **Roll back / remove Quick Scan:** it is live as BETA in 0.11.x and the evidence says a better reader exists; removal stays the fallback if 10.41 fails (section 6, question 6).
- **Keep improving the mapper:** its failures on the Lenovo come from tracking and stitching, which the new reader does not do; months of fixes went there already (Stories 10.36, 10.37).
- **MVP review:** not needed. FR-22 is already cut-first and BETA; no P0 requirement depends on it.

Effort: medium (10.40 is the large one: screen state, cues, recording, tests). Risk: medium, concentrated in what the PC cannot show (section 1); the release build is not touched until the device gate passes. Timeline: no release is blocked; v1.0.0 can ship with either reader.

## 4. Detailed change proposals

Applied on approval, as dated amendments that say which build they describe (debug from Story 10.40, release from Story 10.42). `prd.md` and `ARCHITECTURE-SPINE.md` are final documents: their edits are made as dated amendments by the approved proposal, as in earlier SCPs.

### 4.1 PRD, FR-22

**Heading and first paragraph**

OLD:
> #### FR-22: Quick Scan (continuous facelet scan)
> … The Learner can turn the cube continuously in front of the camera — showing 1 to 3 faces per frame from any starting side — while the app tracks visible faces, stitches them across shared edges into a growing 6-face map, and completes all 54 stickers without rigid pose holds or a drawn guide sketch.

NEW (appended amendment):
> *(SCP 2026-12-06 quick-scan-free-order-back-end: the app no longer tracks or stitches faces. It reads every face it sees on its own, in any order and rotation, works out how the six faces fit from the cube's rules and from frames that show two sides at once, and completes all 54 stickers only when exactly one legal cube fits the stickers as read.)*

**Consequences**

| Consequence today | Proposed |
|---|---|
| "Turning the cube steadily through all six sides yields a verified 54-sticker Scan Result…" | Unchanged. |
| "The scanner self-calibrates shading-invariant colors across all six observed centers … recovers across regrips only when orientation is unambiguous … pauses and asks the Learner to hold layers fixed and rescan when observations confirm a mid-scan layer turn. …" | Amended: colours are named from the scan's own six centres, with or without saved Color Calibration; regrips need no recovery (nothing is tracked). **The mid-scan layer-turn message is removed**: a cube whose layer was turned during the scan does not complete, and after a set time without a result the app suggests *Reset* or *Scan face by face* (question 4). |
| "Immediate physical cube invariants … reopen low-evidence conflicting stickers and coach the Learner to show the affected face clearly; it never produces a guessed or invalid state." | Amended: the app never corrects a sticker. When the stickers as read fit no legal cube, or more than one, it keeps scanning and asks the Learner to tilt the cube so two sides show at once; it never produces a guessed or invalid state. |
| "… switch to *Scan face by face* at any time: each fully confirmed face is kept, the Guided Scan asks for the remaining faces …" | Amended: the Learner can reset or switch to *Scan face by face* at any time; **from Quick Scan the Guided Scan asks for all six faces** (question 2). |
| "Quick Scan is labeled "beta" unless it meets its own targets (§4.8 NFRs)." | Unchanged. |

§4.8 targets, privacy and Out of Scope: unchanged. The first-run journey text (two photos held by a corner) is already out of date and is not part of this proposal.

### 4.2 Architecture spine, AD-9

**"Detection method & reader of record", Quick Scan bullet.** OLD (the sentence starting "Its pure-JVM reader of record in `:core:domain` is **`FaceLatticeFitter` + `ContinuousFaceletMapper`** (intrinsics-free 2D shared-edge face graph, 24-SO(3) regrip merger … per-fragment mid-scan layer-twist detection). Apply the same sticker confirmation decision to the live net and every partial handoff. Withhold or reopen uncertain stickers …").

NEW (amendment):
> *(SCP 2026-12-06 quick-scan-free-order-back-end, Stories 10.39–10.42)* Its pure-JVM reader of record in `:core:domain` is **`FaceLatticeFitter` + `FreeFaceScan`** (`recognition/freeface/`): no state between frames beyond a bounded window of face reads; reads grouped per face by centre and outer stickers in any rotation; six colours named by order around the scan's own centres (least colourful is white, the rest by hue), never from fixed values or a saved calibration; touch votes from two-face frames, only from reads whose rotation is certain; a search over face rotations for cubes that are legal with the stickers exactly as read. It publishes a cube only when exactly one fits, never corrects a sticker and never publishes a partial net. Until Story 10.42 merges, release builds keep `ContinuousFaceletMapper`.

**"Assembly and classification".** The sentence "For a completed continuous Quick Scan, `ContinuousFaceletMapper` … emits canonical `Orientation.HOME` `Facelets` + typed per-face evidence directly into `ScanReview` (and exports confirmed faces in `ScanAssembler`'s kept-face format for Story 10.17 Guided handover …)" becomes: `FreeFaceScan` emits a `CubeState` reached through `CubeValidator`, shown in `ScanReview`; it exports no kept faces.

**Saved-calibration torch rule and AD-10 `load()`.** The live continuous Quick Scan stops being a reader of the saved calibration; `load()` is read only by the calibration screen. Applied with Story 10.42.

**Structure listing:** `recognition/ … continuous/ (FaceLatticeFitter, ContinuousFaceletMapper)` becomes `continuous/ (FaceLatticeFitter), freeface/ (FreeFaceAssembler, FreeFaceScan)`.

### 4.3 UX, EXPERIENCE.md, "Quick Scan capture" row (dated amendment)

| Today | Proposed |
|---|---|
| The live preview outlines tracked faces | Outlines the faces read in the current frame (no smoothing across frames needed). |
| A growing `URFDLB` net fills in, `Sides mapped: N/6` | Six face tiles fill in as each side has been read often enough, `Sides seen: N/6`. A tile shows the nine colours as read, with the shared colour-blind glyphs, and makes no claim about where the face sits; the placed net appears in Scan Review (question 5). |
| Cues: bring into view, turn to show remaining {n} sides, tilt for adjacent face, tilt away from light, show {face} to resolve conflict, layer turned, all 54 verified | Cues: bring into view (unchanged), move into frame, move closer (unchanged, camera side), **"Turn the cube to show every side ({n} of 6 seen)."**, **"Tilt the cube so two sides show at once."** (six sides seen, no single cube yet), tilt away from light (kept when most reads of the last second had glare), all 54 verified (unchanged). Removed: resolve-conflict, layer-turn, keep-turning-realign, tilt-remaining-stickers. |
| *Review and Correct* shows before completion once 4 sides and 28 stickers are set | Removed: there is no partial net to review (question 3). A completed scan still opens Scan Review, where *Accept* is the Learner's confirmation. |
| *Scan face by face* keeps every confirmed face; *Enter colors instead* seeds the Editor with confirmed stickers | Both stay always visible. From Quick Scan they start empty (question 2). |
| — | After 30 s with six sides seen and no cube, the cue line says **"Still not sure. Tap Reset, or scan face by face."** (question 4). |
| Close and Back: leave at once at 0 mapped faces, ask "Discard this scan?" at ≥ 1 | Same rule on sides seen. |

Torch, unavailable card, layout, 200% font rules and TalkBack announcements (count milestones, cues, completion, card) are unchanged.

### 4.4 Learner text (`en.json`)

Add `msg.quick-scan.free.turn-all-sides`, `msg.quick-scan.free.show-two-sides`, `msg.quick-scan.free.still-unsure`. The `msg.quick-scan.continuous.*` keys no longer used are removed in Story 10.42, with the mapper.

### 4.5 Epics: new stories in Epic 10

**Story 10.39: Free-order face scan reader in `:core:domain`** (device-free)

As the developer of Quick Scan, I want a reader that needs no tracking between frames, so that a scan finishes on the minimum device.

- Given recorded Quick Scan sessions, when they are replayed through `FreeFaceScan`, then every decode equals the PC spike's (`FreeFaceParityTest` on the sessions in the repository), an accepted scan of the written scramble is that cube, and no session accepts two different cubes. *(Built on `spike/quick-scan-free-face`; this story merges it by PR.)*
- Given a scan in progress, when the screen asks for its state, then the reader reports the sides seen (0 to 6) with their nine colours as read, and one cue of: turn to show every side, show two sides at once, all verified; and `reset()` clears it.
- Given the spike's simulation, when the Kotlin is exercised on at least 500 simulated scans exported from it, then its decodes equal the Python's (closes the gap that only real recordings were compared).
- The oddity kept for parity (no strong read counts as certain when the second grouping fails) is fixed in both versions together and the comparison file exported again.
- `./gradlew spotlessCheck build` passes; Kover stays at or above 80%.

**Story 10.40: Quick Scan screen runs on the free-order reader (debug build)**

As a Learner using Quick Scan, I want to show my cube's sides in any order and get my cube, so that scanning is quicker than face by face.

Depends on 10.39. Human gate: a main-app pass from the Solve tab on the Lenovo TB128XU and the Galaxy S24 FE, debug build.

- Given the debug build, when Quick Scan opens from the Solve tab, then `ContinuousScanPipeline` feeds each analysed frame's observations to `FreeFaceScan`; the release build still uses `ContinuousFaceletMapper` (one named switch in `build-logic`, tested for both build types).
- The screen shows the outlines, tiles, count and cues of section 4.3, all text from `en.json`; framing cues keep their order ahead of the reader's cues; TalkBack announces count milestones, cues and completion.
- Given an accepted cube, then Scan Review opens with it and *Accept* returns the standard `ScanOutcome`; a solved cube shows the Solve tab's already-solved message as today.
- *Reset*, *Scan face by face* (all six faces), *Enter colors instead* (empty), torch, Close and Back behave as in section 4.3; the unavailable card is unchanged.
- The decode runs at most once a second and its time is in the debug timing line; on the Lenovo its p95 is under 100 ms and the analyser's frame rate does not drop by more than 10% against the current reader (measured in this story's evidence).
- The debug session recording still writes `frames.jsonl` in the current format, and each session records which reader ran and what it decoded.
- Layout and 200% font tests of Story 10.32 pass unchanged.

**Story 10.41: Device recordings and the PO call for the free-order reader**

Depends on 10.40. Human gate: the recording session and the PO's decision.

- Given the debug build on the Lenovo TB128XU and the Galaxy S24 FE, when an operator records at least 10 scans per device with the scramble written down (at least 3 per device one to three moves from solved, at least 3 per device in a lighting not used before, one cube brand not used before, and 2 per device with a layer turned during the scan), then the sessions are kept under `docs/evidence/quick-scan-2026-12/` by the existing copy rules.
- Then the evidence report states, per device: scans accepted, **wrong accepted scans (must be 0)**, time to accept, and the same recordings replayed through the current mapper for comparison.
- Pass: 0 wrong accepted scans, more scans finished than the current mapper on the same recordings on each device, and a median time to accept under 15 s. The scans with a turned layer must not be accepted as a wrong cube.
- Then the PO records the call in the PRD memlog: switch release (10.42), fix and re-record, or stop (question 6).

**Story 10.42: Release uses the free-order reader; the continuous mapper is removed**

Depends on 10.41's "switch" call.

- The build-type switch of 10.40 is removed; every build uses `FreeFaceScan`.
- `ContinuousFaceletMapper` and the types only it uses, their tests, `Fixtures/continuous/mapper-parity/`, `tools/mapper-parity/`, the `replayContinuousSession` and `reportMapperDeviations` tasks and the unused `msg.quick-scan.continuous.*` strings are removed; `FaceLatticeFitter` and the session format stay. The spine, PRD and UX amendments of sections 4.1 to 4.3 get a dated note that they now describe every build.
- Each open action item about removed code is closed as superseded, named one by one; the others stay open.
- `:app:checkCameraSize` and `:app:checkReleaseSize` pass and the class-byte change is recorded.
- Release notes and the store listing keep "(beta)" for Quick Scan.

**Epic 10 order note (appended):** *(SCP 2026-12-06 quick-scan-free-order-back-end: 10.39 → 10.40 → 10.41 → 10.42. None blocks Story 12.5 or a tag; release keeps the current reader until 10.42.)*

### 4.6 Sprint status

`epic-10: in-progress`; add `10-39-…`, `10-40-…`, `10-41-…`, `10-42-…` as `backlog`.

## 5. Implementation handoff

Major scope by the checklist's terms (a spine decision and an FR change), though no P0 scope moves.

- **Product owner:** the decisions in section 6; later the recording session and call of 10.41.
- **Developer agent, after approval:** one docs PR applying sections 4.1 to 4.6 (PRD, spine and UX as dated amendments; `sprint_plan.py validate` passes), with `Refs` only. Then the stories in order through the normal build flow. The spike branch becomes Story 10.39's PR.
- **Success:** 10.41's pass line. If it fails twice, the fallback in question 6 applies.

## 6. Decisions (product owner, 2026-12-06)

The PO answered "all recommended": option A on questions 1 to 6 and the gate numbers of question 7 as written. The questions as asked:

1. **Where does the new reader run first?** A [recommended]: debug build only until the device gate, release keeps the current reader (Stories 10.40 to 10.42 as written). B: switch release as soon as 10.40 merges, since Quick Scan is BETA anyway; saves one story, but ships a reader no phone has run.
2. **Fallbacks start empty.** *Scan face by face* asks for all six faces and *Enter colors instead* opens an empty Editor when coming from Quick Scan, because the new reader has no confirmed, placed faces before it finishes. A [recommended]: accept this for BETA. B: add a story that hands the six read faces to the Guided Scan (it already accepts faces in any rotation) so only unread faces are asked for; more work and one more path that can carry a misread.
3. **Remove *Review and Correct* before completion.** A [recommended]: remove it; a finished scan still goes through Scan Review and *Accept*. B: keep it by showing the six faces as read once all are seen, rotations unresolved, for the Learner to fix by hand; this brings back a partly guessed net.
4. **No layer-turn message.** A [recommended]: remove it and show the generic "Still not sure" hint after 30 s; 10.41 checks that a turned layer never gives a wrong cube. B: keep a dedicated message, which needs a new detection the spike does not have.
5. **Live display.** A [recommended]: six tiles with the colours as read and "Sides seen: N/6". B: only the count, no colours, until the scan finishes (simplest, least feedback).
6. **If 10.41 fails.** A [recommended]: one round of fixes on the PC against the new recordings, record again, and if it fails a second time keep the current reader in release and close 10.42 as not done. B: decide then.
7. **Gate numbers of 10.41** (10 scans per device, 0 wrong, more finished than the current reader, median under 15 s): accept as written, or change.

## 7. Checklist record

| Item | Status |
|---|---|
| 1.1 Trigger | [x] No story; PO request 2026-12-05 after the 2026-12-01 pause (Stories 10.33, 10.36, 10.37 closed) |
| 1.2 Problem | [x] Failed approach requiring a different solution (reader of record) |
| 1.3 Evidence | [x] Section 1; `tools/quick-scan-freeface-spike/README.md` |
| 2.1–2.5 Epics | [x] Epic 10 reopens with 10.39–10.42; no other epic changes; no resequencing |
| 3.1 PRD | [!] FR-22 amendments, section 4.1 |
| 3.2 Architecture | [!] AD-9 amendments, section 4.2 |
| 3.3 UX | [!] Quick Scan capture row, section 4.3 |
| 3.4 Other artifacts | [!] `en.json`, sprint status, gradle tasks and fixtures removed in 10.42; CI unchanged |
| 4.1 Direct adjustment | Viable, medium effort, medium risk (chosen) |
| 4.2 Rollback | Not viable as a first step (kept as the fallback of question 6) |
| 4.3 MVP review | Not needed |
| 4.4 Path | [x] Option 1 |
| 5.1–5.5 Proposal parts | [x] |
| 6.1–6.2 Review | [x] |
| 6.3 Approval | [x] PO, 2026-12-06 |
| 6.4 Sprint status | [x] `epic-10: in-progress`, 10.39 to 10.42 `backlog` |
| 6.5 Handoff | [x] Section 5 |
