# GitHub #507: one TalkBack sentence order for set and unset stickers

Date: 2026-12-03. Build: benchmark variant of branch `fix/issue-507-talkback-sticker-wording` (base
`86d816da` plus this change). Device: headless emulator `GalaxyS24FE_API36` (1080x2340, 450 dpi, Android 16),
TalkBack 16.0.0.738667889. No physical device was used, and this is not Samsung TalkBack. The emulator ran on
port 5580 and was shut down afterwards. The product code captured is that of commit `b8b1e95b`; only tests and
documents changed after it.

Baseline before the change: [`../gh-507/speech/321-face-naming.txt`](../gh-507/speech/321-face-naming.txt).

Path: Solve, *Scan my cube*, *Capture* once (virtual camera scene, no sticker read), *Enter colors instead*.
Touches went through the emulator console (`adb emu event mouse`) because `adb shell input tap` bypasses
touch exploration. TalkBack's log level was raised to verbose for the capture and restored afterwards.

| Point | Result | Speech step |
|---|---|---|
| Unset sticker reads "Not set sticker, {face} face, position {n}" | shown: up 1, 3 and 7; right 3 | 1, 2, 7, 10 |
| "Question mark" is not spoken | shown: no such utterance in the capture | all |
| "Selected:" line follows the same sentence | shown, on focus and as the live region after painting | 3, 5 |
| Painted sticker reads "{Colour} sticker, {face} face, position {n}" | shown: "Red sticker, up face, position 1" | 6 |

Scan review's blank sticker was not captured with TalkBack; its silent "?" and unchanged description and
"Color needed" state are covered by `ScanReviewScreenTest`.

## Found, not changed: colour-letter glyphs are spoken

With *Color-blind glyphs* on, the painted sticker reads "Red sticker, up face, position 1", then "capital R.
Button", and focusing the fixed up centre spoke only "capital W" (steps 11 and 13). The unset sticker is
unaffected (step 12). This change does not touch set stickers. There is no glyphs-off capture of the centre
sticker to serve as a control.

Artefacts: `speech/unset-and-painted.txt`, `speech/glyphs-on.txt`, `screens/unset.png`,
`screens/painted-focused.png`, `screens/glyphs-on.png`.
