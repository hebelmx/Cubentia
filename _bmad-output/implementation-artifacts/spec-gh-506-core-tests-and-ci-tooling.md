---
title: 'gh-506: core tests, tutor fixes and CI tooling follow-ups'
type: 'chore'
created: '2026-12-03'
status: 'done'
baseline_revision: '91fe7ea8a3d9f3666a80e3c5e311f33f51136f09'
review_loop_iteration: 0
followup_review_recommended: false
context: ['{project-root}/AGENTS.md']
warnings: [multiple-goals, oversized]
deferred:
  - summary: >-
      The parity test physical fail branch and opt-out argument have no device proof, and nothing ran on arm64.
    evidence: |-
      Only TuningStillsPolicyTest covers the decision; run the test on a physical device with no stills, with and without cubentia.allowMissingTuningStills, and with the PNG stills.
    location: >-
      app/src/androidTestDebug/kotlin/dev/cubentia/app/camera/LiteRtStickerCenterDetectorDeviceTest.kt
    severity: medium
  - summary: >-
      The release-tag instrumentation run pushes no tuning stills, so it always skips parity.
    evidence: |-
      run-instrumentation.sh runs on an emulator without a push step.
    location: >-
      .github/scripts/run-instrumentation.sh
    severity: low
  - summary: >-
      The AGENTS.md CI tier description omits the new camera size, release011 and center-model checks.
    evidence: |-
      AGENTS.md 3-Tier CI Pipeline section; agent-context file, not edited by this run.
    location: >-
      AGENTS.md
    severity: low
  - summary: >-
      A planned recovery Move judged Harmful still shows Harmful feedback in Test me.
    evidence: |-
      AdaptiveAssistanceSessionTest asserts the feedback stays; changing it is a product decision.
    location: >-
      core/application/src/main/kotlin/dev/cubentia/application/session/Reduce.kt
    severity: low
  - summary: >-
      The archived sticker tool argument defaults are checked only by hand.
    evidence: |-
      No test covers evaluate.py without --model or the trainer output paths.
    location: >-
      tools/sticker-model/
    severity: low
---

<intent-contract>

## Intent

**Problem:** GitHub issue #506 collects deferred code-health items: a retired tool folder with a dead default path, CI gaps, a loose and silently skipping detector parity test, three small tutor defects, a weak certainty assertion and an unmeasured fast-device test timeout.

**Approach:** Resolve the eight in-scope items with the smallest change each, prove each with a test or run, and save evidence under `docs/evidence/gh-506/`.

## Boundaries & Constraints

**Always:** All shell commands run from `/mnt/e/Dynamic/IndFun/Cubentia-issue-506` (start each with `cd`); write to no other checkout; stay on branch `chore/issue-506-tests-and-ci`; commit locally only, each message ending `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`; obey AGENTS.md; keep CI job ids, job names, `needs` and the required check intact; `export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk`; use `--no-daemon` for full verification.

**Never:** The two file-splitting refactors (epic-5-retro-item-19, epic-7-retro-item-69). No push, PR, branch switch, state-changing `gh`, `bmad-orchestrate` skills, `./gradlew --stop`. No physical device (one is attached over USB: never run an unqualified `adb` or `connected*` task; always target `emulator-5580`). No deletion of tracked files. No edit of planning artifacts, `_bmad/`, `.claude/skills/`, `sprint-status.yaml`. No invented device measurement. Docs of the old 300 s limit belong to #508.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Partial face in moveSet | tutor config `moveSet` lists some but not all of X, X', X2 for a face | `ContentValidator` reports `InvalidTutorConfig(moveSet, <new detail>)`; content does not load | sealed problem, no throw |
| Whole faces only | `moveSet` holds all three turns of each face it names (not necessarily all six faces) | accepted | |
| maxDepth 3 | tutor config `maxDepth` 3 | `OUT_OF_RANGE` on `maxDepth`; schema maximum agrees | |
| Plan Move judged harmful | Planned Guided recovery, committed Move equals its next Move (virtual or physical confirm), adaptive on | `stepMistakes` unchanged, `cleanSteps` not zeroed by it, plan advances | |
| Off-plan harmful Move | same, a different harmful Move | counted as before | |
| Reopen after auto-demonstration | step escalated to DEMONSTRATE, demo played, screen leaves composition and returns | no replay | |
| Process death after it | snapshot round-trip | demonstrated steps restored; an old payload without the field decodes to empty | default value |
| New Lesson start | `LessonStarted` / `PracticeStarted` | demonstrated steps empty | |
| Stills absent, physical | no tuning stills, no opt-out | parity test fails with push instructions | |
| Stills absent, emulator or opt-out | emulator, or instrumentation arg opt-out | skipped via Assume | |
| Stills partly pushed | any device | fails | |

