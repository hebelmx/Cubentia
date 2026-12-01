# Tools

Helper scripts for the Cubentia repository. Run from the repository root.

## Crop evidence and fixture images/videos (GH #482)

Crop device screenshots/recordings and fixture images so they can be committed
without leaking surroundings or metadata. Outputs go to a separate folder; originals
are never modified.

- `crop-images.py INPUT_DIR OUTPUT_DIR [--crop X,Y,W,H | --auto] [--preview] [--quality Q]`
- `crop-videos.py INPUT_DIR OUTPUT_DIR --crop W:H:X:Y [--preview] [--crf N]`
- `crop-videos.py INPUT_DIR OUTPUT_DIR --auto [--model PATH] [--conf 0.35] [--samples N] [--padding P] [--preview]` (auto-detect cube face region via sticker-center model)

Both write `crop-manifest.json` (source name + crop rectangle) and strip metadata.
They refuse to run on a folder that looks like a continuous Quick Scan session
(`manifest.json` / `frames.jsonl` present) unless `--allow-fixture-geometry-change`
is given, to avoid breaking replay geometry.

Smoke test: `python3 tools/test_crop_images.py`.
