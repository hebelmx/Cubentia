# Tools

Helper scripts for the Cubentia repository. Run from the repository root.

## Copy a recorded Quick Scan session into the repository (GH #498)

- `continuous-session-copy.py copy SESSION_DIR DEST_PARENT [--without-images]`: blanks every stored image outside the
  preview region its frame recorded, or refuses the images (e.g. an old recording without a region).
- `continuous-session-copy.py check`: the repository gate (CI Tier 1 and `./gradlew check`).

Standard library only; tests: `python3 tools/test_continuous_session_copy.py`. Rules and replay limits:
`Fixtures/continuous/README.md`. Do not use the crop tools below on a session.

## Crop evidence and fixture images/videos (GH #482)

Crop device screenshots/recordings and fixture images so they can be committed
without leaking surroundings or metadata. Outputs go to a separate folder; originals
are never modified.

- `crop-images.py INPUT_DIR OUTPUT_DIR [--crop X,Y,W,H | --auto] [--preview] [--quality Q]`
- `crop-videos.py INPUT_DIR OUTPUT_DIR --crop W:H:X:Y [--preview] [--crf N]`
- `uv run tools/crop-videos.py INPUT_DIR OUTPUT_DIR --auto [--model PATH] [--conf 0.35] [--samples 12] [--min-peaks 4] [--padding 0.15] [--preview]`: finds one crop rectangle per video with the app's sticker-centre model (samples frames, keeps those with at least `--min-peaks` centres, boxes all kept centres, adds padding as a fraction of the box's longer side). A video with no cube found is skipped and listed under `skipped` in `crop-manifest.json`. `--preview` writes a PNG per video with the rectangle drawn on a frame where the cube was found. Needs `uv` (numpy, pillow and ai-edge-litert come from the script header).

Both write `crop-manifest.json` (source name + crop rectangle) and strip metadata.
They refuse to run on a folder that looks like a continuous Quick Scan session
(`manifest.json` / `frames.jsonl` present) unless `--allow-fixture-geometry-change`
is given, to avoid breaking replay geometry.

Smoke tests: `python3 tools/test_crop_images.py`, `python3 tools/test_crop_videos.py`.
