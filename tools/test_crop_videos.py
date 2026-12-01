"""Smoke test for the pure box maths in crop-videos.py: python3 tools/test_crop_videos.py"""

import importlib.util
from pathlib import Path

spec = importlib.util.spec_from_file_location("crop_videos", Path(__file__).with_name("crop-videos.py"))
cv = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cv)

assert cv.union_box([]) is None
assert cv.union_box([(10, 20, 30, 40), (5, 25, 35, 38)]) == (5, 20, 35, 40)

# 100x100 box, 30% padding -> 30 px each side, even sizes and offsets
assert cv.pad_to_crop((200, 200, 300, 300), 0.3, 1280, 720) == (160, 160, 170, 170)
# clamped at the frame edge, never outside it
w, h, x, y = cv.pad_to_crop((5, 5, 105, 105), 0.3, 120, 120)
assert (x, y) == (0, 0) and x + w <= 120 and y + h <= 120, (w, h, x, y)
# odd values come out even
w, h, x, y = cv.pad_to_crop((11, 13, 90, 77), 0.1, 1001, 801)
assert w % 2 == 0 and h % 2 == 0 and x % 2 == 0 and y % 2 == 0

# --- end to end: originals untouched, metadata gone, size within limit, sessions refused ---
import hashlib
import json
import shutil
import subprocess
import sys
import tempfile

SCRIPT = str(Path(__file__).with_name("crop-videos.py"))
if shutil.which("ffmpeg") and shutil.which("ffprobe"):
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        inp, out = tmp / "in", tmp / "out"
        inp.mkdir()
        src = inp / "a.mp4"
        subprocess.run(
            ["ffmpeg", "-v", "error", "-f", "lavfi", "-i", "testsrc=size=320x240:rate=10:duration=1",
             "-metadata", "title=secret-title", "-metadata", "location=+12.3456+078.9012/", str(src)],
            check=True,
        )
        before = hashlib.sha256(src.read_bytes()).hexdigest()
        r = subprocess.run([sys.executable, SCRIPT, str(inp), str(out), "--crop", "160:120:10:10"],
                           capture_output=True, text=True)
        assert r.returncode == 0, r.stderr
        assert hashlib.sha256(src.read_bytes()).hexdigest() == before, "original modified"
        dst = out / "a.mp4"
        assert dst.exists()
        probe = subprocess.run(
            ["ffprobe", "-v", "error", "-show_entries", "format_tags:stream=width,height", "-of", "json", str(dst)],
            capture_output=True, text=True, check=True)
        info = json.loads(probe.stdout)
        tags = {k.lower() for k in info.get("format", {}).get("tags", {})}
        assert not tags & {"title", "location", "com.apple.quicktime.location.iso6709"}, tags
        assert (info["streams"][0]["width"], info["streams"][0]["height"]) == (160, 120)
        assert sum(p.stat().st_size for p in out.iterdir() if p.is_file()) < 15_000_000
        assert json.loads((out / "crop-manifest.json").read_text())["files"][0]["file"] == "a.mp4"

        # a continuous Quick Scan session is refused by both scripts (replay geometry)
        sess = tmp / "session"
        sess.mkdir()
        (sess / "manifest.json").write_text("{}")
        for script in (SCRIPT, str(Path(__file__).with_name("crop-images.py"))):
            arg = ["--crop", "160:120:10:10"] if script == SCRIPT else ["--crop", "0,0,10,10"]
            r = subprocess.run([sys.executable, script, str(sess), str(tmp / "o2")] + arg,
                               capture_output=True, text=True)
            assert r.returncode == 3, (script, r.returncode, r.stderr)
else:
    print("ffmpeg not found: end-to-end part skipped")
print("ok")
