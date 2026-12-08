# Continuous Quick Scan recordings, 2026-11-28 to 2026-12-01

Numbers-only copies of 44 device recording sessions (`manifest.json`, `frames.jsonl`,
`snapshots.jsonl`). The images of each session are not here: they show hands and rooms and are
about 1 GB. They are kept off the repository; the cropped phone videos are in
`docs/evidence/quick-scan-2026-12-videos/`. See
`docs/handoff-quick-scan-wrapup-2026-12-01.md` for what the recordings showed.

Any future copy of a session goes through `tools/continuous-session-copy.py` (GH #498).

2026-12-07 (Story 10.42): the continuous mapper that recorded these 44 sessions is removed, and with it the task
`replayContinuousSession` this page pointed to. The sessions stay as files and still decode; their frames can be read by
the free-order reader (`:core:domain:replayFreeFace`), and the free-order folders below are scored with
`:core:domain:scoreFreeOrderSessions` (see `Fixtures/continuous/README.md`).

## Folders

| Folder | Sessions | What |
|---|---|---|
| `473-recordings-b790ea56` | 16 | 4 cubes on black and white backgrounds, both devices, scramble `R F L U R F` |
| `473-exposure-runs-lenovo` | 6 | Lenovo, white background; 3 at -0.5 EV, 3 at -1 EV (debug exposure offset) |
| `473-exposure-offset-ecb894a9` | 3 | First runs of the offset build; all at 0 EV (offset not yet applied) |
| `477-before`, `477-after-97e2c085`, `477-focus-off-b808305b` | 4, 4, 7 | Exposure/focus metering on the cube (#477): before, metering on, focus off |
| `436-sessions` | 2 | Sampler replay inputs (#436) |
| `device-2026-11-30` | 2 | Device sessions from the white-glare work |
| `free-order-2026-12-07-rerecord` | 28 | Free-order reader, revision 2 (Story 10.41, second round): 0 wrong accepted; written scrambles in `truth.json`; see its README |
| `free-order-2026-12-07` | 19 | Free-order reader (Story 10.41, first round): `decodes.jsonl` in place of `snapshots.jsonl`, written scrambles in `truth.json`; see its README |

## Truth for the `R F L U R F` recordings

Net in URFDLB order, 9 letters per face:

`BBROWGYOGOWWGRBYRYOWWYGRBBRRRGGYWYYOWGGOORBYWGOOWBYBBR`

A `.` in a snapshot net means the sticker was not committed. The two `-0.5` recordings made at
14:27:39 and 14:28:35 on 2026-12-01 do not match this net (different cube state); treat them
as unscorable.

## Cubes and devices

- Cube ids: stla = GAN logo, stlb = QiYi, stka = Rubik's logo, stkb = plain (no logo).
- Devices: Lenovo TB128XU (`lenovo-tb128xu`) and Galaxy S24 FE (`sm-s721u1`).
- Recording order of the 16: Lenovo black GAN, QiYi, Rubik, plain, then white in the same
  order; Galaxy white GAN, QiYi, plain, Rubik, then black GAN, QiYi, Rubik, plain.
- The 6 exposure runs do not record which cube was used.
