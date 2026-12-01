#!/usr/bin/env python3
# /// script
# requires-python = ">=3.11,<3.13"
# dependencies = ["numpy", "pillow", "ai-edge-litert"]
# ///
"""Crop a folder of videos for committing as evidence.

Usage:
    tools/crop-videos.py INPUT_DIR OUTPUT_DIR --crop W:H:X:Y [--preview]
    uv run tools/crop-videos.py INPUT_DIR OUTPUT_DIR --auto [--model PATH] [--conf 0.35]
        [--samples 12] [--min-peaks 4] [--padding 0.15] [--preview]

- --auto finds the crop per video with the app's own sticker-centre model
  (app/src/camera/continuous/assets/sticker_centers_v2_int8.tflite): it samples frames, keeps
  those with at least --min-peaks sticker centres, takes the box around all kept centres,
  and adds --padding (a fraction of the box's longer side) on every side. One fixed rectangle
  per video. A video with no detection is skipped and listed in the manifest. Run it with
  `uv run` so numpy, pillow and ai-edge-litert are available; manual --crop needs none of them.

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


REPO_ROOT = Path(__file__).resolve().parents[1]
DEFAULT_MODEL = REPO_ROOT / "app/src/camera/continuous/assets/sticker_centers_v2_int8.tflite"


def union_box(boxes):
    """Smallest box (x0, y0, x1, y1) containing every box; None for an empty list."""
    if not boxes:
        return None
    return (
        min(b[0] for b in boxes),
        min(b[1] for b in boxes),
        max(b[2] for b in boxes),
        max(b[3] for b in boxes),
    )


def pad_to_crop(box, padding, frame_w, frame_h):
    """Pad a (x0, y0, x1, y1) box by padding * its longer side, clamp to the frame, and return
    even (w, h, x, y) as libx264 needs."""
    x0, y0, x1, y1 = box
    pad = padding * max(x1 - x0, y1 - y0)
    x0, y0 = max(0.0, x0 - pad), max(0.0, y0 - pad)
    x1, y1 = min(float(frame_w), x1 + pad), min(float(frame_h), y1 + pad)
    x, y = int(x0) // 2 * 2, int(y0) // 2 * 2
    w = (min(frame_w, int(x1 + 0.999)) - x) // 2 * 2
    h = (min(frame_h, int(y1 + 0.999)) - y) // 2 * 2
    return max(2, w), max(2, h), x, y


def video_duration(src):
    r = run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", str(src)])
    try:
        return float(r.stdout.strip())
    except ValueError:
        return 0.0


def grab_frame(src, t):
    """One RGB frame at time t as a numpy array (rotation metadata applied, as the encode does)."""
    import io

    import numpy as np
    from PIL import Image

    r = subprocess.run(
        ["ffmpeg", "-v", "error", "-ss", f"{t:.3f}", "-i", str(src), "-frames:v", "1",
         "-f", "image2pipe", "-vcodec", "png", "-"],
        capture_output=True,
    )
    if r.returncode != 0 or not r.stdout:
        return None
    return np.asarray(Image.open(io.BytesIO(r.stdout)).convert("RGB"), dtype=np.uint8)


def load_detector(model_path):
    sys.path.insert(0, str(REPO_ROOT / "tools/center-model"))
    from eval_litert_center import LiteRtCenterDetector

    return LiteRtCenterDetector(Path(model_path))


def auto_crop(src, detector, conf, samples, min_peaks, padding):
    """Return (crop (w, h, x, y) or None, kept frames, sampled frames, time of the first kept frame)."""
    duration = video_duration(src)
    times = [duration * (i + 0.5) / samples for i in range(samples)] if duration > 0 else [0.0]
    boxes, sampled, size, first_t = [], 0, None, 0.0
    for t in times:
        frame = grab_frame(src, t)
        if frame is None:
            continue
        sampled += 1
        size = (frame.shape[1], frame.shape[0])
        peaks, _ = detector.detect_rgb(frame, threshold=conf)
        if len(peaks) >= min_peaks:
            xs, ys = [p[0] for p in peaks], [p[1] for p in peaks]
            if not boxes:
                first_t = t
            boxes.append((min(xs), min(ys), max(xs), max(ys)))
    box = union_box(boxes)
    if box is None or size is None:
        return None, 0, sampled, 0.0
    return pad_to_crop(box, padding, size[0], size[1]), len(boxes), sampled, first_t


def write_preview(src, dst, rect, t=0.0):
    from PIL import Image, ImageDraw

    frame = grab_frame(src, t)
    if frame is None:
        return
    im = Image.fromarray(frame)
    w, h, x, y = rect
    ImageDraw.Draw(im).rectangle([x, y, x + w - 1, y + h - 1], outline=(255, 0, 0), width=4)
    im.save(dst)


def main():
    ap = argparse.ArgumentParser(description="Crop videos in a folder.")
    ap.add_argument("input", help="input folder")
    ap.add_argument("output", help="output folder")
    grp = ap.add_mutually_exclusive_group(required=True)
    grp.add_argument("--crop", help="crop rectangle as W:H:X:Y (ffmpeg order), same for every video")
    grp.add_argument("--auto", action="store_true", help="find the crop per video with the app's sticker-centre model")
    ap.add_argument("--model", default=str(DEFAULT_MODEL), help="tflite model for --auto")
    ap.add_argument("--conf", type=float, default=0.35, help="--auto: peak score threshold")
    ap.add_argument("--samples", type=int, default=12, help="--auto: frames sampled per video")
    ap.add_argument("--min-peaks", type=int, default=4, help="--auto: sticker centres a frame needs to count")
    ap.add_argument("--padding", type=float, default=0.15, help="--auto: margin as a fraction of the box's longer side")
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

    detector = None
    fixed = None
    if args.auto:
        if not Path(args.model).is_file():
            print(f"error: model not found: {args.model}", file=sys.stderr)
            sys.exit(2)
        if args.samples < 1 or args.min_peaks < 1 or args.padding < 0:
            print("error: --samples and --min-peaks must be at least 1, --padding at least 0", file=sys.stderr)
            sys.exit(2)
        detector = load_detector(args.model)
    else:
        parts = args.crop.split(":")
        if len(parts) != 4:
            print("error: --crop expects W:H:X:Y", file=sys.stderr)
            sys.exit(2)
        fixed = tuple(int(p) for p in parts)

    files = sorted(p for p in inp.iterdir() if p.is_file() and p.suffix.lower() in VIDEO_EXTS)
    if not files:
        print("no videos found")
        sys.exit(0)

    manifest = {"source_dir": str(inp), "mode": "auto" if args.auto else "manual", "files": [], "skipped": []}
    if args.auto:
        manifest["auto"] = {"model": Path(args.model).name, "conf": args.conf, "samples": args.samples,
                            "min_peaks": args.min_peaks, "padding": args.padding}
    else:
        manifest["crop"] = dict(zip("whxy", fixed))
    for src in files:
        dst = out / (src.stem + ".mp4")
        if args.auto:
            rect, kept, sampled, preview_t = auto_crop(src, detector, args.conf, args.samples, args.min_peaks, args.padding)
            if rect is None:
                print(f"SKIPPED {src.name}: no cube found in {sampled} sampled frames", file=sys.stderr)
                manifest["skipped"].append({"file": src.name, "sampled": sampled})
                continue
        else:
            rect, kept, sampled, preview_t = fixed, None, None, 0.0
        w, h, x, y = rect
        cmd = [
            "ffmpeg", "-y", "-i", str(src),
            "-vf", f"crop={w}:{h}:{x}:{y}",
            "-map_metadata", "-1",
            "-c:v", "libx264", "-crf", str(args.crf), "-preset", "medium",
            "-c:a", "aac", "-b:a", "128k",
            str(dst),
        ]
        r = run(cmd)
        if r.returncode != 0:
            print(f"FAILED {src.name}:\n{r.stderr[-500:]}", file=sys.stderr)
            continue
        entry = {"file": src.name, "crop": dict(zip("whxy", rect))}
        if args.auto:
            entry.update(frames_kept=kept, frames_sampled=sampled)
        manifest["files"].append(entry)
        print(f"{src.name} -> {dst.name}  crop={w}:{h}:{x}:{y}" + (f"  kept {kept}/{sampled}" if args.auto else ""))
        if args.preview:
            write_preview(src, out / (src.stem + ".preview.png"), rect, preview_t)

    (out / "crop-manifest.json").write_text(json.dumps(manifest, indent=2))
    print(f"done: {len(manifest['files'])} videos, {len(manifest['skipped'])} skipped")


if __name__ == "__main__":
    main()
