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
   rotation is certain vote, and (Story 10.41 fix) only when both reads of the frame are clearly coloured: the colour
   margin of each read is at least 5 (`VOTE_MIN_COLOUR_MARGIN`). The colour margin of a read is the median over its
   nine cells of how much closer the cell is to the colour it has on its face than to the nearest other colour
   (`read_margin`). 3+ votes with a 70% majority fix a face's rotation.
6. The remaining face rotations are searched for legal cubes, with the labels exactly as read.
7. Accepted when exactly one legal cube fits (`FreeFaceAssembler.accept`). On a two-colour pattern (every face shows
   only its own and the opposite colour: solved, checkerboard, half-turn patterns) it also needs every sticker
   nearest to its own colour, or the same cube 4 decodes in a row. When the cube is the only one that fits only
   because of the votes of step 5 (without them more than one legal cube fits; `Result.by_votes`), it needs the same
   cube 3 decodes in a row (`VOTE_STABLE_DECODES`, Story 10.41 fix); another cube or a decode that is not unique
   starts the count again. No sticker is ever corrected.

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
votes described under "Kotlin port" and before the Story 10.41 fix; the numbers after that fix are in its own section
below.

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

## Story 10.41 fix, 2026-12-07: votes from clearly coloured reads, three decodes in a row

On the Lenovo the first device round accepted the mirror of the cube `R` (`20261207-124558-lenovo-tb128xu`). Two
legal cubes fit its stickers; a vote of 3 against 1 chose the wrong one, and the cube was accepted on that one decode.
The three winning votes came from dark reads of the uniform orange face that lay between red and orange (colour
margins -0.4, -0.6 and -1.2) and were grouped with the red face. Two rules were added, in the Python and the Kotlin
together: the colour margin in step 5 (rule 1) and the three decodes in a row in step 7 (rule 2). Everything below is
a replay on the PC; nothing was recorded again.

The 18 recordings of the first round with a written scramble (`docs/evidence/quick-scan-2026-12/free-order-2026-12-07`),
fed as the device fed its reader, Python and Kotlin alike:

| Reader | Accepted right | Accepted wrong | Not accepted within the recording |
|---|---|---|---|
| As recorded on the devices (before the fix) | 16 | 1 | 1 |
| Rule 1 alone (Python only) | 16 | 0 | 2 |
| Rule 2 alone (Python only) | 13 | 0 | 5 |
| Both rules (the reader now) | 13 | 0 | 5 |

- The failing recording is not accepted: on its last frame (404) both cubes still fit, because the weak reads no
  longer vote.
- Three scans the devices accepted right are not accepted within their recording (`124439` Galaxy `R`, `124704`
  Lenovo `R U`, `124749` Galaxy `R U`). Each ends on its first decode that is unique by votes, and a recording
  ends where the device accepted. Whether they are accepted two decodes later is not in the recordings.
- The other 13 are accepted at the same frame as on the device.

The 56 older recordings in the repository (mapper era): the same 33 are accepted, each at the same frame with the
same cube. 37 of their 1,088 decodes differ, in 9 sessions, and only in the number of faces fixed by votes: no kind,
net, number of legal cubes or accept changed: `20261201-100513` (1 decode), `100628` (2), `105708` (1), `123745`
(3), `124017` (2), `124109` (11), `124331` (5), `142952` (10) and the generated `pyspike-d3-regrip-cast-drift-v1` (2).
The number goes down where weak reads no longer vote. In the generated session it goes up, on both of its decodes
that differ; each fits no legal cube before and after. (2026-12-07, Story 10.42: ten of these 56, the generated
`mapper-parity` sessions, `pyspike-d3-regrip-cast-drift-v1` among them, were removed with the mapper; 46 remain, and
`python-decodes.jsonl` covers those.) Examined vote by vote:

- Frame 93, 1 to 2 faces fixed. Orange against green had 5 bottom, 2 right, 2 top, 1 left (50%, no majority). Three
  weak votes are dropped (1 right, 2 top): 5 of 7 is 71%, and orange is fixed.
- Frame 124, 4 to 6. Green against yellow had 4 right, 3 left, 2 bottom; four are dropped (all 3 left, 1 right, 1
  bottom), leaving 3 right of 4, and green is fixed. Red against yellow had 3 left, 2 right; the 2 right are
  dropped, 3 of 3, and red is fixed.
