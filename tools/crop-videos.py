#!/usr/bin/env python3
"""Crop a folder of videos for committing as evidence.

Usage:
    tools/crop-videos.py INPUT_DIR OUTPUT_DIR --crop W:H:X:Y [--preview]

- Uses ffmpeg's crop filter. OUTPUT_DIR is created; INPUT_DIR is never modified.
- Strips container metadata (-map_metadata -1) and re-encodes (libx264, crf 23) to keep size down.
- Writes crop-manifest.json with source name + crop rectangle.
- --preview extracts the first frame of each source with the crop rectangle drawn.
- Refuses to run on a folder that looks like a continuous session unless overridden.
"""

import argparse
import json
import subprocess
import sys
from pathlib import Path

VIDEO_EXTS = {".mp4", ".mov", ".mkv", ".avi", ".webm"}


def is_fixture_session(folder: Path) -> bool:
    return (folder / "manifest.json").exists() or (folder / "frames.jsonl").exists()


def run(cmd):
    return subprocess.run(cmd, capture_output=True, text=True)


def main():
    ap = argparse.ArgumentParser(description="Crop videos in a folder.")
    ap.add_argument("input", help="input folder")
    ap.add_argument("output", help="output folder")
    ap.add_argument("--crop", required=True, help="crop rectangle as W:H:X:Y (ffmpeg order)")
    ap.add_argument("--preview", action="store_true", help="extract a preview frame with crop rect")
    ap.add_argument("--crf", type=int, default=23, help="x264 crf (default 23)")
    ap.add_argument("--allow-fixture-geometry-change", action="store_true")
    args = ap.parse_args()

    inp = Path(args.input).resolve()
    out = Path(args.output).resolve()
    if not inp.is_dir():
        print(f"error: input not a dir: {inp}", file=sys.stderr)
        sys.exit(2)
    if is_fixture_session(inp) and not args.allow_fixture_geometry_change:
        print("error: input looks like a continuous Quick Scan session. Refusing.", file=sys.stderr)
        sys.exit(3)
    if out == inp:
        print("error: output must differ from input", file=sys.stderr)
        sys.exit(2)
    out.mkdir(parents=True, exist_ok=True)

    # parse W:H:X:Y
    parts = args.crop.split(":")
    if len(parts) != 4:
        print("error: --crop expects W:H:X:Y", file=sys.stderr)
        sys.exit(2)
    w, h, x, y = (int(p) for p in parts)
    crop_filter = f"crop={w}:{h}:{x}:{y}"

    files = sorted(p for p in inp.iterdir() if p.is_file() and p.suffix.lower() in VIDEO_EXTS)
    if not files:
        print("no videos found")
        sys.exit(0)

    manifest = {"source_dir": str(inp), "crop": {"w": w, "h": h, "x": x, "y": y}, "files": []}
    for src in files:
        dst = out / (src.stem + ".mp4")
        cmd = [
            "ffmpeg", "-y", "-i", str(src),
            "-vf", crop_filter,
            "-map_metadata", "-1",
            "-c:v", "libx264", "-crf", str(args.crf), "-preset", "medium",
            "-c:a", "aac", "-b:a", "128k",
            str(dst),
        ]
        r = run(cmd)
        if r.returncode != 0:
            print(f"FAILED {src.name}:\n{r.stderr[-500:]}", file=sys.stderr)
            continue
        manifest["files"].append(src.name)
        print(f"{src.name} -> {dst.name}")
        if args.preview:
            # extract first frame of source and draw rect
            frame = out / (src.stem + ".preview.png")
            r2 = run(["ffmpeg", "-y", "-i", str(src), "-frames:v", "1", str(frame)])
            if r2.returncode == 0:
                # draw rect via imagemagick
                subprocess.run([
                    "magick", str(frame),
                    "-stroke", "red", "-fill", "none", "-strokewidth", "4",
                    "-draw", f"rectangle {x},{y} {x + w - 1},{y + h - 1}",
                    str(frame),
                ], capture_output=True)

    (out / "crop-manifest.json").write_text(json.dumps(manifest, indent=2))
    print(f"done: {len(manifest['files'])} videos")


if __name__ == "__main__":
    main()
