# Story 12.5 progress record

Story 12.5 (store listing and public portfolio repo) is **in progress**. Much of its work was done ahead of the story, outside the usual story flow. This page records what exists and what is still open. Last updated 2026-12-02.

## Done ahead of the story

| AC part | What was done | Evidence |
|---|---|---|
| OQ-1 trademark search | The PO ran two phonetic searches in the IMPI trademark database (Mexico) on 2026-11-08 at 17:07, before choosing the name Cubentia. They returned 36 and 42 records, and neither has an exact or registered CUBENTIA. The nearest mark is CUENTIA, a pending mixed mark in class 42 (IT services). Other nearby marks are CUBEBID and CUBONIC, also class 42. No mark in class 9 (software) or class 41 (education) sounds like CUBENTIA. | The PO keeps the two result PDFs. They are not in this repo because they list third-party applicants. |
| Final name | Cubentia, chosen on 2026-11-08 after that search, with no "Rubik's" mark in the name. | Story 12.6 rebrand, `sprint-change-proposal-2026-11-08-cubentia-and-pre-pilot.md` |
| Store assets | Store icon, feature graphic, phone and 7- and 10-inch tablet screenshots, and the listing text with an es-419 draft. They were made for the internal-testing upload. | `assets/`, PR #138 (`9db1b38`) |
| Privacy-policy URL and website | <https://hebelmx.github.io/cubentia-site/privacy/> was registered in Play Console on 2026-11-14 (Story 13.6). The website is <https://hebelmx.github.io/cubentia-site/>. | Epic 13, `docs/play-first-publish.md` § 2 |
| Public repo | The GitHub repository is public. | GitHub repository settings |
| Play Console app content | Submitted with the closed-testing (Alpha) release on 2026-11-14: content-rating questionnaire, target audience, ads declaration, Data safety, health apps declaration, app category (Tools), and en-US and es-419 store listings named Cubentia. | Play Console publishing overview (PO screenshot) |
| Trademark scan of the repository and listing | Done 2026-12-02; the code identifiers and fixture folders that used the trademarked word were renamed. | [`trademark-scan-2026-12-02.md`](../../store/trademark-scan-2026-12-02.md), PRs #513 to #515 |
| App launcher icon | Cubentia adaptive launcher icon and the 512 px store icon, 2026-11-20. | `app/src/main/res/mipmap-*`, `assets/AppIconStore.png` (commits `a2618365`, `2eb4f719`) |
| Listing text and screenshots for 0.11.1 | Draft listing text, 7 phone and 7 tablet screenshots. | [`listing-0.11.1.md`](../../store/listing-0.11.1.md), `docs/store/screenshots/` |
| Promo video | Recorded from the app, voiced by the product owner and uploaded to YouTube on 2026-12-02: <https://www.youtube.com/watch?v=Ik1KcAefNMU>. | [`promo-video-plan.md`](../../store/promo-video-plan.md), PRs #516 and #517 |
| README for reviewers | Screenshots, animation, architecture link, CI and coverage badges, GPLv3 licence. | `README.md`, PRs #511 and #512 |
| Repository rename | The GitHub repository is `hebelmx/Cubentia`; the site's `APP_REPO` variable and source links were updated. | PR #510, cubentia-site PR #12 |
| Screenshots and video on the website | Merged and deployed 2026-12-02; the live page serves them. | cubentia-site PR #13 |
| Local working folder rename | The local folder was renamed to `Cubentia` on 2026-12-02. | Product owner |
| Target audience | The product owner confirmed on 2026-12-02 that Play Console declares every age group: 5 and under, 6-8, 9-12, 13-15, 16-17, 18 and over. The promo video is marked Made for Kids on YouTube. | Product owner (Play Console, App content) |


The trademark search is a quick first-pass search in one registry. It is not a legal opinion.

## Decision: keep every age group (2026-12-02)

The product owner keeps all age groups, including 5 and under: children start solving cubes and reading from about 4 years old, and the owner does not want the app used by young children without declaring it. A recommendation to untick "5 and under" (the lessons rely on reading and move notation) was considered and not taken.

The Google Play Families policy therefore applies. A first check against the app's privacy facts found no ads, analytics, account, internet permission or location or phone permissions, and the privacy policy has a "Learners of any age" section. The full dependency tree has not been audited for use in child-directed apps, and this is not a legal opinion. Recheck before adding any library, ads or data collection.

No child has been observed using the app. The test is tracked in #520, with no date.

## Still open

- **Play Console main store listing.** Check the 0.11.1 text, screenshots, feature graphic and promo video link against [`listing-0.11.1.md`](../../store/listing-0.11.1.md). The video link was sent for review on 2026-12-02 as the product owner reported; approval and the other fields are not confirmed.
- **Beginner pilot (gate 4).** Still expected before production, with adult testers only (no children). Product owner, 2026-12-02: the release goes ahead with whatever testers are recruited, even if fewer than the about eight in the protocol. Recruiting is hard, so no date. The other parts of gate 4 still apply: record completion, hints and confusion, and fix every severity-1 and severity-2 issue.
- **Promotion from closed testing to production** with a `v1.0.0` tag, after every gate passes (Story 12.4). The open gate items are in `sprint-status.yaml`: `epic-12-deferred-12.3-play-vitals-review`, `epic-12-deferred-12.4-green-release-device-run`, `epic-12-deferred-12.4-pilot-sm-baselines`, `scp-2026-11-24-release-gates-on-camera-build`, `scp-2026-11-24-redo-12-3-po-items-camera-build` and `retire-v1-1-camera-flow-passes`.
- Optional: videos 4 and 5 in the video plan.