- Whether the newly fixed turns are right cannot be told. The session is not in `sweep.py` `KNOWN`; its cube is in
  its `labels.json`, but with its colour cast the faces as read differ from that cube in 2 to 6 stickers at every
  turn. Orange (frame 93) and green (frame 124) are read as uniform faces, so their turn changes no sticker. Red is
  fixed to a turn that differs from the cube in 4 stickers where the best turn differs in 3: no confirmation, and a
  hint that it is wrong.

The same happens on two decodes of the first-round recordings (not among the 56), both with the truth known:

- `20261207-124558` (the failing recording), frame 132, 0 to 1 faces fixed, no legal cube before and after. White
  against red had 3 votes each way, so nothing was fixed. Rule 1 drops the three right votes and keeps the three
  wrong ones, and white is fixed the mirror's way for that decode. By frame 221 those votes are gone. So rule 1 does
  not sort right votes from wrong ones; here it had no effect on the result.
- `20261207-131211` (checkerboard), frame 587, 0 to 1: one weak vote of orange against yellow is dropped, 3 of 4 is
  75%, orange is fixed. Every turn of a checkerboard face is the same face, so nothing can be wrong there.

Simulated cubes (`resynth.py`), the 34 recordings in the repository that can be sources, 25 cubes per family per
source, the same cubes and seeds before and after. The older section above has 36 sources: it was measured on 65
recordings, 9 of them outside the repository, and the two sources missing here are among those 9. They were not
used because the fix is measured only on what is in the repository; which two of the 9 they are was not established.
The "before" column is not copied from the older section: it was measured again on these 34 with the reader as it
was before the fix.

| Cube family | Runs | Accepted before | after | Wrong before | after | Median time before | after |
|---|---|---|---|---|---|---|---|
| Random scramble | 850 | 743 | 743 | 0 | 0 | 8.8 s | 8.8 s |
| Bottom layer done | 850 | 774 | 772 | 1 | 1 | 8.8 s | 8.8 s |
| Last layer left | 850 | 774 | 768 | 0 | 0 | 8.8 s | 8.8 s |
| 4 to 6 moves from solved | 850 | 751 | 732 | 0 | 0 | 8.8 s | 8.9 s |
| 1 to 3 moves from solved | 850 | 715 | 639 | 0 | 0 | 8.9 s | 11.0 s |
| U and D turns only | 850 | 718 | 627 | 0 | 0 | 8.9 s | 11.2 s |
| Half turns only | 850 | 546 | 488 | 0 | 0 | 11.6 s | 13.5 s |
| Solved | 34 | 26 | 26 | 0 | 0 | 10.1 s | 10.1 s |
| The recording's own cube | 34 | 30 | 30 | 0 | 0 | 9.9 s | 9.9 s |
| All | 6,018 | 5,077 | 4,825 | 1 | 1 | 8.8 s | 9.7 s |

- Cost: 252 accepts fewer within the length of the recordings (5.0% of the accepted), 225 of them in the three
  families that live on votes. Of the scans accepted before and after, 1,528 are accepted later, by 2.1 s in the
  median (two more decodes) and 23.7 s at most; one is accepted earlier. A simulated scan is as long as its source
  recording, so "not accepted" here also means "not within that time".
- Scrambled cubes barely use votes: random scrambles lose no accept and one is 2.2 s later.
- The one wrong accept (bottom layer done) is the one known before; no face of it was fixed by votes.
- Which rule does what, on a second set of cubes (10 per family per source, U and D turns and half turns, 680 runs):
  before 501 accepted with 3 wrong; rule 1 alone 501 with the same 3 wrong; rule 2 alone 447 with 0 wrong; both 447
  with 0 wrong.
- The first-round recordings as sources (10 of them, 1 to 3 moves from solved, 250 runs): before 60 accepted with 3
  wrong; rule 1 alone 59 with 3 wrong; rule 2 alone and both rules 47 with 2 wrong. All wrong accepts come from one
  source, `20261207-124915-sm-s721u1`, the scan the device did not accept: its own recording fits no legal cube with
  the scramble written for it (colour margin about -43 at the end), so its truth is in doubt and the cubes simulated
  from it inherit that. The two that remain have wrong votes that are well coloured and the same for three decodes.
  Without that source: 225 runs, 47 accepted before and 35 after, 0 wrong both times.

