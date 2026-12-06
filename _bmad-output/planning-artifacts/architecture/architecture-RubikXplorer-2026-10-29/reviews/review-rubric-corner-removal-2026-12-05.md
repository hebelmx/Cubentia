# Rubric review: corner-code removal update (GH #559), 2026-12-05

Scope: uncommitted diff of ARCHITECTURE-SPINE.md. Checked against spec-gh-559-code-health.md, SCP 2026-12-04 recognize-case-grid-scan and the worktree code (commit c03532ce). No Gradle run.

## Verdict

PASS. No blocker. Findings are low and none requires a change before commit.

## Rubric

| Check | Result |
|---|---|
| Touched rules (AD-9, AD-10, AD-18) enforceable and consistent | Yes, with finding 1. AD-9 and AD-10 list the same torch-less readers. AD-18, the Stack row and the source tree agree on one model source set. |
| AD IDs stable | Yes. No AD heading added, removed or renumbered. |
| Dated history kept | Yes. Removal notes are dated and cite GH #559; the earlier SCP citations remain. See finding 3. |
| No new decision invented | Yes. The removal is the item SCP 2026-12-04 section 4 deferred and the #559 spec executed. Keeping cornerR8 matches the spec's "Always" boundary. |
| Matches code | Yes. No app/src/camera/corner; the only corner_keypoints.tflite is in tools/corner-model/; isLiteRtEnabled equals isContinuousModelEnabled; cornerR8 is opt-in; StickerCenterDetector is in app/src/camera/kotlin. |
| Present-tense statements about removed code | None found. Remaining mentions of the corner pipeline are dated history or supersession labels (AD-9 "Detection method" label, AD-18 "Flags compose the build" label, the three 2026-12-05 notes, the Stack row). Other "corner" hits are cube corners. cornerR8 is a live build type name. |

## Findings

1. Low. Mostly predates the diff. AD-18: "ships at most one model, sticker_centers_v2_int8.tflite" has no gate that states it. CameraClasspathPolicy checks dependencies, CameraSizePolicy checks size and forbidden artifacts, ShadowReaderPolicy rejects only sticker_reader assets and classes; none rejects another .tflite (for example one placed in app/src/camera/assets). The old text claimed the three "enforce this"; the diff narrows the claim to "camera composition and size rules", which is accurate, but leaves the one-model sentence resting on source-set composition. Adding a gate or asset test would be a new decision, so not for this update.
2. Low. Follow-up caused by this diff, outside the spine. The deferred-work.md entry from spec-gh-559 ("ARCHITECTURE-SPINE.md ... still describes the removed corner source set") is closed by this update and should be pruned in the same commit.
3. Low, optional. Introduced by the diff. AD-10 and the AD-9 torch rule drop "no app entry point since SCP 2026-12-04" for the corner Case capture. The AD-9 Case recognition bullet still records that SCP and the removal, so no decision history is lost. The AD-18 "Flags compose the build" label also does not name the 2026-12-04 or #559 change; the dated note under it does.
4. Low. Predates the diff, not about corner code. The Deferred section still says "Release keeps every camera flag OFF until Story 10.11 raises one", although AD-18's levels in build-logic now raise CAMERA_SCAN, QUICK_SCAN, PLACEMENT and CASE_RECOGNITION in release. Candidate for a later update.
