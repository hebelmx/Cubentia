---
title: 'Story 10.11 run 1: release 0.11.0 with camera features on'
type: 'feature'
created: '2026-11-30'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: 'aa8e271bd50eec93fcc0ff7dbb77553ad5219f9e'
context:
  - '{project-root}/_bmad-output/implementation-artifacts/epic-10-context.md'
  - '{project-root}/docs/release.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Release builds are camera-free. The PO wants continuous Quick Scan in the next build, to be promoted by hand to open testing.

**Approach:** Raise `CAMERA_SCAN` to GA, `QUICK_SCAN` and `PLACEMENT` to BETA in release; align tests, privacy facts, docs and the public privacy page; release as `v0.11.0`. PO decision 2026-11-30: "Go: Quick Scan beta, waive 12.18 and the rest of 10.33".

## Boundaries & Constraints

**Always:** The website check reads the facts from a public app repo (PO choice B, 2026-11-30: make RubikXplorer public, after a pre-publication scan). `CASE_RECOGNITION` stays OFF. Release size stays below 30,000,000 bytes. Only runtime permission is CAMERA; no INTERNET. Record the BETA call and both waivers in the PRD memlog. Two PRs (app, cubentia-site) for PO review. Signed tag only after both merge and a green local Key Flow run on an emulator.

**Never:** Merge without PO review. Close waived stories, action items or issues as done. Include Story 10.38 or other recognition fixes. Upload or promote anything in Play Console. Touch physical devices.

</frozen-after-approval>

## Code Map

- `build-logic/src/main/kotlin/dev/cubentia/buildlogic/policy/FeatureFlagLevels.kt:38-45` -- `releaseGa`/`releaseBeta`; target equals the existing `release011` profile (line 75). Plugin composes camera sources, model, manifest and keep rules from these levels; `benchmark` follows release.
- `build-logic/src/test/kotlin/dev/cubentia/buildlogic/` -- `policy/FeatureFlagLevelsTest.kt:17-21`, `policy/CameraPolicyTest.kt:46-53`, `functional/CameraCompositionFunctionalTest.kt` (:37,:91,:105,:181,:242,:283; need explicit all-OFF fixtures), `functional/CheckMergedManifestFunctionalTest.kt:57`.
- `app/src/test/.../flags/BuildConfigFeatureFlagsTest.kt:16` -- expects release flags OFF.
- `docs/privacy-facts.json` -- generated; becomes schema 2.
- Strings and BETA notes already exist (`en.json:134-135,743`); CASE_RECOGNITION has no release entry point. No UI change expected.

## Tasks & Acceptance