What rule 1 is for. In every table above rule 2 alone gives the same result as both rules, so the tables do not show
it. With rule 2 alone the wrong vote of the failing recording stands (3 of 4): on the last recorded frame the mirror
cube is the only one that fits, and it would be accepted two decodes later if the same votes held. Rule 1 removes
those votes, so both cubes still fit and nothing is accepted. Neither continuation is in a recording, so this is the
reason for rule 1, not a proof that it is needed or that it is enough.

Not covered by the two rules: wrong votes that are stable and well coloured. The three decodes of rule 2 are not
three independent looks: the reader accumulates its reads, so decodes that follow each other count largely the same
votes, and the rule is close to a delay of two decodes. That is why stable wrong votes are not caught. The threshold
5 rests on the three reads of one session, and the 3 in a row on these simulations.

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
- After the Story 10.41 fix (2026-12-07), measured again: the decode rows carry an eighth field, whether the cube is
  unique only by votes, and it is compared too. On the 75 sessions in the repository (the 56 above and the 19
  recorded with the free-order reader) the Kotlin differs from the Python on 0 of 1,366 decodes
  (`replayFreeFace` and `compare_golden.py`), and `python-decodes.jsonl` now holds all 75. On simulated scans: 782
  from the 34 in-repo sources (3 cubes of each of the seven scrambled families, the solved cube and the recording's
  own cube per source; 635 accepted; 9,780 decodes) and 230 from the 10 first-round recordings that can be sources
  (85 accepted; 2,261 decodes): 0 differing decodes in both. The two files are 109 MB and 29 MB and are not in the
  repository; the sample in the build is 0.96 MB, and six of its eight scans hold cubes that are unique only by votes.
  A decode whose cube is unique with votes runs the search a second time without them, stopping at the second cube;
  not measured on a phone.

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
to accept, pass or fail), a second table for the current reader replayed on the PC, a row per session, and the list
of unscorable sessions (no truth entry, `defective`, a mapper-era session, no `decodes.jsonl`) with the reason. Pass
line per device: 0 wrong accepted scans and a median time to accept under 15 s; layer-turned scans have their own row
and count only in the wrong accepted scans. An entry that does not parse fails the run. The details are in the KDoc of
`FreeOrderGate`.

Until Story 10.42 the report also showed what the continuous mapper did offline with the same frames, and the pass
line asked for more scans accepted than the mapper finished. The mapper is removed; that comparison is on record in the
READMEs of `docs/evidence/quick-scan-2026-12/free-order-2026-12-07/` and `free-order-2026-12-07-rerecord/`.

`evaluate.py` skips free-order sessions with a message: it compares with the mapper's recorded `snapshots.jsonl`,
which only mapper-era sessions have.

## Limits

- The rules were tuned on these 53 recordings and on cubes simulated from 36 of them. The simulation tests new cubes,
  not new lighting, devices, cube brands or ways of holding the cube. Fresh recordings are still needed.
- Not zero: 1 wrong in 5,276 simulated scans, and 1 in 854 under stress. Both are legal cubes with wrong face rotations.
- The 4-in-a-row number in step 7 was chosen on this data (3 in a row left 2 wrong).
- The two rules of the Story 10.41 fix are measured on replays only. No recording shows that the scan the Lenovo
  accepted wrong, or the three near-solved scans that now need more decodes, end right when scanning goes on; a
  re-record on both devices has to show it. Wrong votes that are stable and well coloured still pass (2 simulated
  wrong accepts from one doubtful source): the three decodes in a row are not independent, since the reader
  accumulates its reads and consecutive decodes count largely the same votes, so the rule is close to a short delay.
- Legality alone cannot fix face rotations for many nearly solved cubes (`ambiguity.py`); those wait for two-face
  frames. In the simulation 184 of 6,372 runs ended refused for that reason, 122 of them half-turn patterns.
- The 12 synthetic rendered sessions in the repo do not decode (their tours never show white and yellow frontally).
- Times are bounded by how the operator moved the cube for the current screen.
- Starts from recorded face reads, not from pixels: detector, lattice fit and sampler are the app's.
