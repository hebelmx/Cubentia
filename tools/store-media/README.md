# Store media tools

Scripts that recorded the screenshots and the promo video in `docs/store/` from a real device, so the media can be remade after any UI change (plan: [`docs/store/promo-video-plan.md`](../../docs/store/promo-video-plan.md)).

They drive the app over adb with UI Automator dumps and `input tap`, so no test code is needed. Run them with the store-like build (release feature flags, no debug controls): `./gradlew :app:assembleBenchmark`, then `adb install -r app/build/outputs/apk/benchmark/app-benchmark.apk`.

| File | What it does |
| --- | --- |
| `adbui.py` | Small helper: dump the screen, find a node by text or description, tap, screenshot. |
| `store.py` | `python3 store.py <adb-serial> <out-dir>`: clears the app and takes the store screenshots (Welcome, Learn, Lesson, Solve, Library, progress, and Solution Playback after painting a cube; about 6 minutes). Crop the system bars afterwards (phone: `0,110,1080,2140`; tablet: `0,0,1200,1900`). |
| `video.py` | `python3 video.py <adb-serial> <out-dir> <mode>`: records scenes with `adb shell screenrecord`. Modes: `prep record` (paint a cube, accept, record Solution Playback in the same session, because playback is not restored after a restart), `physical` (a Lesson in Physical mode), `library` (browse and play an Algorithm), `scenes` (welcome and lesson clips). |
| `compose.py` | `python3 compose.py <dir-with-clips> promo-spec.json`: builds the 1920×1080 promo with ffmpeg (phone footage on the right, captions on the left, an end card). |
| `compose_voiced.py` | `python3 compose_voiced.py <clips-dir> <out-dir> <voice.wav>`: the voiced version. Scene lengths and caption times follow the voice-over, so a new recording needs new times (transcribe it with word timestamps to measure them). |
| `promo-spec.json` | The scene list: source clip, start, length and caption. |

Needs: `adb`, `ffmpeg` with `drawtext`, Python 3, and the Noto Sans fonts (paths are at the top of `compose.py`). On the Lenovo, Android demo mode gives a clean status bar; the Galaxy ignores it, so crop its bars.

The recordings show only the app's own screens: no notifications, no names, no branded cube.
