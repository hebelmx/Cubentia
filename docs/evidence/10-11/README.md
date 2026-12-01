# Story 10.11 (raise a camera feature above OFF): release 0.11.0

Recorded 2026-12-01. Decision by the product owner (hebelmx), 2026-11-30: "Go: Quick Scan beta, waive 12.18 and the rest of 10.33" (PRD memlog).

Release levels: `CAMERA_SCAN` GA, `QUICK_SCAN` BETA, `PLACEMENT` BETA, `CASE_RECOGNITION` OFF.

## Proof

| Point | Evidence |
|---|---|
| Release-prep change | PR #470, merged 2026-11-30 as `4e31a8e2`; levels in `build-logic/.../policy/FeatureFlagLevels.kt`; `docs/privacy-facts.json` schema 2 |
| Size below 30,000,000 bytes | 26,401,322 bytes estimated on `0da21b97` (Story 10.11 spec, Verification) |
| Tag and release run | Signed tag `v0.11.0` on `4e31a8e2`; release run 46508199328 passed on attempt 2 (attempt 1 failed on a `ContinuousSessionWriterTest` timeout, fixed in PR #475) |
| Public privacy page | `hebelmx/cubentia-site` PR #11 merged; `APP_REF=v0.11.0` set after the release run; Pages run passed 2026-11-30 23:11 UTC |
| Play Console Data safety | Product owner reported 2026-11-30: unchanged since the last review (saved 2026-11-14, #127); the form was not re-opened |
| Store listing | Product owner confirmed 2026-12-01: the store description is live, names the camera features and marks Quick Scan and Placement beta (draft: `docs/store/listing-0.11.0.md`) |
| Devices | Product owner reported 2026-11-30 that 0.11.0 works on the Galaxy and the Lenovo; submitted to Google review for open testing the same day |
| Pilot tasks | `docs/pilot-session-protocol.md` has the scan tasks; the closed pilot (#127) was closed *not planned* in favour of open testing |

## Waived or still open

- Story 12.18 (settle open action items) and the rest of Story 10.33 (device test matrix) are waived for this release only; neither is closed.
- The known risks in the PRD memlog entry of 2026-11-30 stay open, including #449 (early layer turn).

## Not in this release

The tag predates PRs #471, #472, #474, #475 and #478 (Quick Scan tracking, glare and colour changes). Shipping them needs another Story 10.11 run.
