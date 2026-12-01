#!/usr/bin/env python3
"""Smoke test for crop-images.py: originals untouched, metadata stripped, size within limit."""
import json
import os
import subprocess
import tempfile
from pathlib import Path
from PIL import Image

HERE = Path(__file__).resolve().parent
SCRIPT = HERE / "crop-images.py"

def main():
    with tempfile.TemporaryDirectory() as td:
        inp = Path(td) / "in"
        out = Path(td) / "out"
        inp.mkdir()
        # create an image with EXIF-ish metadata
        img = Image.new("RGB", (200, 150), (100, 150, 200))
        img.save(inp / "a.png", exif=b"fake")
        # original hash
        import hashlib
        before = hashlib.sha256((inp / "a.png").read_bytes()).hexdigest()

        r = subprocess.run(["python3", str(SCRIPT), str(inp), str(out), "--crop", "10,10,50,40", "--preview"],
                           capture_output=True, text=True)
        assert r.returncode == 0, r.stderr
        # original untouched
        after = hashlib.sha256((inp / "a.png").read_bytes()).hexdigest()
        assert before == after, "original modified"
        # output exists, no exif
        out_img = out / "a.png"
        assert out_img.exists()
        with Image.open(out_img) as im:
            assert im.size == (50, 40)
            assert im.getexif() == {} or len(im.getexif()) == 0
        # manifest
        m = json.loads((out / "crop-manifest.json").read_text())
        assert m["crops"]["a.png"] == {"x": 10, "y": 10, "w": 50, "h": 40}
        # preview written
        assert (out / "a.preview.png").exists()
        # size limit sanity (< 15MB per session)
        total = sum(p.stat().st_size for p in out.iterdir() if p.is_file())
        assert total < 15_000_000
        print("crop-images smoke test: OK")

if __name__ == "__main__":
    main()
