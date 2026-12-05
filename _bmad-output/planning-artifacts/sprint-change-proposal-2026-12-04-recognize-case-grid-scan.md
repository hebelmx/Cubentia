# Sprint Change Proposal — Recognize case uses the Guided 6-face Scan and ships in release

- **Date:** 2026-12-04
- **Trigger:** product-owner request to put *Recognize case* into the released app without the two-corner capture.
- **Mode:** Batch (unattended run; the PO approved the plan before the run)
- **Status:** Approved by the product owner on 2026-12-04. Told the plan in section 4, the PO said: "build it, but no beta label".
- **Scope:** Moderate. One new story (11.4), a Story 10.11 run (run 2) that raises `CASE_RECOGNITION`, and wording changes in the PRD, spine, UX and epics.
- **Supersedes:** the two-corner rule of SCP 2026-11-18 recognize-two-corners, and for releases after 0.11.1 every statement that Case recognition is OFF in release.

## 1. Issue Summary

Case recognition (FR-28) was built on two opposite top-corner captures (Story 11.3). It ships OFF in 0.11.0 and 0.11.1: the corner pipeline needs the legacy corner model and has never had saved device evidence on a release build. The app already ships a Guided 6-face Scan at GA that returns a whole validated cube, and `RecognizeCase.fromCube` already names the Case of a whole cube through `LastLayerMatcher` (it serves the Manual Cube Editor route).

## 2. Impact Analysis

| Area | Impact |
|---|---|
| PRD | FR-28, UJ-5, the FR-28 NFR row and one section 10 decision line. MVP scope does not grow. |
| Epics | New Story 11.4. Story 11.3 stays done; its capture AC is superseded. Story 10.11 gains a run 2 note. FR-28 inventory line. |
| Architecture | AD-9 (Case recognition reads the Guided Scan) and AD-18 (the corner source set is composed only into the `debug` and `cornerR8` build types, never into a build that ships). |
| UX | EXPERIENCE.md: Library *Recognize case* row, *Recognize capture* row, calibration note, BETA row, ambiguous and no-fit rows, Flow 5. |
| Code | Library -> *Recognize case* starts the Guided 6-face Scan; its accepted cube goes to `fromCube`. `CASE_RECOGNITION` is GA in release and benchmark. The corner source set and LiteRT corner model are not composed into them. |
| Privacy | No manifest, permission or SDK change expected: `CAMERA` stays the only runtime permission and release already composes the camera and LiteRT. Verified by `:app:checkPrivacyFacts` in Story 11.4. |
| Sprint status | Adds 11-4; reopens epic-11 and story 10-11 (run 2) until their work is done; adds action items. |

### Checklist summary

- [x] 1.1 Trigger: Story 11.3 (two-corner capture) held OFF by Story 10.11 run 1.
- [x] 1.2 Problem type: new stakeholder requirement (ship the feature without a corner model).
- [x] 1.3 Evidence: PO quote above; `FeatureFlagLevels.kt`; `RecognizeCase.fromCube`.
- [x] 2.1-2.5 Epic impact: Epic 11 gains one story. No epic is added, removed or resequenced.
- [x] 3.1 PRD, [x] 3.2 Architecture, [x] 3.3 UX, [x] 3.4 AGENTS.md, docs/ARCHITECTURE.md, release documents, pilot protocol, a listing draft, build-logic tests.
- [x] 4 Path: Direct Adjustment. Rollback is one level change.
- [x] 5 Proposal components: section 4.
- [x] 6 Approval: the PO quote above.

## 3. Recommended Approach

**Direct Adjustment.** Reuse the shipped Guided 6-face Scan, the shipped result screens and the one `LastLayerMatcher`. Effort is small. Risks: no device run has exercised this entry point in a release build; PRD gate 6 and the FR-28 targets are unmeasured on a release build; a misread that still validates would name a wrong Case.

## 4. Approved plan and detailed changes

The plan the PO approved:

1. Library -> *Recognize case*.
2. It opens the existing *Scan my cube* guided 6-face grid scan (`CAMERA_SCAN`, including its calibration, review and accept behaviour) instead of the two-corner capture.
3. It names the last-layer Case (for example "OLL 26", or the PLL Case once the top is oriented), and tapping it opens that Algorithm detail, reusing the existing result screens and `LastLayerMatcher` (no second matcher). The home frame is white on U, so the last layer is yellow; the Learner holds the cube only as the guided scan asks.
4. If the first two layers are not solved, the app says so; a solved last layer says so.

No corner model is needed for this button. The button ships in the release build with **no beta label**: `CASE_RECOGNITION` is **GA** in release and benchmark and still requires `CAMERA_SCAN` above OFF. Other features keep their labels (Placement stays BETA, also on *Start from my cube*). Recognizing never writes the Learner's current solve or lesson session. The corner code stays for the `cornerR8` test build; removing it is a deferred item.

### PRD
- FR-28 description and consequences: the capture is the Guided 6-face Scan or the Manual Cube Editor; a whole accepted cube names at most one Case.
- UJ-5 path; the *Case recognition* NFR row (time is counted from the accepted cube); section 10 decision line.

### Epics
- FR-28 inventory line; a note on Story 11.3; new Story 11.4; Story 10.11 run 2 note.

**Story 11.4: Recognize case from the Guided 6-face Scan**
- Given release or benchmark levels, when the Library opens, then *Recognize case* shows with no beta label, and tapping it opens the Guided 6-face Scan.
- Given an accepted scan (or an accepted Manual Cube Editor cube) with the first two layers solved, then the result names the OLL or PLL Case in any holding, and tapping it opens that Algorithm detail with its Demonstration playing.
- Given unsolved first two layers or a solved last layer, then the app says so.
- Given a live solve or lesson session, when a recognition runs, then the session is unchanged.
- Given a cancelled scan, a denial or *Enter colors instead*, then the Library or the Manual Cube Editor shows, and a result still being computed never replaces the editor.
- Given an accepted cube whose result is still being computed, then "Finding your case…" shows with *Close* (open item #505, due before the flag was raised).
- Given release or benchmark, then no corner model or corner source set is composed, `CAMERA` stays the only runtime permission and the release stays below 30,000,000 bytes.

### Architecture
- AD-9 and AD-18 as in section 2; stack table and source tree lines.

### UX
- As in section 2.

## 5. Implementation Handoff

- **Scope:** Moderate. **Who:** Developer, through `bmad-build-auto` (spec for Story 11.4, which is also Story 10.11 run 2).
- **Owed before the release that ships it (not done here):** the site privacy page wording check, pasting the listing text, re-confirming Data safety, a device check of this entry point on a release build (gate 6), the pilot task where a pilot runs, the version and tag.
- **Success criteria:** `spotlessCheck build`, `build-logic test`, `:app:checkPrivacyFacts` and `:app:checkReleaseSize` pass; an emulator run of a benchmark build shows the button with no beta label opening the Guided Scan.
