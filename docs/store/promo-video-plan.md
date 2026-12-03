# Cubentia videos: plan (Story 12.5)

A plan for the videos the store listing, the website and the repository README need. **Status 2026-12-02:** a first cut of videos 1, 2 and 3 is recorded from the Galaxy S24 FE and committed in [`video/`](video/) (see the table below); videos 4 and 5 need the product owner. The owner uploaded the voiced cut of video 1 to YouTube on 2026-12-02: <https://www.youtube.com/watch?v=Ik1KcAefNMU> (public, 45 s, with captions). Videos 2 and 3 are not uploaded. The app is Cubentia 0.11.1 (beta).

## What each video is for

| # | Video | Where it is used | Length | Needs |
| --- | --- | --- | --- | --- |
| 1 | **Promo video** (Story 12.5 AC) | Play listing "Promo video" field, website landing page | 30 to 45 s, landscape 16:9 | Screen recordings of the app, text cards, no voice needed |
| 2 | **Short vertical clip** | Social posts, a quick look for a hiring manager | 12 to 15 s, 9:16 | A cut of video 1 |
| 3 | **README animation** | `README.md` header (an animated image under 5 MB) | 6 to 8 s loop | A cut of the Solution Playback scene |
| 4 | **Quick Scan beta demo** | Website, beta announcement | 20 to 30 s | A real cube, a hand, a plain cube without a brand mark; recorded by the product owner |
| 5 | **Developer walkthrough** | Portfolio: how it is built (architecture, tests, CI) | 3 to 5 min | The product owner talks over the repo and a CI run |

## First cut (made 2026-12-02)

| File | What it is |
| --- | --- |
| `video/cubentia-promo-1920x1080.mp4` | Video 1, 42 s, silent, captions burned in: a 3D Lesson, Solution Playback of a solved-in-21-moves cube, Physical mode, the Library with an Algorithm demonstration, and an end card ("Offline. No account. No ads. No analytics. Quick Scan and Placement are in beta."). |
| `video/cubentia-promo-voiced-1920x1080.mp4` | Video 1 with the owner's own voice-over, 44.5 s (made 2026-12-02 after the first cut). The captions are the narrator's exact words and appear as each sentence is spoken. The scenes are retimed to the voice: the Lesson, Solution Playback, the Library, and an end card with the last word "Cubentia". `video/cubentia-promo.srt` has the same words as English subtitles for YouTube. |
| `video/cubentia-vertical-1080x1920.mp4` | Video 2, 12 s vertical cut of the playback scene. |
| `video/readme-playback.gif` | Video 3, 7 s loop, 356 KB, used in the README. |

Changes from the shot list below: the Quick Scan and "enter your colors" scenes are not in the cut (the editor screen is a blank face and Quick Scan needs a real plain cube), so the middle scene shows Solution Playback. The recording scripts are in `tools/store-media/`.

## Rules that apply to every video

- **No brand mark.** Use the plain cube (no logo) when a real cube is filmed, and say "3×3 cube" in captions and titles, never the trademarked cube name (the same reason the app is called Cubentia).
- **No personal details.** No faces, no room with identifiable items, no notifications or account names on screen. On the Lenovo, Android demo mode gives a clean status bar (clock 9:41, full battery); the Galaxy ignores it, so its system bars are cropped out.
- **Honest wording.** Quick Scan and Placement are beta; say so on screen. Say "offline, no account, no ads, no analytics" only as the app's own privacy statement says it.
- **Accessibility.** Captions burned in (no sound is required), readable at phone size, no flashing.
- **Sound.** None, or music with a licence that allows a store listing. Do not use unlicensed music.

## Promo video (video 1): shot list

Landscape 1920×1080, phone footage centred on a dark background with a caption bar. About 40 s.

| Time | Scene | Footage | Caption |
| --- | --- | --- | --- |
| 0 to 4 s | Title | Welcome screen, then the logo card | "Cubentia: learn to solve a 3×3 cube, step by step." |
| 4 to 12 s | Learn | Learn tab, a Lesson with the 3D cube and the move strip | "Seven Stages from a scrambled cube to your first solve." |
| 12 to 24 s | Your own cube | Solve tab, Enter colors, painting a face, Accept, Solution Playback running | "Enter your cube's colors and see exactly how to solve it." |
| 24 to 30 s | Real cube | Playback in physical mode, "I'm following on my cube" | "Follow along with a real cube in your hands." |
| 30 to 34 s | Library | Library of Algorithms | "78 last-layer Algorithms, with demonstrations." |
| 34 to 40 s | Privacy end card | Text card | "Offline. No account. No ads. No analytics. Quick Scan and Placement are beta." |

The Quick Scan scene (the camera reading a cube) is video 4 and is not in the promo until the product owner records it with a plain cube.

## How to record it (repeatable)

1. Install the `benchmark` build (release feature flags, no debug Rec button): `./gradlew :app:assembleBenchmark`, then `adb install -r`.
2. Clear the app (`adb shell pm clear com.exxerpro.cubentia`) so every take starts on the Welcome screen.
3. Drive the screens with a script (the same adb taps used for the screenshots) so each take is identical, and record with `adb shell screenrecord --size 1080x2340 --bit-rate 12000000 /sdcard/take.mp4` (3 minutes at most per file; one file per scene).
4. Pull the files, crop the system bars with ffmpeg, build the 16:9 canvas, add captions with the `drawtext` filter, and export H.264 MP4, 30 fps.
5. Cut videos 2 and 3 from the finished file: the vertical clip by cropping the phone area, the README animation with a palette-based GIF or an animated WebP kept under 5 MB.
6. Check the result frame by frame for notifications, names and brand marks before anything is uploaded.

## Publishing

- **Play:** the Promo video field takes a YouTube link, not a file. Upload to a YouTube channel, set it public or unlisted, with ads and monetisation off and not age-restricted, then paste the link in the Main store listing.
- **Website:** the landing page uses a muted looping clip (video 3) and the screenshots; the site repository is `hebelmx/cubentia-site`.
- **Repository:** the README animation and screenshots live in `docs/store/` and are referenced from `README.md`.

## Decisions for the product owner

1. ~~Which YouTube channel hosts the promo video?~~ Answered 2026-12-02: the product owner's own channel; the owner uploaded it.
2. Do you want videos 4 and 5 (they need you in front of the camera or talking)?
3. Music or silence for the promo video?
