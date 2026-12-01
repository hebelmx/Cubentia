# Physical-Device Sweep Checklist — Continuous Quick Scan (Story 10.33 Prep)

- **Date:** 2026-11-29
- **Build:** `debug` APK from `main` @ `aa8e271b` (`com.exxerpro.cubentia`)
- **Devices:**
  - **Lenovo TB128XU** — USB serial omitted
  - **Galaxy S24 FE (`SM_S721U1`)** — wireless ADB `adb-<galaxy-serial>-sKYiS4._adb-tls-connect._tcp`
- **Evidence folder:** `docs/evidence/10-33/`
  - Logs: `docs/evidence/10-33/lenovo.log`, `docs/evidence/10-33/s24fe.log`
  - Screenshots: `docs/evidence/10-33/*.png`

> **How to work with the agent during this sweep:**
> Logcat is already capturing in the background for both devices. Whenever you want me to toggle the debug overlay, snap a screenshot, pull recordings, or parse logs, just type a short cue (e.g. *"lenovo overlay on"*, *"snap lenovo portrait on"*, *"done with lenovo"*, *"s24 overlay on"*).

---

## Issue Closure Scope

| Issue | What this sweep verifies | Ready to close after sweep? |
|---|---|---|
| **#406** (Per-stage timings) | `CubentiaScanDiag` logcat (`p50/p90/max` + analysed FPS) + `evaluateQuickScan` parse | **Yes** |
| **#409** (Debug peak/lattice overlay) | Alignment at all 4 rotations + two-pane, no control obstruction, clean when OFF | **Yes** |
| **#414** (Debug 256×256 model-input thumbnail) | Live updates with peaks on stickers, doesn't cover `Rec` / controls, clean when OFF | **Yes** |
| **#415** (Tablet portrait stack + full-frame detector + cue) | Lenovo portrait/landscape & S24 FE layout, time to 6/6, TalkBack *"Move the cube into the frame."* | **Yes** |
| **#392** (Tablet 6-face net too small) | Visual re-judgment on Lenovo portrait & landscape | **Decision point** (close if size looks good, or keep open for a sizing tweak) |
| **#407** (Tracked-cube crop + *"Move closer"* cue) | Live *"Move the cube closer."* check + crop ON vs OFF replay of recorded session | **Yes** (after PC replay) |
| **#391** (10.32 quality findings umbrella) | Full Story 10.33 device/cube/light/calibration/torch matrix | **Stays open** (this sweep feeds baseline evidence) |

> **Note on #407 (crop ON vs OFF):** Tracked-cube cropping is always on in the debug APK (no runtime ADB switch). Tap **Rec** once on each device during this sweep so we can replay the exact same recording on PC with `fullFrameInterval = 15` (crop ON) vs `fullFrameInterval = 1` (crop OFF).

---

## Phase 1 — Lenovo TB128XU (`<lenovo-serial>`) (~8 min)

Open **Cubentia → Solve tab → Quick Scan** in **Portrait**.

### 1.1 Portrait — Debug Overlay OFF (Clean Learner View)
- [x] **#415:** Screen is **stacked** (camera on top, cue/net/actions below); Close and Torch do not overlap.
- [x] **#392:** Visually judge the 6-face net size in portrait: **OK** — Notes: All ok (PO visually confirmed on Lenovo portrait stacked layout)
- [x] **#409 / #414:** Confirm **no** peak dots, lattice lines, or 256×256 thumbnail appear when toggle is OFF.
- [x] Screenshot captured: `docs/evidence/10-33/lenovo-portrait-off.png`

### 1.2 Portrait — Debug Overlay ON + Live Run + Recording
*(Toggle ON while Quick Scan screen is open: `adb -s <lenovo-serial> shell am broadcast -a dev.cubentia.debug.QUICK_SCAN_DEBUG_VIEW --ez on true -p com.exxerpro.cubentia`)*

