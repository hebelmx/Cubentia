# Store listing draft: Cubentia 0.11.1 (beta)

Draft for the Play Console **Main store listing** and the **Open testing** release for 0.11.1 (version code 5). It builds on [`listing-0.11.0.md`](listing-0.11.0.md). Written 2026-12-02 for Story 12.5. Nothing here is submitted: the product owner pastes the text and answers the Console forms.

The wording says "3×3 cube" and never the trademarked cube name ([trademark scan](trademark-scan-2026-12-02.md)). Limits: app name 30 characters, short description 80, full description 4,000, release notes 500.

## Fields

| Field | Value |
| --- | --- |
| App name | `Cubentia` (8 of 30) |
| Short description | see below (80 of 80) |
| Full description | see below (1759 of 4,000) |
| Release notes (what's new) | see below (132 of 500) |
| Category | Education |
| Website | <https://hebelmx.github.io/cubentia-site/> |
| Privacy policy | <https://hebelmx.github.io/cubentia-site/privacy/> (registered in Story 13.6) |
| Contact email | *(the product owner's public support address; the site's support page lists the contact)* |
| Promo video | <https://www.youtube.com/watch?v=Ik1KcAefNMU> (the voiced cut, uploaded 2026-12-02, [plan](promo-video-plan.md)) |
| App icon (512×512 PNG) | `assets/AppIconStore.png` |
| Feature graphic (1024×500) | `assets/FeatureGraphic.png` (the file is 1023×500: resize to 1024 wide if Console refuses it) |
| Phone screenshots | `screenshots/phone/01` to `07` (1080×2140, 7 of the 8 allowed) |
| 7-inch and 10-inch tablet screenshots | `screenshots/tablet/01` to `07` (1200×1900) |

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
• Enter colors by hand: always available, with or without the camera.

Watch the solution play back in 3D or on a flat net, move by move, at the speed you choose.

Made for everyone: color-blind letters and patterns on every sticker, a button for every gesture, large text, and a screen-reader description of the cube.

Your privacy:

• Cubentia reads your cube's colors on your device. Camera images are never saved or sent.
• The camera is the only permission it asks for, and only when you choose to scan. If you say no, everything except scanning still works.
• No account, no ads, no analytics and no internet connection. Your progress stays on your device.

---

## Release notes (open testing, 0.11.1)

---

Quick Scan (beta) now adjusts the camera's exposure to your cube, which helps in dim and bright light. Small fixes and improvements.

---

## Screenshot order and what each shows

1. Learn: the Course and its Stages.
2. Lesson: the 3D cube, the move buttons and the step text.
3. Solve: a scrambled virtual cube and the ways to put in your own cube (Quick Scan marked beta).
4. Solution Playback: the 3D cube, the move strip and the speed controls.
5. Playback running: the same screen mid-solution.
6. Library: the last-layer Algorithms.
7. Progress: the seven Stages and your mastery.

A Quick Scan screenshot (the camera reading a cube) is not included: it needs a plain cube without a logo, filmed by the product owner.

## Console forms that need the product owner

- **Content rating questionnaire:** an educational app with no violence, user-generated content, purchases, ads, location or sharing. Answer each question yourself in Console; I cannot answer it for you.
- **Target audience and content:** decide the age groups. A cube tutor appeals to children; selecting a group under 13 brings the Families policy and extra requirements. Choose deliberately.
- **Data safety:** already confirmed as "no data collected or shared" (Story 12.3), tied to the privacy URL. Re-confirm that the camera permission is covered, because 0.11.x declares `CAMERA`.
- **App access, ads, news, health, financial features:** all "no" or "not applicable", as the app has none.
- **Rights:** the product owner is the rights owner of the Cubentia name and the listing text and graphics. The screenshots and video show only the app's own screens and a plain cube.

## Before publishing: checks

- The Course facts match the build: seven Stages, the 2-look last layer, 78 last-layer Algorithms. (From `docs/ARCHITECTURE.md` and the content; confirm in the build.)
- The release notes describe only what changed: the exposure change (PR #485) and small fixes. They do not promise that Quick Scan always finishes.
- Quick Scan and Placement stay marked beta everywhere, as in the app.
- The translated listings in `assets/store-listing-translations.md` predate the camera features and must be updated before they are published.
- Check every field against the limits in Console, which counts characters its own way.
