# Trademark scan: "Rubik's" and "Rubik" in the repository (Story 12.5, OQ-1)

Run 2026-12-02 on `main` (`25003d1b`). The question (Story 12.5 AC1): the final app name and icon contain no "Rubik's" mark, and the codename is replaced in the listing. The product owner is the rights owner of the Cubentia name. This is a scan of what is in the repository, not legal advice; a trademark search at the relevant registries is still the owner's step.

## Bottom line

- **What a learner or a store visitor sees is clean.** The app name, the launcher icon, the in-app text, the website and the draft store listing contain no "Rubik". Two guards enforce it: `ShippedContentTest` (the shipped lesson and library text) and the site's `check_site.py` (no "Rubik" in any page, in either direction).
- **What remains is internal or historical**, and a few items are public-facing in the repository: the code identifiers, the fixture folder names, some public documents, and photos and videos that show a cube with the Rubik's logo.

## What was checked

| Area | Result |
| --- | --- |
| App name (`app_name`), application id | "Cubentia", `com.exxerpro.cubentia`. Clean. |
| Launcher icon (all densities) | An abstract stack of three tilted squares in red, green and blue with small yellow and white bars. No 3×3 grid, no logo, nothing that resembles the Rubik's mark. Clean. |
| In-app strings and shipped content | No "Rubik" in `app/src/main/res` or shipped content. A test fails the build if "Rubik's" appears in lesson or library text. Clean. |
| Draft store listing (`docs/store/listing-0.11.0.md`, `listing-0.11.1.md`) | Clean. Says "3×3 cube". |
| Website (`hebelmx/cubentia-site`) | Clean. The only mentions are the checker that bans the word. |
| README | Clean. One line says the planning documents keep the codename "RubikXplorer" as a historical record. |

## What is left, and what I suggest

| # | Finding | Size | Suggestion |
| --- | --- | --- | --- |
| 1 | **Code identifiers** with "Rubik": `RubikTheme` (215 uses), `RubikDatabase` (72), `RubikTokens`, `RubikShapes`, `RubikTypography`, `RubikExtraTextStyles`, `LocalRubik…`. 93 Kotlin files. Not visible to a learner. | Medium | Rename to `Cubentia…` in one mechanical PR. `RubikDatabase` also moves its Room schema folder (`app/schemas/dev.cubentia.app.data.RubikDatabase/`, 11 files), so it needs the Room migration tests run. Do it as a follow-up, not before the release. |
| 2 | **Fixture folders** `Fixtures/RubikStickered_*` (8 folders, 67 photos of a branded cube) and `Fixtures/README.md` ("Stickered Rubik cube"). Only the README refers to them, no code does. | Small | Rename to `StickeredCube_*` and reword the README. |
| 3 | **Photos and video of the branded cube** in public evidence: `docs/evidence/10-20/shots/03-…stka-bar-warm.png`, `05-…stka-bar-cool.png`, `docs/evidence/session-c/shots/…stka_black_wrong.png`, `…stka_cool_solution.png`, `…stka_cool_after.png`, `docs/evidence/quick-scan-2026-12-videos/continuous-scan-raw/stka_high-cool.mp4`, `docs/evidence/10-33/lenovo-landscape-on.png`, and the labelled fixtures `Fixtures/corner/*stka*` and `Fixtures/live/*stka*` (118 image and video files in total carry `stka` in their path). The logo is visible on the centre sticker. | Medium | Decide: keep them as test evidence (the logo is the point of the "logo centre" test), or take the few evidence screenshots and the clip out of the public repository. Fixtures stay if tests need them. The store listing and promo video must not show this cube (the video plan already says use the plain cube). |
| 4 | **Public documents** that say "Rubik's Cube": `docs/mvp-draft-product-and-architecture.md` (the title), `docs/spikes/*`, `docs/handoff-quick-scan-wrapup-2026-12-01.md`, `docs/BMAD.md`, and docstrings in `tools/*.py`. | Small | Reword to "3×3 cube" in one docs PR. |
| 5 | **Planning folders and records** (`_bmad-output`, `.memlog.md`, `prd-RubikXplorer-…`) and the skill folder `.agents/skills/rubikxplorer-copilot-orchestrate`. | Large | Leave. `AGENTS.md` says never to rename the historical records. |
| 6 | **Git history** still contains the old repository name and the earlier files. | n/a | Cannot be removed without rewriting history; GitHub redirects the old name. Not recommended. |
| 7 | **Two `.odg` algorithm sketches** (`docs/oll-algorithms.odg`, `docs/pll-algorithms.odg`). | Done | Deleted in this PR. They were read-only references for Case numbering; nothing reads them. They remain in git history. |

## Decisions for the product owner

1. Item 3: keep the branded-cube evidence in the public repository, or remove the few screenshots and the clip?
2. Items 2 and 4: may I do the fixture rename and the document wording in one small PR?
3. Item 1: do the identifier rename after the production release, as a separate PR?

## Decisions (product owner, 2026-12-02)

1. **Branded-cube photos and the clip stay** in the repository as test evidence (fair use: a plain description of the hardware the recognition was tested on, not a marketing use). The store listing and the promo video still show only the app's screens and a plain cube.
2. **Fixture folders and public documents:** done in the PR that carries this note. `Fixtures/RubikStickered_*` is now `Fixtures/StickeredCube_*` (the data files that name the folders, `tools/sticker-model/*` and the labelled photo results, are updated with it), and the public documents and tool docstrings say "3×3 cube" or "brand logo" instead of the trademarked name.
3. **Code identifiers:** approved. They are renamed in a separate PR (`RubikTheme` to `CubentiaTheme`, `RubikDatabase` to `CubentiaDatabase`, and the rest), with the Room schema folder moved and the migration tests run.
4. **Left as they are:** the planning folders and historical records (`AGENTS.md` forbids renaming them), the git history, and the old-name mentions in `docs/evidence`.