**Execution:**
- [x] `FeatureFlagLevels.kt` -- add CAMERA_SCAN to releaseGa, QUICK_SCAN and PLACEMENT to releaseBeta; fix KDoc.
- [x] listed tests -- update expectations, keeping all-OFF coverage through fixtures.
- [x] `docs/privacy-facts.json` -- regenerate with `:app:writePrivacyFacts`.
- [x] PRD `.memlog.md` -- record the PO decision, waived items and known risks (Quick Scan often fails to reach 6/6; #449 open).
- [x] `docs/release.md`, `docs/play-first-publish.md` -- camera permission wording; correct the site ordering; open-testing promotion note.
- [x] `docs/pilot-session-protocol.md` -- one scan task each for Guided Scan, Placement, Quick Scan (beta note read aloud).
- [x] `docs/release-gates-v1.0.md` -- camera now ON; gate 6 listed as unproven; #195/#196 re-triaged as superseded (retired two-corner pipeline).
- [x] `docs/store/listing-0.11.0.md` -- draft description naming each feature, "(beta)" for Quick Scan and Placement, on-device reading, nothing saved or sent.
- [x] cubentia-site `site/privacy/index.html`, `privacy-policy.json` -- camera statements, new effective date, `check_privacy.py --update`.
- [x] sprint-status -- 10.11 in-progress; 10.33 and 12.18 unchanged.

**Acceptance Criteria:**
- Given the release variant, when built, then levels equal `release011`, the merged manifest declares CAMERA and no INTERNET, and `checkReleaseSize` passes.
- Given the new facts file, when the site check runs against it, then it passes.

## Implementation Notes

- Verification on `0da21b97` (2026-11-30): build-logic tests (--rerun-tasks), `build`, release bundle, size (26,401,322 B), privacy facts, ELF alignment, site check, release-APK smoke (debug-signed universal APK) and offline Key Flow 7/7 on emulator-5554 all pass. An earlier `:app:testDebugUnitTest` run hit its 15 min timeout while two other sessions loaded the machine.

- Project root for all app paths is `/mnt/e/Dynamic/IndFun/RubikXplorer-story-10-11` (a git worktree). Never edit `/mnt/e/Dynamic/IndFun/RubikXplorer`.
- cubentia-site is cloned at `/mnt/e/Dynamic/IndFun/RubikXplorer-site-10-11`; work there on a new local branch.
- Implementation is local only: no push, no PR, no `gh variable`/visibility changes, no physical devices. Gradle: `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64`, `--no-daemon`.

## Spec Change Log

## Review Triage Log

| Finding | Verdict and evidence | Route |
| --- | --- | --- |
| Guided Scan labelled "Scan face by face" in docs (Blind, Edge) | medium: en.json btn.solve.scan is "Scan my cube" | patch |
| Camera permission implies required camera/autofocus features (Blind) | medium: merged release manifest declares only camera.any required=false | patch |
| Release BuildConfig flag levels never asserted by an executed test (Gap) | medium: only testDebugUnitTest runs | patch |
| Closed-testing check moved into open-testing paragraph (Blind, Gap) | low: direct correction | patch |
| release.md order omits public repo and other fact changes; no failed-release recovery (Blind, Edge) | low: site check cannot pass while private; recovery step not added | patch |
| Gate doc stale SM-8, gate 5 permission evidence, camera Key Flow passes; Quick Check unlisted (Blind, Edge) | medium: doc contradicts shipped release | patch |
| Pilot protocol: Placement state, permission denial, observation columns, beta note text, Quick Check (Blind, Edge) | medium: tasks not executable as written | patch |
| Listing and open-testing checklist omit Quick Check, short description, device check; listing note inaccurate (Blind, Edge) | medium: promotion could proceed unchecked | patch |
| Privacy page lacks in-memory and manual-alternative statements and start version (Blind) | medium: story AC2 | patch |
| Waiver does not name open release blockers (Blind) | low: record them in memlog without claiming individual acceptance | patch |
| ARCHITECTURE.md still camera-free (Edge) | low: line ~114 verified | patch |
| cornerR8 comment stale (Blind, Edge) | low: never shipped; comment only | patch |
| release011 override now equals release (Blind) | low: harmless pinned duplicate; removing it changes CI wiring | reject |
| release.md order differs from open action scp-2026-11-24-site-order-0-11-0 (Blind) | false: that order cannot pass the exact-match check (Design Notes) | reject |
| AGENTS.md still says camera flags stay OFF (Blind) | medium: agent-context file | defer |
| PR CI runs no ELF alignment, release unit tests or release lint (Edge) | low now: ELF checks run locally and pass 2026-11-30 | defer |
| No automated LiteRT inference in a shrunk build (Gap) | medium: manual internal-track check is the only 0.11.0 gate | defer |

## Design Notes

Site order: the check matches facts exactly, so it cannot pass against `v0.10.1`. Merge app PR → `APP_REF=main` → merge site PR → tag → after the release run, `APP_REF=v0.11.0` and re-run Pages.

Unproven risk: release Guided Scan falls back to the pure-Kotlin `CornerLocator`, while debug device evidence may have used the LiteRT corner detector. The PO checks Guided Scan on the internal-track build before promoting.

## Verification

**Commands:**
- `./gradlew -p build-logic test` -- pass
- `./gradlew spotlessCheck build :app:bundleRelease :app:checkReleaseSize :app:checkPrivacyFacts` -- pass
- release-APK smoke on an emulator, then `OFFLINE=1 tools/run-keyflow-rotation.sh emulator-5554 local` -- pass
