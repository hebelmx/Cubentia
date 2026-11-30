# Store listing draft: Cubentia 0.11.0

Draft for the Play Console **Main store listing** when the PO promotes 0.11.0 to open testing ([first-publish section 6](../play-first-publish.md#6-promote-0110-to-open-testing)). Story 10.11 run 1. The rule (Story 10.11): name each camera feature raised in the release, and mark only the BETA ones "(beta)". 0.11.0 raises the Guided Scan to GA (with Quick Check, which follows it) and Quick Scan and Placement to BETA; Case recognition stays off and is not mentioned.

Paste the text between the rules. Limits: short description 80 characters, full description 4,000.

## Short description

---

Learn to solve a 3×3 cube step by step. Scan your cube with the camera. Offline.

---

(80 characters, the limit)

## Full description

---

Cubentia is an offline tutor that teaches a beginner to solve a 3×3 cube, one step at a time.

Practice on a virtual cube on screen, or follow along with a real cube in hand. Seven Stages take you from a scrambled cube to your first solve, with hints when you get stuck and a way back when a turn goes wrong. After the Course, learn a faster last layer with 2-look algorithms.

Put your own cube into the app:

• Scan my cube: point the camera at each side of your cube in turn, check the colors, and Cubentia shows you how to solve it from there.
• Quick Scan (beta): turn your cube in front of the camera and the sides fill in as it reads them. It may misread colors in poor light, and it may not finish; you can switch to scanning face by face at any time.
• Placement (beta): scan your cube to find which Stage of the Course to start from, or choose a Stage yourself.
• Quick Check: while you follow a lesson or a solution on your real cube, point the camera at the sides you turned to check that your cube matches the app.
• Enter colors by hand: always available, with or without the camera.

Your privacy:

• Cubentia reads your cube's colors on your device. Camera images are never saved or sent.
• The camera is the only permission it asks for, and only when you choose to scan. If you say no, everything except scanning still works.
• No account, no ads, no analytics and no internet connection. Your progress stays on your device.

---

## Notes for the PO

- The camera sentences paraphrase the in-app rationale and the privacy page ("Cubentia uses the camera to read your cube's colors. It reads them on this device. Nothing is saved or sent."); they are not word for word. Keep their meaning the same if either changes.
- Quick Check is not a separate flag: it ships with Guided Scan (`CAMERA_SCAN`, GA), so it carries no "(beta)".
- Before publishing, check the Course facts against the build (seven Stages, the 2-look last layer) and the 4,000-character limit in Console.
- If a later 10.11-n run moves a feature to GA or back to OFF, update this listing in the same release.
