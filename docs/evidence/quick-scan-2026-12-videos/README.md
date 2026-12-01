# Cropped phone and laptop videos, 2026-11-28 to 2026-11-30

Cropped with `tools/crop-videos.py --auto` (the app's sticker-centre model; one rectangle per video (5% padding, 24 sampled frames),
recorded in each `crop-manifest.json`), metadata stripped, re-encoded with x264 crf 23.

- `continuous-scan-raw/`: 15 raw clips from the 2026-11-22 continuous-scan set, named
  `<cube>_<scramble or move>_<lighting>.mp4` (stla = GAN logo, stlb = QiYi, stka = Rubik's logo).
- `436-lenovo/`, `436-galaxy-s24-fe/`: full-resolution phone clips used for the sampler replay (#436).

The 12 longer phone clips from 2026-11-30 (#413, about 130 MB cropped) are not in the repository;
they are in the off-repository evidence archive. Session numbers: `../quick-scan-2026-12/`.