- [x] **#409:** Live peaks and fitted lattice align with cube stickers and do **not** obstruct controls.
- [x] **#414:** 256×256 model-input thumbnail updates live with peaks on stickers and does **not** cover the `Rec` button / recording controls.
- [x] Screenshot captured: `docs/evidence/10-33/lenovo-portrait-on.png`
- [x] **#407:** Hold cube back at arm's length → **"Move the cube closer."** cue appears, and clears at normal distance.
- [x] **#415:** Move cube mostly outside the viewfinder → **"Move the cube into the frame."** cue appears and off-screen outlines are not drawn.
- [x] **#406 / #415 / #407 / #391:** Tap **Rec** (bottom-left), complete one full Quick Scan to **6/6**, and save the recording.
  - Accepted portrait run (09:46:08): `elapsedMs=70566` (`70.6 s`), `fallbackFaces=0`, `corrections=0`, `fps=14.3`, `analyzerMs=63.3/85.7/976.3`, `detectorMs=53.7/54.4/939.1`, `inferenceMs=31.0/31.2/33.7`, `fitMs=1.0/22.3/139.2`, `sampleMs=4.9/7.0/68.8`, `mapMs=2.0/4.1/11.1`
  - Recording saved: `Y` (`20261130-095909-lenovo-tb128xu`, `outcome=PARTIAL`, stopped at frame cap; `unread` log showed `committed=45`, `aboveDistance` + `reopened` slots)

### 1.3 Portrait — TalkBack Check (~30 sec)
- [x] **#415:** Enable TalkBack on Lenovo, move cube mostly out of frame → TalkBack speaks **"Move the cube into the frame."**
- [x] Turn TalkBack back off.

### 1.4 Landscape + 4-Rotation Check (Overlay ON)
- [x] **#409:** Rotate through all **4 orientations** (`0°`, `90°`, `180°`, `270°`) → peaks & fitted lattice stay aligned with stickers in every rotation and in two-pane landscape.
- [x] **#392:** Visually judge the 6-face net size in landscape two-pane layout: **OK** — Notes: PO confirmed big enough in both portrait and landscape.
- [x] Screenshot captured: `docs/evidence/10-33/lenovo-landscape-on.png`
- [x] **#406 / #415 / #391:** Landscape scan attempted — **PO finding:** Quick Scan barely works right now and cannot reach 6/6 most of the time (matches `unread` logs showing `committed=45`, `aboveDistance` + `reopened` slots).
- [x] Toggle overlay OFF (`--ez on false`) → confirm screen returns cleanly to Learner view, then exit Quick Scan.

---

## Phase 2 — Galaxy S24 FE (`SM_S721U1`) (~5 min)

Open **Cubentia → Solve tab → Quick Scan** in **Portrait**.

### 2.1 Portrait — Debug Overlay OFF
- [x] **#415:** Portrait layout looks normal (stacked, no overlap).
- [x] **#409 / #414:** Confirm **no** overlay or thumbnail when OFF.

### 2.2 Portrait — Debug Overlay ON + Live Run + Recording
*(Toggle ON while Quick Scan screen is open: `adb -s adb-<galaxy-serial>-sKYiS4._adb-tls-connect._tcp shell am broadcast -a dev.cubentia.debug.QUICK_SCAN_DEBUG_VIEW --ez on true -p com.exxerpro.cubentia`)*

- [x] **#409:** Peaks & fitted lattice align with stickers and do **not** obstruct controls.
- [x] **#414:** 256×256 thumbnail updates live with peaks on stickers and does **not** cover `Rec` / recording controls.
- [x] Screenshot captured: `docs/evidence/10-33/s24fe-portrait-on.png`
- [x] **#407:** Hold cube back at arm's length → **"Move the cube closer."** cue appears, and clears at normal distance.
- [x] **#415:** Move cube mostly outside the viewfinder → **"Move the cube into the frame."** cue appears.
- [x] **#406 / #415 / #407 / #391:** Tap **Rec**, complete one full Quick Scan to **6/6**, and save the recording.
  - Recording saved: `Y` (`20261130-101248-sm-s721u1`, `outcome=PARTIAL`, stopped at frame cap; `fps=29.0`, `inferenceMs p50/p90/max = 5.3/7.8/15.3 ms`, `analyzerMs p50/p90/max = 19.4/25.8/58.4 ms`)

