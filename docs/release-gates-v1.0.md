# Release gates for v1.0

**Status: refreshed 2026-12-09 (dates are CST, UTC-6, unless marked UTC) against `main` at `9acdf60d1c59f63b4a2879b2b5607567ead990d4` (merge of PR #587). Production is not cleared.** Gates 1 and 2 pass. Gate 3 is partial: the release runs for `v0.10.1`, `v0.11.0`, `v0.11.1`, `v0.12.0` and `v0.12.1` are green, and the `v1.0.0` run is owed. Gate 4 is missing: no beginner pilot has run, so no SM-1 to SM-9 baseline exists. Gate 5 is partial. Gate 6 is unproven: the release has had the camera ON since 0.11.0, and from the next release also *Recognize case*, and no device record exists of the shrunk release build exercising the manual fallbacks. This file records what the repository proves today. It marks nothing Pass without evidence in the repository, and it does not tag, upload or decide anything for the product owner (PO).

The two pull requests pending at the 2026-12-06 refresh, [#570](https://github.com/hebelmx/Cubentia/pull/570) (leftovers of [#556](https://github.com/hebelmx/Cubentia/issues/556)) and [#571](https://github.com/hebelmx/Cubentia/pull/571) (leftovers of [#558](https://github.com/hebelmx/Cubentia/issues/558)), merged on 2026-12-06 and ship in `v0.12.0`. They were checked with Robolectric and the release workflow's emulator suites only; no device or TalkBack check of them is recorded. `v0.12.0` also carries free-order Quick Scan (Stories 10.39 to 10.42). `v0.12.1` is the same app with a release-workflow change only (PR #585); PRs #586 and #587 after it change build scripts and plugin versions only.

Sources: PRD §7 release gates and §8 success metrics (`_bmad-output/planning-artifacts/prds/prd-RubikXplorer-2026-10-29/prd.md`), AD-14 (quality gates in CI), the Story 12.4 acceptance criteria in `_bmad-output/planning-artifacts/epics.md`, and the open `action_items` in `_bmad-output/implementation-artifacts/sprint-status.yaml` (last updated 2026-12-05 15:30). This file supersedes the 2026-11-24 version (checked against `9862b71b`).

Status words: **Pass** (proven by evidence in the repository), **Partial** (some proven, the rest owed), **Unproven** (the feature ships but no evidence on the shipped build), **Missing** (nothing done). Evidence from emulators and from the gitignored `captures/` is cited by description only: the files are not in the repository.

## Summary

| Gate | Requirement (PRD §7, short) | Status | Owed, and by whom |
| --- | --- | --- | --- |
| 1 | Cube engine invariants and Algorithm Library verification pass in CI | Pass | Nothing |
| 2 | Lesson success and failure paths, Error Category Recovery Paths, hints and mastery | Pass | Nothing |
| 3 | No silent desync; undo, pause, restart and resume keep state valid | Partial | Green release run for the `v1.0.0` tag: the tag push is the PO's (Claude prepares the steps in [docs/release.md](release.md#v100-tag-checklist)) |
| 4 | Beginner pilot, severity-1/2 issues fixed | Missing | PO: adult beginner pilot, SM-1 to SM-9 baselines |
| 5 | Offline, state recovery, accessibility | Partial | PO: release build offline run from a Play track, Android vitals, camera flows 4/5/9 accessibility and performance passes, per-flow accessibility table |
| 6 | Every scan flow has a manual fallback; no unvalidated Scan Result is used | Unproven | PO: release-build device check of every raised scan flow, including Recognize case (release steps) |

## Gates

CI on `main`: latest full run with code, [47586914943](https://github.com/hebelmx/Cubentia/actions/runs/47586914943) at `64adb05db9b17b77896b7e59137848adf083476a` (merge of #568, 2026-12-06 00:16 UTC), success. The run at `c307abc0` ([47604270821](https://github.com/hebelmx/Cubentia/actions/runs/47604270821), 2026-12-06 03:38 UTC) is success too, but #569 is documentation only, so it ran Tier 1 only (AGENTS.md, "3-Tier CI Pipeline"). `./gradlew spotlessCheck build` runs every JVM test named below. Device instrumentation runs only in the release workflow and on the PO's devices.

### Gate 1: engine and Algorithm Library (Pass)

`core/domain/src/test/.../cube/` (`CubeStateTest`, `CubeValidatorTest`, `CubiesTest`, `MoveTest`, `OrientationTest`, and others); `ShippedAlgorithmVerificationTest` and `MistypedAlgorithmFixtureTest` (the build fails on a wrong Algorithm, PR #89); `AlgorithmLibraryTest`. Stories 1.2 (#5), 1.4 (#7), 9.2 (#89). All named test classes exist on `main`. Run in CI [47586914943](https://github.com/hebelmx/Cubentia/actions/runs/47586914943).

### Gate 2: Lessons, Error Categories, hints and mastery (Pass)

`ShippedLessonPathsTest`, `TeachingModesScenarioTest`, `StepDerivationScenarioTest`, `DiagnosisSessionScenarioTest` (`core/application`); `DiagnosisScenarioTest`, `RecoveryPathScenarioTest`, `RecoveryPlannerTest`, `HintLadderTest`, `MasteryTest`, `TwoLookMasteryTest` (`core/domain`). Stories 4.1 to 4.6 (#42 to #47), 7.5 (#68), 9.8 (#95). Error Category audit (2026-11-24): `RecoveryPathScenarioTest` has one named scenario per `ErrorCategory`, 7 of 7, and a guard test pins the count at 7. Run in CI [47586914943](https://github.com/hebelmx/Cubentia/actions/runs/47586914943).

### Gate 3: end-to-end sync, undo, pause, restart, resume (Partial)

**Proven now**

- JVM: `EndToEndSyncVerificationTest` (Robolectric, `app/src/test/.../session/`, every CI run); `SessionSnapshotRestartTest`. Stories 8.6 (#76), 8.4 (#74), 6.1 (#57).
- Release device suite (instrumentation on a hosted API 34 x86_64 emulator, Key Flow suite offline, then the smoke of the signed release APK): green for `v0.10.1`, `v0.11.0`, `v0.11.1`, `v0.12.0` and `v0.12.1` (table below). The `v0.9.0` run was green earlier; the `v0.10.0` run failed and is described below. No Release pilot run or tag exists after `v0.12.1`.
- Physical devices, debug build of `main`, 2026-12-01 and 2026-12-02: `Cube3DRenderSyncTest` and `EndToEndSyncVerificationTest` 5 of 5 on both the Lenovo TB128XU and the Galaxy S24 FE with the device-tiered limit of PR #534 (900 s below 6 GiB RAM, 600 s above; the 10 GiB and up tier is unmeasured) ([render-sync logs](evidence/12-18/pass2/render-sync/)); Key Flows 1, 2, 3, 6, 7, 8 and 9 with rotation 7 of 7 on both devices ([triage](evidence/12-18/action-item-triage.md), `pass2/keyflow/`). Lenovo again on 2026-12-05 (`0a21147b`): render-sync 5 of 5 and the 3D Solution Playback, face-turn and view-rotation benchmarks pass the 30 FPS and 100 ms thresholds ([evidence](evidence/gh-507/playback-2026-12-05.md)); the 2D net passes on CPU frame time (p90 28.4 ms) but not on the stricter overrun reading (about 37.2 ms), and was silent to TalkBack in a partial Lenovo walk. The Galaxy S24 FE playback speed run and TalkBack walk are not planned (PO decision 2026-12-05 on #507, "the galaxy is much faster"); that is a decision, not a measurement.
- Emulator evidence (indicative only, see [emulators](emulators.md)): Key Flows 7 of 7 offline on `GalaxyS24FE_API36` and `GalaxyTabS7FE_API34` ([12.3 evidence](evidence/12-3/README.md)), again on API 36 in [pass 2](evidence/12-18/pass2/offline/). On the API 36 emulator `physicalSwitchKeepsTheStepControlsAndQuickCheckEvidence` failed with "No compose hierarchies"; on the Lenovo it was flaky once and passed in isolation. Judged an environment issue, not proven.

**Owed**

- A green Release pilot run for the `v1.0.0` candidate, linked here (the PO pushes the tag; steps in [docs/release.md](release.md#v100-tag-checklist)). Action item `epic-12-deferred-12.4-green-release-device-run`.
- Before the tag: the Key Flow suite on an emulator, as `docs/release.md` requires. Last local run: 2026-12-08 before `v0.12.0`, `dff636ea` on `GalaxyS24FE_API36`, offline, flows 1, 2, 3, 6, 7, 8 and 9 pass (evidence kept outside the repository). Run it again before the `v1.0.0` tag if app code changes after `v0.12.1`.
- The `cornerR8` emulator step (GH #500) has now run on GitHub: `LiteRtStickerCenterDetectorDeviceTest` 4 of 4, none skipped, in the `instrumentation` job of the `v0.12.0` and `v0.12.1` runs (action item `issue-500-deferred-release-cornerr8-step-unproven` done 2026-12-09). Keep watching it on the `v1.0.0` run.
- Device-session items 5.3 to 5.5 were not run (resume plan in the [device-session README](evidence/release-device-session/README.md)); they were not re-planned after #507 was closed as not planned (2026-12-05).

#### Green release runs

Each Release pilot run finished `success`, including its `instrumentation` and `smoke` jobs. Run numbers are per workflow and are the versionCode: `v0.9.0` is 1, `v0.10.0` (failed) 2, `v0.10.1` 3, `v0.11.0` 4, `v0.11.1` 5, `v0.12.0` 6, `v0.12.1` 7. `v0.12.0` uploaded as a draft; `v0.12.1` uploaded with status `completed` (repository variable `PLAY_RELEASE_STATUS`, set 2026-12-08).

| Tag | Commit | Run | Started (UTC) |
| --- | --- | --- | --- |
| `v0.9.0` | `efa3b589fd305702774aafe81730ac398355d80d` | [43358827489](https://github.com/hebelmx/Cubentia/actions/runs/43358827489) | 2026-11-13 |
| `v0.10.1` | `f53f676ef58a92e0727daccd72bcd2e1af270631` | [45531395685](https://github.com/hebelmx/Cubentia/actions/runs/45531395685) | 2026-11-25 02:13 |
| `v0.11.0` | `4e31a8e24b8654856d260a3766fbfd3671870060` | [46508199328](https://github.com/hebelmx/Cubentia/actions/runs/46508199328) | 2026-11-30 20:38 |
| `v0.11.1` | `62bb17b7a88ca284302ba1aece0247ec35ed291d` | [46916918096](https://github.com/hebelmx/Cubentia/actions/runs/46916918096) | 2026-12-02 15:37 |
| `v0.12.0` | `dff636ea5faf601b70bba0e0930758f602e19297` | [48130235871](https://github.com/hebelmx/Cubentia/actions/runs/48130235871) | 2026-12-08 18:26 |
| `v0.12.1` | `1b8645d9838312e73ccc9f27c691694999535dcf` | [48139853003](https://github.com/hebelmx/Cubentia/actions/runs/48139853003) | 2026-12-08 19:15 |

`v0.11.0` passed on attempt 2: attempt 1 failed on a `ContinuousSessionWriterTest` timeout, fixed in PR #475 ([10.11 evidence](evidence/10-11/README.md)). The gate closes on a green run for the `v1.0.0` candidate.

#### The v0.10.0 release run (history)

`v0.10.0` was tagged at `23e1de476278a7decdd0308e55b78f8582975582`. Its run [45514196023](https://github.com/hebelmx/Cubentia/actions/runs/45514196023) failed at the `instrumentation` job (Key Flow `flow2`, `flow3`, `flow6` and `flow8`; the androidTest suite lagged the entry-level picker and editor changes). The `release` job was skipped, nothing reached Play, PR [#360](https://github.com/hebelmx/Cubentia/pull/360) fixed the tests, and the `v0.10.0` tag was deleted.

### Gate 4: beginner pilot (Missing)

- Protocol: [docs/pilot-session-protocol.md](pilot-session-protocol.md). Runbooks: [docs/release.md](release.md), [docs/play-first-publish.md](play-first-publish.md). Story 7.8 (#126).
- Pilot tracking [#127](https://github.com/hebelmx/Cubentia/issues/127) was closed as not planned on 2026-11-30 in favour of open testing. A pilot is still expected: on 2026-12-02 the PO said an adult pilot happens before production, with adult testers only and with however many testers can be recruited, even fewer than about eight; no date ([12.5 evidence](evidence/12-5/README.md)). The child usability test ([#520](https://github.com/hebelmx/Cubentia/issues/520)) was closed as not planned on 2026-12-05.
- No pilot record exists. Nothing in the repository shows task completion, hint use or confusion points recorded for a beginner, so the gate has no partial credit.
- Severity-1/2 issues: see the list below; none of them is a pilot finding.
- Owed by the PO: run the pilot with the protocol; Claude records the results here.

### Gate 5: offline, state recovery, accessibility (Partial)

**Offline: partial**

- The release manifest has no `INTERNET` permission (`:app:checkReleaseMergedManifest`, `:app:checkPrivacyFacts` in CI; `docs/privacy-facts.json`, `"internetPermission": false`).
- Every release tag runs the Key Flow suite offline on the emulator with the debug build; the three green runs above include it. Local offline runs: 7 of 7 on two emulators with the debug build ([12.3](evidence/12-3/README.md)), again 7 of 7 on API 36 in [pass 2](evidence/12-18/pass2/offline/). The Lenovo and Galaxy offline runs of pass 2 were not run (adb over Wi-Fi drops).
- Release code on a physical device: device session 2026-11-23, Block 1, benchmark build (release code, R8, debug-signed) at `dfc5c3d6864968e455f09de4bfd3e0ab87e8228b`: 1.3 PASS (Learn, a Lesson check, a Stage 2 Lesson, the Library, *Enter colors* and Solution Playback in airplane mode on the Lenovo) and 1.4 PASS (no Android permission on either device) ([evidence](evidence/release-device-session/README.md#block-1-release-build-smoke-blocks-127)). That predates the camera: the release asks for `CAMERA` since 0.11.0, so 1.4 and these runs prove the camera-free build only.
- **Owed (PO):** install a release build fresh from a Play track on a reference device, airplane mode on, Course, Library, cube entry and solve, cold start and resume; record device, versionCode, date and result in the PO items table of [12.3 evidence](evidence/12-3/README.md) (the row is blank). The runbook still lists it under [Before production](release.md#before-production). Note: its action item `epic-12-deferred-12.3-phys-offline-release` was settled as "tracked in #507", and #507 was closed as not planned on 2026-12-05 with this item named as never recorded. The PO decides whether to run it or to record a waiver in the 12.3 table (see "Decisions for the PO"); no waiver is recorded today.

**State recovery: proven for the debug build.** Stories 6.1 (#57), 6.2 (#58), 6.5 (#61), 12.13 (#103); `SessionSnapshotRestartTest`, `RoomCheckpointRepositoryTest`, `CheckpointTest`; Block 1.2 PASS (progress kept after force-stop and relaunch, benchmark build).

**Accessibility: partial**

- Automated: Story 12.1 audit (#101; `app/src/test/.../ui/a11y/`), run in CI.
- The PO reported the device TalkBack and Switch Access pass on 2026-11-13 (#135); the per-flow table in [docs/accessibility-manual-check.md](accessibility-manual-check.md) is still empty.
- Device session 6.8 (2026-11-24): the cube editor passes TalkBack (Galaxy) and 200% text (Lenovo, Galaxy); 6.9 re-checked the #354 Close dialog under TalkBack ([evidence](evidence/release-device-session/README.md#69--354-editor-close-confirmation-re-check-on-the-merged-fix-2026-11-24)).
- Since then, TalkBack and large-type work is emulator evidence only ([#507 adb evidence](evidence/gh-507/README.md), headless emulators, speech text only; [gh-499](evidence/gh-499/README.md), [gh-519](evidence/gh-519/README.md): no real TalkBack pass). Samsung TalkBack on the Galaxy and the Lenovo 2D-net silence are not planned (PO, 2026-12-05).
- Performance: the editor paint still drops frames on the Lenovo (device session 6.8: 18 to 27% janky frames, p99 65 to 113 ms; [gh-502](evidence/gh-502/README.md)); action item `issue-502-deferred-lenovo-paint-frames`, low, not release-blocking by its own text.
- **Owed (PO and Claude):** the accessibility manual check and the performance pass on the camera Key Flows 4, 5 and 9 steps 1 to 3 (Lenovo and S24 FE), recorded beside this gate (action item `retire-v1-1-camera-flow-passes`, open; it named the 0.11.0 build, so the release candidate is the sensible target and the PO may instead waive it explicitly). Also the per-flow table.

**Stability: Missing.** Android vitals from the closed-testing build: [12.3 evidence](evidence/12-3/README.md) says "Pending" (internal track: "Not enough data", 0 crash and 0 ANR clusters, versionCode not recorded). Owed by the PO, runbook [Before production](release.md#before-production), step 1 (action item `epic-12-deferred-12.3-play-vitals-review`; recording "too little data" is not a pass, and promoting without a reading is a PO decision recorded in the same table).

**Privacy and Data safety.** Play Data safety "No data collected or shared" was confirmed 2026-11-20 on a camera-free build ([12.3 evidence](evidence/12-3/README.md)); for 0.11.0 the PO reported on 2026-11-30 it was unchanged and the form was not re-opened ([10.11 evidence](evidence/10-11/README.md)). Re-confirm it for 1.0.0 (see [the listing](store/listing-1.0.0.md)).

### Gate 6: scan flows have a manual fallback; no unvalidated Scan Result (Unproven)

**What ships.** Release flag levels (`build-logic/src/main/kotlin/dev/cubentia/buildlogic/policy/FeatureFlagLevels.kt`, the single source): `CAMERA_SCAN` GA, `CASE_RECOGNITION` GA, `QUICK_SCAN` BETA, `PLACEMENT` BETA, `ADAPTIVE_ASSISTANCE` GA, `TEST_ME` BETA. Since 0.11.0 (Story 10.11 run 1, PO decision 2026-11-30) `CAMERA_SCAN`, `QUICK_SCAN` and `PLACEMENT` are above OFF in release; `CASE_RECOGNITION` stayed OFF through 0.11.1 and goes to GA in the next release (Story 10.11 run 2, PO decision 2026-12-04, "build it, but no beta label"): *Recognize case* in the Library opens the Guided 6-face Scan, with *Enter colors instead* as its manual fallback. The 2026-11-24 statement "camera OFF in 0.11.0/v1.0.0" no longer applies.

**Proven now**

- The release declares `CAMERA` as its only runtime permission and no `INTERNET` (`checkReleaseMergedManifest`, `ManifestPolicy`); the camera classpath allows CameraX and LiteRT only (`checkReleaseCameraClasspath`); `docs/privacy-facts.json` schema 2 with `"cameraFramesLeaveDevice": false`, checked by `:app:checkPrivacyFacts` and by the site's privacy check. All run in CI.
- Manual fallbacks exist in code and are covered by Robolectric tests: Guided Scan and Quick Scan offer *Enter colors instead*; Quick Scan offers *Scan face by face*, and a detector failure shows the unavailable card with both; Placement keeps *Choose another Stage* and *Choose my level*; Quick Check is optional, verifies only a match, and on a mismatch offers *Scan all 6 faces* or *Use my cube as it is now*; no Scan Result reaches the Solver without Scan Review or the Manual Cube Editor's validation. (`AppShellRecognizeTest`, `ScanReviewScreenTest` and the other `app/src/test` classes; the release unit tests run in PR CI with `-Pcubentia.releaseUnitTests=true`.)
- 0.11.0 on devices: the PO reported on 2026-11-30 that 0.11.0 works on the Galaxy and the Lenovo and submitted it for open testing; the per-item results of the [first-publish section 6](play-first-publish.md#6-promote-0110-to-open-testing) check are not recorded in the repository ([10.11 evidence](evidence/10-11/README.md)).
- Recognize case, debug build on the Lenovo, 2026-12-04: a real cube scrambled by the PO, six faces scanned, one sticker corrected, accepted; named OLL 37 in 489 ms, and the accepted state matches the catalog's inverse algorithm sticker for sticker ([11.4 evidence](evidence/11-4/README.md)). Not covered there: the release build, the Galaxy S24 FE, a PLL case, the not-at-last-layer and solved results.
- Emulator and replay evidence for the Quick Scan fitter and the image replay is in [10-34](evidence/10-34/image-replay-emulator.md) and [gh-497](evidence/gh-497/README.md). The `cornerR8` sticker-detector test (R8 keep rules) passed 4 of 4 on GitHub in the `v0.12.0` and `v0.12.1` release runs (emulator, not a physical device).

**Not proven.** No device run of the shrunk release build exercises these fallbacks; no device run exists for the code merged after `v0.11.1`, which `v0.12.0` and `v0.12.1` shipped to internal testing on 2026-12-08 (205 commits by the 2026-12-06 count, plus free-order Quick Scan: Recognize case, Quick Scan robustness and TalkBack cue pacing, scan review net, the #556 and #558 fixes, the removal of the two-corner code in #559). The PO's 2026-11-30 decision waived the rest of Story 10.33 (device matrix) and Story 12.18 for 0.11.0 only; neither is closed. Known risks: Quick Scan often stops short of 6/6 (it is BETA and the listing says so); #449 (an early layer turn mixing pre-turn and post-turn stickers) was open in Story 10.38; red and orange stickers were left unread in two Galaxy scans on 2026-12-04 (light not recorded; closed as not planned). Story 10.11 is still `in-progress` in `sprint-status.yaml` (run 2).

**Owed (PO)**

- Before the release that ships Recognize case: *Library > Recognize case* on a device with the release build (FR-28 targets), check the published privacy page wording, paste the listing, re-confirm Data safety, choose the version and push the tag (action item `story-11.4-device-check-and-release-steps`, high).
- The device check of every raised flow on that build (Guided Scan, Quick Scan, Placement, Quick Check, Recognize case), including permission denial and *Enter colors instead*; record device, versionCode, date and each item's result in `docs/evidence/10-11/README.md` (the steps are in [first-publish section 6](play-first-publish.md#6-promote-0110-to-open-testing)). Gate 6 is re-run on the `v1.0.0` tag by Story 12.5.
- SM-8 comes from the pilot.

## Success metrics SM-1 to SM-9 (PRD §8)

All nine are pilot metrics; SM-5 and SM-7 also use on-device statistics. The pilot has not run, so no baseline exists for any of them. SM-10 (stability) is Gate 5's Android vitals item. PRD §8 sets targets only after the first round; none is claimed here.

| Metric | Baseline | Source |
| --- | --- | --- |
| SM-1 First-solve completion | Not measured (pilot not run) | Pilot |
| SM-2 Independent solve of a fresh Scramble | Not measured (pilot not run) | Pilot |
| SM-3 Recovery without restarting the Lesson | Not measured (pilot not run) | Pilot |
| SM-4 Comprehension of Objectives and Move instructions | Not measured (pilot not run) | Pilot |
| SM-5 Hints per attempt falling over attempts | Not measured (pilot not run) | Pilot and on-device |
| SM-6 Time and sessions to a first solve | Not measured (pilot not run) | Pilot |
| SM-7 Incorrect Moves per Lesson and Stage | Not measured (pilot not run) | Pilot and on-device |
| SM-8 Scans valid on the first attempt | Not measured; the pilot's scan tasks record it (`docs/pilot-session-protocol.md`, task 6). `docs/scan-accuracy.md` measures recognition accuracy, not this metric | Pilot |
| SM-9 2-look LL progression | Not measured (pilot not run) | Pilot |

## Severity-1 and severity-2 issues

Severity uses the pilot protocol's scale: **1** blocks progress with no workaround; **2** major confusion or failure that needs help. Severities are quoted from their source (the 2026-11-19 draft's "Proposed severity" column, and device session 6.8 F4 for #354); the GitHub issues carry no severity, and no per-issue PO confirmation is recorded. The PO stated on 2026-11-24 that the severity-1 and severity-2 issues were triaged and fixed through the issue-orchestrate runs and the device sessions. Evidence: [device-session README](evidence/release-device-session/README.md) and the 2026-11-18 internal-testing records.

| Issue | Severity (source) | Resolution |
| --- | --- | --- |
| [#206](https://github.com/hebelmx/Cubentia/issues/206) gestures misfire | 1 proposed | Fixed, PR #213 (`aa0ef871`); closed |
| [#207](https://github.com/hebelmx/Cubentia/issues/207) view rotated / Reset view | 2 proposed | Fixed, PR #214 (`c2f56134`); closed |
| [#354](https://github.com/hebelmx/Cubentia/issues/354) editor Close discards without asking | 2 proposed (6.8 F4) | Fixed, PR #357 (`3cf43072`); re-checked in 6.9 (PR #359); closed |
| [#194](https://github.com/hebelmx/Cubentia/issues/194) Quick Scan re-asked face merged 180° | 1 proposed | Fixed, PR #217 (`1bc07e41`); closed |
| [#195](https://github.com/hebelmx/Cubentia/issues/195) Quick Scan corner guide can't be matched | 1 proposed | Closed as not planned 2026-11-25 UTC; re-triaged 2026-11-30 as superseded: the two-corner pipeline was replaced by the continuous Quick Scan (Stories 10.30 to 10.32) and its code was removed on 2026-12-05 (#559). Not fixed |
| [#196](https://github.com/hebelmx/Cubentia/issues/196) Quick Scan corners fail on dark glossy backgrounds | 2 proposed | Same as #195: superseded, not fixed |

Open GitHub issues today (2026-12-09): none. #556 and #558 were closed after their leftover PRs (#570, #571) merged. The other 2026-11-23/24 device-session and label-review issues (#313 to #326, #337, #338) have no severity recorded; none is recorded as severity 1 or 2. Severity-3/4 and v1.x items stay in GitHub issues; see `_bmad-output/planning-artifacts/sprint-change-proposal-2026-11-24-github-issue-triage.md`. Measurement-driven revisions already resolved: `sprint-change-proposal-2026-11-11-preparing-copy-and-benchmark.md` (#112, #123) and `sprint-change-proposal-2026-11-12-lenovo-minimum-reference.md` (PR #120, `docs/evidence/lenovo-tb128xu/`).

## Open action items

From the `action_items` of `sprint-status.yaml` (status `open`; 15 on 2026-12-09). "Blocks v1.0.0" follows each item's own text and Story 12.18's triage ([action-item-triage](evidence/12-18/action-item-triage.md)); the PO can waive any of them explicitly, and this checklist does not.

### Block v1.0.0

| Item | What | Owner | Gate |
| --- | --- | --- | --- |
| `epic-12-deferred-12.3-play-vitals-review` | Android vitals of the closed-testing build, with versionCode, in the 12.3 table | PO | 5 |
| `epic-12-deferred-12.4-green-release-device-run` | Green release run on the `v1.0.0` tag, linked here (the three earlier green runs are recorded above) | PO tags; Claude records | 3 |
| `epic-12-deferred-12.4-pilot-sm-baselines` | Adult beginner pilot and SM-1 to SM-9 baselines (the item says 0.11.0; the pilot now runs on the candidate) | PO | 4 |
| `scp-2026-11-24-release-gates-on-camera-build` | Re-run this checklist on the camera build | Claude (this refresh), PO for the evidence | 3, 4, 6 |
| `scp-2026-11-24-redo-12-3-po-items-camera-build` | Vitals and the offline device check redone for the camera build's versionCode | PO | 5 |
| `retire-v1-1-camera-flow-passes` | Accessibility and performance pass on camera Key Flows 4, 5 and 9 steps 1 to 3 | PO and Claude | 5 |
| `story-11.4-device-check-and-release-steps` | Recognize case on a release build, privacy page wording, listing, Data safety, version and tag | PO | 6 |
| `issue-519-deferred-keyflow-talkback-ux-doc` | Key Flow suite on an emulator before the tag (blocks the tag; last run 2026-12-08 before `v0.12.0`, 7 of 7); the EXPERIENCE.md note for the short-landscape Solve layout and the TalkBack pass do not block it | Claude (run, note), PO (TalkBack) | 3 |

### Do not block v1.0.0

| Item | What |
| --- | --- |
| `issue-498-device-protected-copy` | Device check of the Quick Scan session copy tool (low) |
| `issue-497-deferred-lattice-snap-device-scan` | No physical-device Quick Scan with the 2^-20 px peak snapping (medium, unverified); worth a look in the Gate 6 device check |
| `issue-502-deferred-lenovo-paint-frames` | Editor paint drops frames on the Lenovo (low) |
| `issue-506-deferred-lenovo-debug-latency-test` | Detector latency on cornerR8 on the Lenovo (low) |
| `issue-506-deferred-planned-recovery-harmful-feedback` | Planned-recovery Move judged Harmful in Test me (needs a product decision) |
| `issue-507-deferred-talkback-glyph-letters` | Spoken glyph letters outside the review net (low) |
| `issue-507-deferred-bench-find-then-click-stale` | UI Automator stale button in a benchmark harness (medium, unverified; harness only) |

Also in progress, not action items: Story 10.11 (run 2 steps above), Story 12.5 (store listing and portfolio; [12.5 record](evidence/12-5/README.md)) and Story 12.18 (settle open action items, pass 3 done 2026-12-05).

## Decisions for the PO

1. Settled: #570 and #571 merged on 2026-12-06 and ship in `v0.12.0`. Run the device checks on the `v1.0.0` candidate so they cover them.
2. Run the release-build offline check from a Play track, or record a waiver in the 12.3 table (#507 was closed as not planned and named it as never recorded).
3. Run the camera Key Flow 4, 5 and 9 passes on the candidate, or waive them in writing.
4. Pilot timing: the adult pilot gates production by the PRD; confirm it still comes first, or record a PO decision to promote without it.
5. Version: the next tag. This refresh assumes `v1.0.0`; the next `versionCode` is the next run number of the Release pilot workflow (8 if nothing else ran; confirm).