</intent-contract>

## Code Map

- `tools/sticker-model/{sticker_common.py:24,evaluate.py:297,test_model.py:25,train_sticker_model.py:314,README.md}` -- retired 10.23 shadow reader; `app/src/camera/debug/sticker/` no longer exists. Keep the folder: `tools/center-model/holdout_policy.py` reads its `holdout.json`, and Kotlin split tests read its files.
- `.github/workflows/ci.yml` -- jobs `app-release-checks` (runs `:app:checkReleaseSize`) and `r8-and-release011` (step "release011 fixture-writer guard"). `build-logic/src/test/.../functional/CiWorkflowTest.kt` asserts workflow content; its `singleOrNull` markers need each task named in exactly one step.
- Planning probe 2026-12-03, all passed locally: `:app:checkCameraSize`; `-Pcubentia.release011=true :app:checkRelease011{Size,ElfAlignment,MergedManifest,CameraClasspath,ShadowReader,FixtureWriter,SdkDenylist}` (1m39s warm); `python3 -m unittest discover -s tools/center-model -p 'test_*.py'` (7 tests, stdlib only, also on a clean `git archive` export).
- `app/src/androidTestDebug/kotlin/dev/cubentia/app/camera/LiteRtStickerCenterDetectorDeviceTest.kt` -- skip at :63-67, tolerance `maxDistPx <= 1.0` at ~:121, KDoc says 1.0 px and calls `Fixtures/corner/` gitignored (it is tracked), `isEmulator()` ~:628. `docs/evidence/10-31/litert-v2-int8-benchmark.md` §3-4: 0.0001 px measured on both physical devices 2026-11-25; PNG push commands (read-only).
- `app/src/sharedTest/kotlin/dev/cubentia/app/render/DeviceSpeedTier.kt` + `app/src/test/kotlin/dev/cubentia/app/render/DeviceSpeedTierTest.kt` -- pattern for a device policy shared with JVM tests.
- `core/domain/src/main/kotlin/dev/cubentia/domain/content/{ContentValidator.kt:135-170,ContentProblem.kt:180+,Model.kt:72}`, `core/domain/src/main/resources/content/schema/tutor-config.schema.json:11`. Shipped config is maxDepth 2 with all 18 turns. Reason for the rule: `RecoveryPlanner` prunes consecutive same-face turns (epic-4 retro item 3). Tests that load partial move sets or maxDepth 3 (`ContentLoaderTest.kt` ~:335-396, `ContentValidatorTest.kt` ~:184-232) need updating.
- `core/application/src/main/kotlin/dev/cubentia/application/session/Reduce.kt` -- `committed` ~:485, `followingPlan` ~:525, `adapted` ~:548, `commitPhysical` ~:715-756; `reduce`/`applied` ~:39-195 (generic clearing of feedback, Diagnosis, Guided recovery, `restoreNote`); start functions ~:339-460 reset tutor counters; `restore` ~:1101.
- `session/{SessionState.kt:131-150,336,SessionEvent.kt,SessionSnapshot.kt,TRANSITIONS.md}` (`TransitionsTableTest` needs a row and holds every event to it), `app/src/main/kotlin/dev/cubentia/app/data/SnapshotPayload.kt` (defaulted fields need no format bump, cf. `practiceEntry`).
- `app/src/main/kotlin/dev/cubentia/app/ui/lesson/LessonScreen.kt:603-618` -- `demonstrated = remember(lesson.id)`. Test: `app/src/test/.../ui/lesson/LessonScreenTest.kt` ~:2320.
- `core/domain/src/test/kotlin/dev/cubentia/domain/tutor/AssessTest.kt:281-295` -- VERIFIED-or-LIKELY assertion; commuting turns (U D) give LIKELY, see ~:320. Harmful-on-predicted cap already exists and is tested.

## Tasks & Acceptance

