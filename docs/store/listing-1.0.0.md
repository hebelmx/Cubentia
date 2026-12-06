# Store listing draft: Cubentia 1.0.0

Draft for the Play Console **Main store listing** and the **Production** release of 1.0.0 (the tag is not pushed yet; the next versionCode is expected to be 6, see [the tag checklist](../release.md#v100-tag-checklist)). Written 2026-12-06 from [`listing-0.11.1.md`](listing-0.11.1.md) and [`listing-next-recognize-case.md`](listing-next-recognize-case.md), against `main` at `c307abc0`. Nothing here is submitted: the product owner (PO) pastes the text and answers the Console forms. Items marked **PO** need a decision or a confirmation that the repository cannot give.

The wording says "3×3 cube" and never the trademarked cube name ([trademark scan](trademark-scan-2026-12-02.md)). Limits: app name 30 characters, short description 80, full description 4,000, release notes 500. Counts below are Unicode characters, measured on this text on 2026-12-06; Console counts its own way, so check each field there.

The text describes only what ships on `main` today. Pending pull requests #570 and #571 (scan-loss and layout leftovers) change no feature named here; if either changes a visible feature, update the text. Re-check it against the tag you push.

## Fields

| Field | Value |
| --- | --- |
| App name | `Cubentia` (8 of 30) |
| Short description | see below (80 of 80) |
| Full description | see below (1932 of 4,000) |
| Release notes (what's new) | see below (169 of 500) |
| Category | **PO:** `Education` per the 0.11.1 draft and [first-publish section 3](../play-first-publish.md#3-fill-in-the-main-store-listing); the [12.5 record](../evidence/12-5/README.md) says the app category submitted on 2026-11-14 was "Tools". Check Console and choose one |
| Website | <https://hebelmx.github.io/cubentia-site/> |
| Privacy policy | <https://hebelmx.github.io/cubentia-site/privacy/> (registered in Story 13.6) |
| Contact email | *(the PO's public support address; the site's support page lists the contact)* |
| Promo video | <https://www.youtube.com/watch?v=Ik1KcAefNMU> (the voiced cut of 2026-12-02; see the graphics checklist below) |
| App icon (512×512 PNG) | `assets/AppIconStore.png` (512×512, checked) |
| Feature graphic (1024×500) | `assets/FeatureGraphic.png` is **1023×500**: resize to 1024 wide before upload, or Console may refuse it |
| Phone screenshots | `docs/store/screenshots/phone/01` to `07` (1080×2140, 7 of 8 allowed) |
| 7-inch and 10-inch tablet screenshots | `docs/store/screenshots/tablet/01` to `07` (1200×1900) |

## Short description

---

Learn to solve a 3×3 cube step by step. Scan your cube with the camera. Offline.

---

## Full description

---

Cubentia is an offline tutor that teaches a beginner to solve a 3×3 cube, one step at a time.

Practice on a virtual cube on screen, or follow along with a real cube in hand. Seven Stages take you from a scrambled cube to your first solve, with hints when you get stuck and a way back when a turn goes wrong. After the Course, learn a faster last layer with 2-look algorithms and browse a Library of 78 last-layer algorithms with demonstrations.

Put your own cube into the app:

• Scan my cube: point the camera at each side of your cube in turn, check the colors, and Cubentia shows you how to solve it from there.
• Quick Scan (beta): turn your cube in front of the camera and the sides fill in as it reads them. It may misread colors in poor light, and it may not finish; you can switch to scanning face by face at any time.
• Placement (beta): scan your cube to find which Stage of the Course to start from, or choose a Stage yourself.
• Quick Check: while you follow a lesson or a solution on your real cube, point the camera at the sides you turned to check that your cube matches the app.
• Recognize case: with the first two layers solved, scan your cube from the Library and Cubentia finds its last-layer case, or the few it could be, and opens the algorithm.
• Enter colors by hand: always available, with or without the camera.

Watch the solution play back in 3D or on a flat net, move by move, at the speed you choose.

Made for everyone: color-blind letters and patterns on every sticker, a button for every gesture, large text, and a screen-reader description of the cube.

Your privacy:

• Cubentia reads your cube's colors on your device. Camera images are never saved or sent.
• The camera is the only permission it asks for, and only when you choose to scan. If you say no, everything except scanning still works.
• No account, no ads, no analytics and no internet connection. Your progress stays on your device.

---

## Release notes (production, 1.0.0)

---

New: Recognize case in the Library. Scan your cube to find its last-layer case, or enter the colors by hand. Fixes and improvements to scanning, large text and TalkBack.

---

## What the text claims and where it is true

Every claim below is a statement about the build; none is an accuracy or speed claim.

| Claim | Basis in the repository |
| --- | --- |
| Offline tutor, seven Stages, hints, a way back after a wrong turn | `docs/ARCHITECTURE.md` and the content; the Course facts must still be confirmed in the build (see checks) |
| 2-look algorithms and a Library of 78 last-layer algorithms with demonstrations | Stories 9.1 to 9.8 (done); the 0.11.1 draft already said 78 |
| Scan my cube, Quick Check, Enter colors by hand | `CAMERA_SCAN` GA, Manual Cube Editor; release levels in `FeatureFlagLevels.kt` |
| Quick Scan (beta), Placement (beta) | `QUICK_SCAN` and `PLACEMENT` BETA in release; the in-app BETA label shows on the Solve tab |
| Recognize case, no beta label | `CASE_RECOGNITION` GA in release (Story 10.11 run 2, PO decision 2026-12-04, "build it, but no beta label"). Wording is limited to what the app does: it needs the first two layers solved (`msg.recognize.not-at-ll`), it may name one case or say it could be one of several (`msg.recognize.several`), and it offers *Scan another angle* when it cannot match. **PO:** it was verified on a device only for one OLL case on the Lenovo, debug build ([11.4 evidence](../evidence/11-4/README.md)); no PLL case and no release-build run. Keep the bullet only if you accept that, or remove it until the device check |
| Playback in 3D or on a flat net, speed you choose | Story 12.14, Epic 15 (done) |
| Color-blind letters, a button for every gesture, large text, screen-reader description | Stories 12.1, 5.5; the 2026-11-13 TalkBack and Switch Access report; no per-flow accessibility table yet ([gates](../release-gates-v1.0.md)). **PO:** accept this wording or soften it |
| Camera images never saved or sent; camera the only permission, asked only on scanning; works without the camera permission | `docs/privacy-facts.json` (`runtimePermissions`: `CAMERA`, `cameraFramesLeaveDevice: false`), `checkReleaseMergedManifest`, the in-app rationale; camera hardware is optional in the manifest (`required="false"`), so devices without a camera can install |
| No account, no ads, no analytics, no internet connection; progress stays on the device | `docs/privacy-facts.json`: `account`, `ads`, `analytics`, `crashReporting`, `dataLeavesDevice` all false, `internetPermission` false, `storage` `app-private` |

Not claimed anywhere: that Quick Scan or Recognize case always finishes or is accurate, a solve time, a "no crash" statement, a Samsung- or Lenovo-specific behaviour, or that the app was tested with beginners (the pilot has not run, gate 4).

## Data safety and privacy answers

The answers must match `docs/privacy-facts.json` (schema 2). It is unchanged since 0.11.0, so the 1.0.0 answers equal the 0.11.x ones; the PO confirmed the saved form on 2026-11-30 without re-opening it ([10.11 evidence](../evidence/10-11/README.md)). **PO: re-open the form in Console for 1.0.0 and confirm each line.**

| Console question | Answer | Basis |
| --- | --- | --- |
| Does the app collect or share any of the required user data types? | **No** | `dataLeavesDevice: false`, `account: false`, `analytics: false`, `crashReporting: false`, no `INTERNET` permission (`internetPermission: false`), no denylisted SDK |
| Camera | Not collected: frames are read on the device and never stored, logged or sent | `cameraFramesLeaveDevice: false`; the camera is declared as the only runtime permission, asked only when the Learner chooses to scan |
| Data encrypted in transit / deletion request | Not applicable, because no data is collected or transmitted. **PO:** Console may still show these questions; answer as Console requires | The app has no network permission. Progress is app-private, backup is off (`backupAllowed: false`), and *Reset progress* in Settings clears it on the device |
| Privacy policy URL | <https://hebelmx.github.io/cubentia-site/privacy/> | Story 13.6; the site's check compares the page with the facts at `APP_REF` |
| Ads | No | `ads: false` |
| Advertising ID | Not used | No ads or analytics SDK |
| Target audience | **PO confirmed 2026-12-02: every age group, including 5 and under** ([12.5 evidence](../evidence/12-5/README.md)). The Google Play Families policy applies | The full dependency tree has not been audited for child-directed apps and this is not legal advice; re-check before adding any library, ads or data collection. The text above makes no appeal beyond a puzzle tutor |
| Content rating, app access, government, financial, health, news | As in [first-publish section 2](../play-first-publish.md#2-complete-app-content): no content issues, all functionality available without special access, not applicable | Submitted 2026-11-14 ([12.5 evidence](../evidence/12-5/README.md)) |

The public privacy page must state the camera sentences and match the facts: `APP_REF` must name a ref whose facts declare `CAMERA` (it is `v0.11.0` or later today; set it to `v1.0.0` after the release run, per [the tag checklist](../release.md#v100-tag-checklist)). **PO: open the page once and confirm its wording still covers Recognize case** ("check the site privacy page wording", action item `story-11.4-device-check-and-release-steps`).

## Screenshot and graphic checklist

| Asset | State | Notes |
| --- | --- | --- |
| App icon 512×512 | Exists, correct size | `assets/AppIconStore.png` |
| Feature graphic 1024×500 | Exists, **1023×500** | Resize to 1024×500; **PO** to regenerate if the source is not at hand |
| Phone screenshots (2 to 8) | 7 exist, 1080×2140 | Taken 2026-12-02 on the 0.11.x app: Learn, Lesson, Solve, Solution Playback, playback running, Library, Progress. Side ratio 1.98, inside Play's limit of 2:1 |
| 7-inch and 10-inch tablet screenshots | 7 exist, 1200×1900 | The same seven screens. Same dates |
| **Recognize case** screenshot | **Missing** | Needs a real, plain cube without a logo, filmed by the PO, and a device build with the feature; the Library screen in the set (`06-library`) predates the *Recognize case* button |
| **Scan** screenshot (Guided Scan, Quick Scan reading a cube, Placement) | **Missing** | Same need as above. The Solve screenshot (`03-solve`) shows the *Scan my cube* and *Quick Scan* BETA buttons but its layout predates the 2026-12-05 layout fixes (#567 merged; #571 pending) |
| Whether the seven screenshots still match the 1.0.0 app | **PO decision** | Retake after #571 settles, or keep the 2026-12-02 set. They show the app's own screens only, with no brand mark |
| Promo video | Exists, link on file | The voiced 44.5 s cut ([plan](promo-video-plan.md)) was made for 0.11.1: it shows a Lesson, Solution Playback, the Library and an end card that says Quick Scan and Placement are in beta, and it has no Recognize case or scan scene. Videos 4 and 5 of the plan do not exist. **PO:** keep the link as is, or leave the field empty |
| Translated listings | **Stale** | `assets/store-listing-translations.md` (es-419) predates the camera features and is a draft for native review. **PO:** publish en-US only for 1.0.0, or update and review the Spanish first |

## Console forms and decisions for the PO

1. **Category:** Education or Tools (see Fields).
2. **Recognize case bullet and screenshot:** accept the single-device debug evidence, or wait for the release-build device check.
3. **Screenshots and feature graphic:** resize the graphic, decide whether to retake the screenshots, add scan and Recognize case images if you want them.
4. **Data safety, target audience, content rating:** re-confirm in Console against the table above.
5. **Production release:** the Play Console path and any staged rollout are not documented in the repository; decide in Console ([tag checklist](../release.md#v100-tag-checklist)).
6. **Rights:** the PO is the rights owner of the Cubentia name, the listing text and the graphics. The screenshots and video show only the app's own screens and a plain cube.

## Before publishing: checks

- The Course facts match the build: seven Stages, the 2-look last layer, 78 last-layer algorithms.
- The release notes describe only what changed since 0.11.1: Recognize case, and fixes to scanning, large text and TalkBack. They do not promise that scanning always finishes.
- Quick Scan and Placement stay marked beta; Recognize case carries no beta label, as in the app.
- *Enter colors instead* in each scan, and a denied camera permission, open the Manual Cube Editor (confirmed in code and Robolectric tests; not recorded on a release build).
- Check every field against the limits in Console.
