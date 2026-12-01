#!/usr/bin/env python3
"""Crop a folder of images for committing as evidence or fixtures.

Usage:
    tools/crop-images.py INPUT_DIR OUTPUT_DIR [--crop X,Y,W,H] [--auto] [--preview] [--quality Q]

- Writes cropped images to OUTPUT_DIR (created if missing); never touches INPUT_DIR.
- Strips EXIF/metadata by re-encoding through PIL.
- Records source name + crop rectangle in OUTPUT_DIR/crop-manifest.json.
- --auto crops to the largest non-background region (simple threshold heuristic).
- --preview writes a preview image with the crop rectangle drawn, next to each output.
- Refuses to crop folders that look like a continuous Quick Scan session (manifest.json /
  frames.jsonl present) unless --allow-fixture-geometry-change is given.
"""

import argparse
import json
import os
import sys
from pathlib import Path

from PIL import Image, ImageDraw

IMAGE_EXTS = {".png", ".jpg", ".jpeg", ".webp", ".bmp", ".tiff", ".tif"}


def is_fixture_session(folder: Path) -> bool:
    return (folder / "manifest.json").exists() or (folder / "frames.jsonl").exists()


def auto_crop_box(img: Image.Image, threshold: int = 16) -> tuple[int, int, int, int]:
    """Return (x, y, w, h) crop box around the largest non-background region."""
    # Convert to grayscale, threshold against corner background estimate.
    g = img.convert("L")
    w, h = g.size
    # estimate background from four corners
    corners = [g.getpixel((0, 0)), g.getpixel((w - 1, 0)),
               g.getpixel((0, h - 1)), g.getpixel((w - 1, h - 1))]
    bg = sum(corners) // len(corners)
    # build mask of pixels differing from bg
    mask = g.point(lambda v: 255 if abs(v - bg) > threshold else 0)
    bbox = mask.getbbox()
    if bbox is None:
        return (0, 0, w, h)
    x0, y0, x1, y1 = bbox
    # pad a little
    pad = 4
    x0 = max(0, x0 - pad)
    y0 = max(0, y0 - pad)
    x1 = min(w, x1 + pad)
    y1 = min(h, y1 + pad)
    return (x0, y0, x1 - x0, y1 - y0)


def crop_one(src: Path, dst: Path, box, preview: bool, quality: int):
    with Image.open(src) as im:
        im.load()
        x, y, w, h = box
        # clamp
        w = min(w, im.width - x)
        h = min(h, im.height - y)
        cropped = im.crop((x, y, x + w, y + h))
        # strip metadata by saving fresh (no exif)
        out_path = dst / src.name
        # preserve format by extension
        fmt = (src.suffix.lower().lstrip(".") or "png").upper()
        if fmt == "JPG":
            fmt = "JPEG"
        save_kwargs = {}
        if fmt == "JPEG":
            save_kwargs["quality"] = quality
            save_kwargs["optimize"] = True
        cropped.save(out_path, format=fmt, **save_kwargs)
        if preview:
            preview_im = im.copy()
            draw = ImageDraw.Draw(preview_im)
            draw.rectangle((x, y, x + w, y + h), outline="red", width=3)
            preview_path = dst / (src.stem + ".preview" + src.suffix)
            preview_im.save(preview_path)
    return (x, y, w, h)


def main():
    ap = argparse.ArgumentParser(description="Crop images in a folder.")
    ap.add_argument("input", help="input folder")
    ap.add_argument("output", help="output folder (created if missing)")
    ap.add_argument("--crop", help="crop rectangle X,Y,W,H (manual override)")
    ap.add_argument("--auto", action="store_true", help="auto-detect crop region")
    ap.add_argument("--preview", action="store_true", help="write preview images with crop rect")
    ap.add_argument("--quality", type=int, default=90, help="JPEG quality (default 90)")
    ap.add_argument("--allow-fixture-geometry-change", action="store_true",
                    help="allow cropping a continuous Quick Scan session folder")
    args = ap.parse_args()

    inp = Path(args.input).resolve()
    out = Path(args.output).resolve()
    if not inp.is_dir():
        print(f"error: input not a dir: {inp}", file=sys.stderr)
        sys.exit(2)
    if is_fixture_session(inp) and not args.allow_fixture_geometry_change:
        print("error: input looks like a continuous Quick Scan session (manifest.json/frames.jsonl). "
              "Cropping its model-input images breaks replay geometry. Refusing. "
              "Use --allow-fixture-geometry-change to override.", file=sys.stderr)
        sys.exit(3)

    out.mkdir(parents=True, exist_ok=True)
    # never overwrite originals in place
    if out == inp:
        print("error: output must differ from input", file=sys.stderr)
        sys.exit(2)

    if args.crop:
        parts = args.crop.split(",")
        if len(parts) != 4:
            print("error: --crop expects X,Y,W,H", file=sys.stderr)
            sys.exit(2)
        manual_box = tuple(int(p) for p in parts)
    else:
        manual_box = None

    manifest = {"source_dir": str(inp), "crops": {}}
    files = sorted(p for p in inp.iterdir() if p.is_file() and p.suffix.lower() in IMAGE_EXTS)
    if not files:
        print("no images found")
        sys.exit(0)

    for src in files:
        if manual_box is not None:
            box = manual_box
        elif args.auto:
            with Image.open(src) as im:
                im.load()
                box = auto_crop_box(im)
        else:
            # default: no crop (copy with metadata stripped) — require explicit choice
            with Image.open(src) as im:
                im.load()
                box = (0, 0, im.width, im.height)
        x, y, w, h = crop_one(src, out, box, args.preview, args.quality)
        manifest["crops"][src.name] = {"x": x, "y": y, "w": w, "h": h}
        print(f"{src.name}: crop {x},{y},{w},{h}")

    (out / "crop-manifest.json").write_text(json.dumps(manifest, indent=2))
    print(f"wrote {len(files)} images to {out}")


if __name__ == "__main__":
    main()
