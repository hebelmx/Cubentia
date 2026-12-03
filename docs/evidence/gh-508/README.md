# GH #508: approved product decisions that need code

Date: 2026-12-03. Branch `fix/issue-508-po-decisions`, baseline `d794ff77`.

Screens come from a headless emulator (`GalaxyS24FE_API35`, `emulator-5582`), halved in size. A temporary
instrumented test (not committed) drove `AppShell` with an in-memory session, a fake Solver and injected Quick Check
and scan results, once on the baseline sources (`before-*`) and once on the branch (`after-*`). No camera and no
physical device was used.

## Decisions and proof

| Decision (`sprint-status.yaml` key) | Change | Proof |
|---|---|---|
| `epic-10-deferred-10.29-unknown-after-mismatch-actions` | An Unknown Quick Check after a mismatch hides adopt and re-solve | `QuickCheckSessionTest`; `SolutionPlaybackTest`, `PhysicalLessonScreenTest`, `AppShellSolveTest.anUnknownCheckDropsAReSolveInFlightAndItsProgressLine`; `before-`/`after-unknown-after-mismatch-{light,dark}.png` |
| `epic-15-retro-item-212` | A style change on the physical cube keeps the Quick Check result | `QuickCheckSessionTest`; `AppShellSolveTest.aStyleChangeOnTheRealCubeKeepsTheVerifiedQuickCheckCardOverTheNewMoves`; `after-style-1-verified.png`, `before-`/`after-style-2-after-beginner.png` |
| `issue-252-deferred-stage1-already-reached-copy` | No code change: the app already said "already reached" | Four first-Stage and *First cross* tests in `AppShellEntryLevelTest` (no visible change) |
| `issue-261-deferred-secondary-button-hairline-3to1` | Every outlined button is `SecondaryButton`, with an `ink-secondary` border | `ThemeTokensTest` (3:1 on every surface; no raw `OutlinedButton`), `ScanReviewScreenTest`; `before-`/`after-mismatch-{light,dark}.png` |
| `issue-321-deferred-partial-scan-note-over-empty-net` | A fallback with no read non-center sticker opens the blank Editor | `SolveFlowViewModelTest.aFallbackThatReadNoStickerOpensTheBlankEditor`, `SolveFromScanRouteTest`; `before-`/`after-nothing-read-light.png` |
| `epic-15-deferred-15.3-method-result-discard-unrecorded` | A stale method solve is recorded by `MethodSolveDiscarded` | `StaleEffectTest`, `TransitionsTableTest`, `SolutionStyleViewModelTest`, `AppShellSolveTest.aStaleStyleBuildIsRecordedInTheSession` (nothing visible) |

## What the screens show

- `unknown-after-mismatch`: before, *Use my cube as it is now* stays under "I can't tell what changed."; after, it
  is gone and the disabled *Undo* keeps the faint `hairline`.
- `style-2-after-beginner`: before, choosing *Beginner* drops the Verified card; after, the card stays over the new
  Moves.
- `mismatch`: the enabled secondary button's border, before (`hairline`) and after (`ink-secondary`).
- `nothing-read`: before, "Your scan is here" over a net with nothing read; after, the blank Editor with "No scan
  this time." (the same blank Editor a denied camera permission opens).
