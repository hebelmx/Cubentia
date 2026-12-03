---
title: 'gh-506: core tests, tutor fixes and CI tooling follow-ups'
type: 'chore'
created: '2026-12-03'
status: 'in-progress'
baseline_revision: '91fe7ea8a3d9f3666a80e3c5e311f33f51136f09'
review_loop_iteration: 0
followup_review_recommended: false
context: ['{project-root}/AGENTS.md']
warnings: [multiple-goals, oversized]
deferred: []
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

## Design Notes

"Missing any turn of a face" is read per face present, because the hazard it guards (same-face pruning) only exists for a partly listed face.

## Verification

**Commands:**
- `./gradlew --no-daemon spotlessCheck build :app:checkCameraSize` -- BUILD SUCCESSFUL
- `./gradlew --no-daemon -p build-logic test` -- BUILD SUCCESSFUL
- the release011 gate command and the center-model unittest above -- pass
- `ANDROID_SERIAL=emulator-5580 ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.cubentia.app.camera.LiteRtStickerCenterDetectorDeviceTest` -- passes with stills pushed