**Execution:**
- `tools/sticker-model/` -- mark the folder archived at the top of `README.md`; no default may point at the deleted asset: `evaluate.py` without `--model` exits with a clear archived message, `test_model.py` model-file tests skip with a reason, training output defaults under the gitignored `artifacts/`.
- `.github/workflows/ci.yml`, `CiWorkflowTest.kt` -- run `:app:checkCameraSize` in `app-release-checks`, the release011 gates above in `r8-and-release011`, and the center-model Python tests as a Tier 3 step; assert all three, unskippable.
- `LiteRtStickerCenterDetectorDeviceTest.kt` + new shared policy under `app/src/sharedTest` + JVM test -- tolerance 0.01 px; missing-all-stills fails on non-emulators unless instrumentation argument `cubentia.allowMissingTuningStills=true`; update KDoc.
- `DeviceSpeedTier.kt` + test -- HIGH becomes 600 000 ms (the item's allowed 450-600 s; equal to MID, so an unmeasured device is never held tighter than the mid tier); KDoc says it is unmeasured.
- `ContentValidator.kt`, `ContentProblem.kt`, `Model.kt`, schema, tests -- per matrix.
- `Reduce.kt`, `GuidedRecoverySessionTest.kt` or `AdaptiveAssistanceSessionTest.kt`, `TRANSITIONS.md` -- plan Moves are not mistakes; combined session test.
- `session/*`, `SnapshotPayload.kt`, `LessonScreen.kt`, tests -- demonstrated steps live in session state, recorded by a new `SessionEvent` that changes nothing else (no revision bump, keeps feedback, Diagnosis, Guided recovery and restore note) and persisted in the snapshot; reducer, snapshot round-trip and Robolectric reopen tests.
- `AssessTest.kt` -- assert exactly LIKELY with a fixture that has more than one candidate.
- `docs/evidence/gh-506/README.md` -- what each item changed and how it was proven, with logs; emulator parity run on `emulator-5580` (stills pushed as PNG per the 10-31 doc, max error lines captured; also an absent-stills run showing the skip); emulator shut down after. State that x86_64 does not prove arm64 and the physical fail branch is proven only by JVM policy test.

**Acceptance Criteria:**
- Given the branch, when `./gradlew --no-daemon spotlessCheck build :app:checkCameraSize` and `./gradlew --no-daemon -p build-logic test` run, then both pass.
- Given a code PR, when CI runs, then the camera size check, release011 gates and center-model tests run inside the existing jobs.

## Spec Change Log

## Review Triage Log

### 2026-12-03 — Review pass
- verdicts: 29 findings — high 0, medium 2, low 22, false 5, maybe-false 0
- findings:
  - `[low]` `[reject]` Intent: CI additions proven only locally, not on GitHub Actions — true; the caller forbids push and PRs, so a run is impossible here; reported as a gap
  - `[medium]` `[defer]` Intent: arm64 and the physical fail branch not exercised — grouped with the verification-gap wiring finding; needs a physical-device session
  - `[low]` `[patch]` Intent: 0.01 px basis omits the 2026-11-28 decoder change and the S24 FE was not re-measured — evidence README and constant KDoc now cite spec-issue-435 and say S24 FE was last measured on the earlier expectations
  - `[false]` `[reject]` Intent: only center-model Python tests added, other model suites stay outside CI — the action item names the tools/center-model tests
  - `[false]` `[reject]` Intent: emulators still skip without stills — the action item requires failure on physical devices only
  - `[low]` `[reject]` Intent: reopen test does not go through AppShell — AppShell close only clears openLesson and the same-Lesson reopen dispatches no start, which the screen-level toggle reproduces
  - `[low]` `[patch]` Intent: demonstration is recorded when started, so an interrupted one does not replay — comments corrected to say so; the replaced composition-local set was also marked at start
  - `[low]` `[defer]` Intent: a plan Move still shows Harmful feedback in Test me — grouped with the blind finding on the same
  - `[false]` `[reject]` Intent: two-look error count is not touched — the item concerns adaptive-assistance mistakes; TwoLookSolve counts off-Algorithm evidence, a separate rule
  - `[low]` `[patch]` Intent: no explicit recommendation for the unmeasured HIGH tier — added to the evidence README
  - `[false]` `[reject]` Intent: some changes go beyond the item text — each serves a listed item (dead default paths, stale comment, evidence)
  - `[low]` `[patch]` Blind: parity tolerance rests on an older measurement — same patch as the intent finding on the basis
  - `[low]` `[defer]` Blind: no automated run executes the parity test with stills — release emulator run skipped it before this change too
  - `[low]` `[patch]` Blind: a pushed JPEG counts as present at 0.01 px — JPEG fallback removed; emulator jpg-only and PNG runs recorded
  - `[low]` `[reject]` Blind: push requirement documented only in old evidence — the failure message names the document and section with the push commands and the opt-out
  - `[low]` `[defer]` Blind: AGENTS.md CI section omits the new gates — fix edits an agent-context file
  - `[false]` `[reject]` Blind: CI additions may exceed the 25 min limit and add no size protection — latest main run: R8 job about 5.5 min, release job about 8 min; the 0 B projection is stated in the evidence and the item asked for the task
  - `[low]` `[patch]` Blind: wording says played though recorded at start — comments corrected
  - `[low]` `[patch]` Blind: demonstratedSteps reset KDoc incomplete — KDoc corrected; reset paths share the start functions
  - `[low]` `[defer]` Blind: a plan Move still looks harmful to the Learner — pre-existing feedback; the item only asks not to count it; needs a product decision
  - `[low]` `[reject]` Blind: half turn entered as two quarter turns leaves the plan; untested edges — pre-existing plan-following rule (any other Move ends the plan); exempting it needs new matching logic
  - `[low]` `[patch]` Blind: retrain writes an absolute local path into provenance — path written relative to the repository or as the file name
  - `[low]` `[patch]` Blind: evaluate.py default name overwrites committed 10-23 evidence — README now says to pass --name
  - `[low]` `[reject]` Blind: HIGH tier now equals MID — the item allows raising it; collapsing the tier is a further refactor
  - `[low]` `[reject]` Blind: an evidence log holds a worktree path — harmless build output, as in other committed evidence logs
  - `[low]` `[patch]` Edge: .jpg stills count as present — same patch as the blind JPEG finding
  - `[low]` `[reject]` Edge: --output without --card writes the card under artifacts — unlikely use of an archived tool and the fix adds a branch
  - `[medium]` `[defer]` Verification gap: stills policy wiring in the device test is not automatically verified — needs physical-device runs with no stills, with and without the argument
  - `[low]` `[defer]` Verification gap: archived sticker tool argument defaults have only a manual check — tool retired and outside CI

## Design Notes

"Missing any turn of a face" is read per face present, because the hazard it guards (same-face pruning) only exists for a partly listed face.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build :app:checkCameraSize` -- BUILD SUCCESSFUL
- `./gradlew --no-daemon -p build-logic test` -- BUILD SUCCESSFUL
- the release011 gate command and the center-model unittest above -- pass
- `ANDROID_SERIAL=emulator-5580 ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.cubentia.app.camera.LiteRtStickerCenterDetectorDeviceTest` -- passes with stills pushed

## Auto Run Result

Status: done

### Summary
The eight in-scope items of GitHub #506 are implemented; the two file-splitting refactors are out of scope. Parity on arm64, the physical fail branch and a GitHub Actions run of the new CI steps remain unproven. The fast-device tier is 600 s and still unmeasured.

### Files changed
- `tools/sticker-model/` -- archived marker, no default points at the deleted model.
- `.github/workflows/ci.yml`, `CiWorkflowTest.kt` -- camera size, release011 gates, center-model tests.
- `LiteRtStickerCenterDetectorDeviceTest.kt`, `TuningStillsPolicy.kt` (+ test) -- 0.01 px, PNG only, fail on physical without stills.
- `DeviceSpeedTier.kt` (+ test) -- HIGH 600 s.
- `ContentValidator.kt`, `ContentProblem.kt`, `Model.kt`, tutor-config schema (+ tests) -- partial face and maxDepth 3 rejected.
- `Reduce.kt`, session types, `SnapshotPayload.kt`, `LessonScreen.kt`, `TRANSITIONS.md` (+ tests) -- plan Moves not counted; demonstrated steps in session state.
- `AssessTest.kt` -- exact LIKELY.
- `docs/evidence/gh-506/`, one comment in the 10-31 evidence -- proof.

### Review findings
- Patched entries: low only (10 rows, 7 distinct fixes in commit e7906f9a); no high or medium.
- Deferred: 5 entries (frontmatter).
- Rejected: every rejected row and its reason is in the Review Triage Log.

### Follow-up review
`false`: no high or medium entry was patched.

### Verification
- `./gradlew --no-daemon spotlessCheck build :app:checkCameraSize` after the patches -- successful.
- `./gradlew --no-daemon -p build-logic test --rerun` -- successful, 213 tests.
- release011 gates -- successful; center-model tests -- 7 passed.
- Emulator `emulator-5580` parity (implementation and patch runs): PNG stills pass at 0.0001 px; absent, partial and JPEG-only runs as recorded; emulator shut down.

### Residual risks
- x86_64 does not prove arm64.
- Older app builds likely cannot decode a snapshot with the new field (downgrade, not tested).
- During implementation `/tmp` filled up once; the temporary environment and emulator were removed and the run repeated.