### 2.3 Landscape + 4-Rotation Check (Overlay ON)
- [x] **#409 / #415:** Deferred/waived on S24 FE (4-rotation & two-pane alignment already verified on Lenovo TB128XU; pure layout/rotation checks can run on emulators).
- [x] Toggle overlay OFF (`--ez on false`) → confirmed clean, exited Quick Scan, flushed `quickScan timing run` + `quickScan run`.

---

## Phase 3 — Post-Sweep Verification on PC (~3 min)

- [x] **#406:** Parsed timing logs with `evaluateQuickScan` (`Runs missing timings: 0` on both devices):
  - **Lenovo TB128XU (Run 1, ACCEPTED, 684 frames, 14.3 fps):** `detector 53.7/54.4/939.1`, `inference 31.0/31.2/33.7`, `fit 1.0/22.3/139.2`, `sample 4.9/7.0/68.8`, `map 2.0/4.1/11.1`, `analyzer 63.3/85.7/976.3 ms`
  - **Lenovo TB128XU (Run 2, 23,074 frames, 13.6 fps):** `detector 48.3/48.8/51.9`, `inference 31.0/31.3/32.3`, `analyzer 48.7/49.3/52.5 ms`
  - **Galaxy S24 FE (Run 1, 9,900 frames, 29.0 fps):** `detector 13.2/18.7/28.5`, `inference 5.3/7.8/15.3`, `fit 1.0/4.6/45.3`, `sample 2.1/3.2/11.5`, `map 0.9/2.2/13.2`, `analyzer 19.4/25.8/58.4 ms`
- [x] **#407:** Pulled both recorded sessions (`build/quick-scan-sessions/`, gitignored) and compared full-frame reads vs ROI-cropped reads:
  - **Lenovo TB128XU (600 frames):** Full-frame (`n=82`) `meanFaces=1.21`, `>=2 faces=31.7%`, `medPeakScore=0.916`, `infP50=31.2 ms` vs ROI-cropped (`n=518`) `meanFaces=1.45` (+20%), `>=2 faces=46.9%` (+15.2 pp), `medPeakScore=0.952`, `infP50=31.2 ms`.
  - **Galaxy S24 FE (600 frames):** Full-frame (`n=84`) `meanFaces=0.96`, `>=2 faces=1.2%`, `medPeakScore=0.934`, `infP50=5.3 ms` vs ROI-cropped (`n=516`) `meanFaces=1.14` (+19%), `>=2 faces=15.5%` (13×), `medPeakScore=0.928`, `infP50=5.0 ms`.
- [x] **GitHub issue updates:** Closed **#406, #409, #414, #415, #392, #407** as *completed* with evidence comments & ticked boxes; posted baseline findings to **#391** (kept open for Story 10.33).

---

## Quick ADB Reference

```bash
LENOVO=<lenovo-serial>
S24FE="adb-<galaxy-serial>-sKYiS4._adb-tls-connect._tcp"

# Toggle debug overlay (#409 + #414) while Quick Scan screen is open
adb -s "$LENOVO" shell am broadcast -a dev.cubentia.debug.QUICK_SCAN_DEBUG_VIEW --ez on true  -p com.exxerpro.cubentia
adb -s "$LENOVO" shell am broadcast -a dev.cubentia.debug.QUICK_SCAN_DEBUG_VIEW --ez on false -p com.exxerpro.cubentia

adb -s "$S24FE"  shell am broadcast -a dev.cubentia.debug.QUICK_SCAN_DEBUG_VIEW --ez on true  -p com.exxerpro.cubentia
adb -s "$S24FE"  shell am broadcast -a dev.cubentia.debug.QUICK_SCAN_DEBUG_VIEW --ez on false -p com.exxerpro.cubentia

# Screenshots
adb -s "$LENOVO" exec-out screencap -p > docs/evidence/10-33/lenovo-portrait-off.png
adb -s "$LENOVO" exec-out screencap -p > docs/evidence/10-33/lenovo-portrait-on.png
adb -s "$LENOVO" exec-out screencap -p > docs/evidence/10-33/lenovo-landscape-on.png
adb -s "$S24FE"  exec-out screencap -p > docs/evidence/10-33/s24fe-portrait-on.png
adb -s "$S24FE"  exec-out screencap -p > docs/evidence/10-33/s24fe-landscape-on.png
```
