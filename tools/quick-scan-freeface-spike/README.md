# Quick Scan "free-order face scan" back end: PC spike (steps 1 and 2)

PC-only. Replays recorded Quick Scan sessions (the app's own face reads in `frames.jsonl`) through a back end with no
tracking between frames. Nothing here runs on a phone and nothing in the app uses it.

Step 1 is the Python in this folder. Step 2 is its Kotlin port in `:core:domain`
(`dev.cubentia.domain.recognition.freeface`), see "Kotlin port" below.

## How it works (`freeface.py`)

1. Every face read (quad + 9 colours) is used on its own. Reads with sticker quality under 0.3, glare or blur vote on
   nothing but how faces touch.
2. A first palette of six colours is fitted to the session, only to label stickers consistently.
3. Reads are grouped per face: same centre label and 7 of 8 outer stickers, in any rotation. The six largest groups
   are the six faces.
4. Per face, the median colour of each sticker is taken. The 54 medians are split into six sets of nine, one around
   each centre. The sets are named by colour order, not fixed values: the least colourful is white, the rest by hue
   are red, orange, yellow, green, blue. Steps 3 and 4 run twice; the second time with the named colours.
5. Frames that show two faces sharing an edge vote on which side of each face touches the other. Only reads whose
   rotation is certain vote. 3+ votes with a 70% majority fix a face's rotation.
6. The remaining face rotations are searched for legal cubes, with the labels exactly as read.
7. Accepted when exactly one legal cube fits (`FreeFaceAssembler.accept`). On a two-colour pattern (every face shows
   only its own and the opposite colour: solved, checkerboard, half-turn patterns) it also needs every sticker
   nearest to its own colour, or the same cube 4 decodes in a row. No sticker is ever corrected.

## Run

```sh
cd tools/quick-scan-freeface-spike          # needs numpy and scipy
python3 evaluate.py out.jsonl <folders with recorded sessions>   # env QMIN=0.3 DT=1.0
python3 summarize.py out.jsonl              # per session and totals
python3 resynth.py out.jsonl sim.jsonl 25   # simulated cubes from the real recordings (env NOISE=1.5, DROP=0.5)
python3 resynth.py --summary sim.jsonl
python3 export_sim.py scans.jsonl out.jsonl # simulated scans as reads + decodes, for the Kotlin comparison (see below)
python3 ambiguity.py 200                    # when legality alone cannot fix the rotations
```

`sweep.py` is the rule sweep of the first round (2026-12-05) and does not know the current rule.

## Results on 53 real sessions, 2026-12-06

| | Current back end | This spike |
|---|---|---|
| Finished, all 53 | 24 | 37 |
| Finished, Lenovo (29) | 10 | 22 |
| Finished, the 25 with known truth (`R F L U R F`) | 12 (one with 2 wrong) | 21 |
| Wrong stickers on an accepted scan, where it can be checked | 2 | 0 |
| Median time to finish | 13.0 s (24 scans) | 11.0 s (37 scans) |
| Scans both finished (14): median | 18.2 s | 9.4 s (earlier in all 14) |

Of the 16 accepted sessions without written truth: 8 from both devices give the same 54 stickers, both 2026-11-30
sessions give the checkerboard, and 6 single sessions have nothing to compare with (one of them,
`20261128-135835`, disagrees with the current back end's partial reading). Ten sessions the current back end finished
are not accepted here; six of those recordings stopped within 6 to 9 s.

## Simulated cubes (`resynth.py`)

A recording with a known cube is replayed as another cube: every read is matched to a face of the true cube, and
whole sticker streams (all real readings of one sticker) are moved to new places. Quads, timing, two-face frames and
each sticker's real colour errors are kept. Replaying a recording as its own cube reproduces its real result.
36 recordings are sources; 25 cubes per family per source. Measured again on 2026-12-07, after the change to the touch
votes described under "Kotlin port".

| Cube family | Runs | Accepted | Wrong | Median time |
|---|---|---|---|---|
| Random scramble | 900 | 776 | 0 | 8.8 s |
| Bottom layer done | 900 | 809 | 1 | 8.8 s |
| Last layer left | 900 | 806 | 0 | 8.8 s |
| 4 to 6 moves from solved | 900 | 784 | 0 | 8.8 s |
| 1 to 3 moves from solved | 900 | 747 | 0 | 8.9 s |
| U and D turns only | 900 | 747 | 0 | 9.0 s |
| Half turns only | 900 | 550 | 0 | 11.6 s |
| Solved | 36 | 26 | 0 | 10.4 s |

Total 1 wrong in 5,276 accepted (the table plus 31 of the 36 recordings replayed as their own cube). Stress: colour
errors scaled by 1.5 gives 1 wrong in 854; half the reads dropped gives 0 in 853. The first version of this spike gave 38 wrong in 4,962 on the same cubes. What the simulation found
and what fixed it:

- Red and orange (and green and yellow in backlight) merged in the fitted palette, which mirrors the cube; the mirror
  is illegal for a scramble but legal for symmetric cubes. Fixed by step 4.
- Faces differing in two outer stickers were never registered, and opposite faces of half-turn patterns have the same
  outer stickers. Fixed by the centre in step 3.
- Correcting up to 2 stickers landed on other legal cubes. Removed; this also removes the costly search.
- On two-colour patterns a misread pair can still be legal. Covered by the extra rule in step 7.

## Kotlin port (step 2, 2026-12-06; Story 10.39, 2026-12-07)

`FreeFaceAssembler` (the decode) and `FreeFaceScan` (frame loop, acceptance rule, sides seen, cue and reset) in
`core/domain/src/main/kotlin/dev/cubentia/domain/recognition/freeface/`. No screen, view model or camera code calls
them. The old mapper is untouched.

- Parity on recordings: on all 65 recordings (56 in the repository, 9 outside it) the Kotlin gives the same result as
  the Python on every one of 1,273 decodes: same frame, same kind, same net, same number of legal cubes, same faces
  fixed, same accept decision, colour margin equal to 5 decimals. So the real-session table above holds for the
  Kotlin as is.
- `FreeFaceParityTest` keeps that true in the build for the 56 sessions in the repository, against
  `core/domain/src/test/resources/freeface/python-decodes.jsonl`.
- Parity on simulated cubes (2026-12-07): 576 simulated scans (36 sources; 2 cubes of each of the seven scrambled
  families, the solved cube and the recording's own cube per source; 484 accepted) have 6,900 decodes, and the Kotlin
  differs on 0 of them. `FreeFaceSimulationTest` keeps one scan per cube family in the build
  (`core/domain/src/test/resources/freeface/simulated-scans.jsonl`, 0.8 MB); the full file is about 78 MB and is not
  in the repository.
- Touch votes when the second grouping fails (changed 2026-12-07 in the Python and the Kotlin together). Before, when
  the second grouping (step 4) found fewer than six faces, the first grouping was kept but none of its strong reads
  counted as certain, so only weak reads voted. Now the certain reads are those of the grouping that is kept. Effect,
  re-measured: on the 65 recordings 8 of the 1,273 decodes changed (all without a legal cube, each with more faces
  fixed) and no accepted scan, cube or time changed, so the real-session table stands. On the 6,372 simulated runs
  69 changed: one more scan is accepted (5,276, was 5,275), 15 are accepted earlier, the rest differ only in the
  faces fixed or, on scans that stay refused, in how many cubes fit; wrong accepts stay at 1. The two stress runs keep their counts (11 and 5 runs changed in time or
  faces fixed).
- Cost on the PC: about 6 s for all 1,088 decodes of the 56 sessions including reading the files, 5 to 10 ms per
  decode at one decode a second. Not measured on a phone.

To change the algorithm, change `freeface.py` and the Kotlin together, then:

```sh
python3 export_golden.py ../../core/domain/src/test/resources/freeface/python-decodes.jsonl ../.. \
    docs/evidence/quick-scan-2026-12 Fixtures/continuous
# any other folder of recordings, compared by hand:
python3 export_golden.py /tmp/py.jsonl <root> <session folders, relative to root>
./gradlew :core:domain:replayFreeFace --args='/tmp/kt.jsonl <root> <session folders, relative to root>'
python3 compare_golden.py /tmp/py.jsonl /tmp/kt.jsonl
# simulated scans: INDEX.jsonl is an evaluate.py output over the recordings (as for resynth.py); 576 scans, a few minutes
python3 export_sim.py /tmp/sim.jsonl INDEX.jsonl [workers] [scans per family per source, default 2]
./gradlew :core:domain:compareFreeFaceSimulation --args='/tmp/sim.jsonl'     # prints the differing decodes; 0 expected
python3 export_sim.py --sample /tmp/sim.jsonl ../../core/domain/src/test/resources/freeface/simulated-scans.jsonl
```

The port keeps the Python's arithmetic order and tie-breaks on purpose (first maximum, insertion order of votes,
seconds as doubles for the decode timer). The simulated scans are compared from Lab reads and at the reads where the
Python decoded, so that comparison covers the decode and the acceptance rule, not the frame loop's timing; the
recordings cover that.

## Scoring device recordings of the free-order reader (Story 10.41)

Sessions recorded on a device with the free-order reader (manifest `"reader": "free-order"`, `decodes.jsonl` instead
of `snapshots.jsonl`) are scored against the scramble written down for each scan, from the repository root:

```sh
./gradlew :core:domain:scoreFreeOrderSessions --args='ROOT TRUTH.json'   # exit 1 when the gate fails
```

`ROOT` is searched for sessions at any depth. `TRUTH.json` has one entry per session id:

```json
{
  "sessions": {
    "20261207-114726-lenovo-tb128xu": { "scramble": "R F L U R F", "tags": ["new-lighting"] },
    "20261207-120001-sm-s721u1": { "scramble": "R U", "turn": "F'", "tags": ["near-solved", "layer-turned"], "note": "free text" }
  }
}
```

- `scramble`: face turns only (`U D L R F B`, plain, `'` or `2`), applied to the solved cube held white on top and
  green in front; empty for the solved cube. Wide moves, slice moves and rotations are refused.
- `turn`: for a scan with a layer turned during the scan, the one face turn made. The truth is then the cube before
  or after that turn. Such an entry also carries the tag `layer-turned`.
- `tags`: any of `near-solved`, `new-lighting`, `new-brand`, `layer-turned`. `note` is free text.

The report (Markdown on stdout) has a table per device (scans, accepted, wrong accepted, median and range of the time
to accept, what the current mapper does offline with the same frames, pass or fail), a row per session, and the list
of unscorable sessions (no truth entry, `defective`, a mapper session, no `decodes.jsonl`) with the reason. Pass line
per device: 0 wrong accepted scans, more scans accepted than the mapper finishes, median time to accept under 15 s;
layer-turned scans have their own row and count only in the wrong accepted scans. An entry that does not parse fails
the run. The details are in the KDoc of `FreeOrderGate`.

`evaluate.py` skips such sessions with a message: without `snapshots.jsonl` there is no result of the current back end
to compare with.

## Limits

- The rules were tuned on these 53 recordings and on cubes simulated from 36 of them. The simulation tests new cubes,
  not new lighting, devices, cube brands or ways of holding the cube. Fresh recordings are still needed.
- Not zero: 1 wrong in 5,276 simulated scans, and 1 in 854 under stress. Both are legal cubes with wrong face rotations.
- The 4-in-a-row number in step 7 was chosen on this data (3 in a row left 2 wrong).
- Legality alone cannot fix face rotations for many nearly solved cubes (`ambiguity.py`); those wait for two-face
  frames. In the simulation 184 of 6,372 runs ended refused for that reason, 122 of them half-turn patterns.
- The 12 synthetic rendered sessions in the repo do not decode (their tours never show white and yellow frontally).
- Times are bounded by how the operator moved the cube for the current screen.
- Starts from recorded face reads, not from pixels: detector, lattice fit and sampler are the app's.
