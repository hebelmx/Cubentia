# Free-order reader: device recordings of 2026-12-07 (Story 10.41, first round)

Nineteen sessions recorded with the debug build (commit `cf1b5858`, free-order reader) from the Solve tab: 8 on the
Lenovo TB128XU and 11 on the Galaxy S24 FE, in two batches by one operator, torch off. Batch 1 (14 sessions): cube stla
(the stickerless GAN), usual office light. Batch 2 (5 sessions): cube stkb (stickered, no logo), low light. Each folder holds `manifest.json`, `frames.jsonl` and `decodes.jsonl`; the images are not in the
repository. `truth.json` holds the written scramble of each scan.

**Result: the gate fails.** The Lenovo accepted one wrong cube, and the round is incomplete (see Limits).

## How the scans were made

The cube started solved and moves were added step by step, held white on top and green in front:
`R`, then `U`, then `F'`, then `L2 D B' R2 U' F2 L' D2 B R'`, then `U2 F D' L B2 R F' U L' D`. Each state was
scanned on both devices. Then one scan per device with a layer turned during the scan (Lenovo `U`, Galaxy `D`).

Batch 2 is one state, the checkerboard (`U2 D2 R2 L2 F2 B2`), scanned twice on the Lenovo and three times on the
Galaxy in low light. The pattern is the same in every orientation of the cube, so its truth does not depend on how the
cube was held.

Sessions were matched to the steps by device and time of recording. The operator was not sure how many recordings
were made at the third step on the Galaxy (three sessions lie there; all three are scored against `R U F'`).

## Scores

Produced by `./gradlew :core:domain:scoreFreeOrderSessions --args='docs/evidence/quick-scan-2026-12/free-order-2026-12-07 docs/evidence/quick-scan-2026-12/free-order-2026-12-07/truth.json'` (exit 1).

Sessions found: 19; scored: 18; unscorable: 1.

### Per device

| Device | Scans | Accepted | Wrong accepted | Time to accept, median | min | max | Mapper finished | Mapper wrong | Gate |
|---|---|---|---|---|---|---|---|---|---|
| Lenovo TB128XU | 7 | 7 | 1 | 10.8 s | 8.8 s | 45.4 s | 0 | 0 | FAIL: 1 wrong accepted |
| Lenovo TB128XU, layer turned | 1 | 1 | 0 | 11.6 s | 11.6 s | 11.6 s | 0 | 0 | counts in wrong accepted only |
| SM-S721U1 | 10 | 9 | 0 | 10.8 s | 7.6 s | 19.7 s | 2 | 0 | PASS |

Pass line per device: 0 wrong accepted scans (layer-turned scans included), more scans accepted than the mapper finishes, and a median time to accept under 15 s; the last two on the scans without a turned layer.

- Truth is the written scramble applied to the solved cube (white on top, green in front). A layer-turned scan is right as the cube before or after the turn.
- Time to accept is sensor time from the first frame with a face read to the accepting frame; the time before the cube is in view does not count.
- The mapper columns are an offline replay of the same recorded face reads, not the mapper running live with its own cues. Inexact: the recording lacks frames the device read.

### Wrong accepted scans

- `20261207-124558-lenovo-tb128xu` (Lenovo TB128XU): accepted `GWWGWWGWWRRRRRRRRRYGGYGGYGGBYYBYYBYYOOOOOOOOOBBWBBWBBW`, truth `WWGWWGWWGRRRRRRRRRGGYGGYGGYYYBYYBYYBOOOOOOOOOWBBWBBWBB`

### Per session

| Session | Device | Cube | Lighting | Tags | Scramble | Turn | Reader | Time to accept | Mapper, same frames | Replay check |
|---|---|---|---|---|---|---|---|---|---|---|
| `20261207-124439-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R | - | accepted, right | 19.7 s | not finished (PARTIAL) | 0 differing of 20 decodes |
| `20261207-124558-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R | - | accepted, WRONG | 28.0 s | not finished (PARTIAL) | 0 differing of 28 decodes |
| `20261207-124704-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U | - | accepted, right | 8.8 s | not finished (PARTIAL) | 0 differing of 9 decodes |
| `20261207-124749-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U | - | accepted, right | 8.3 s | finished, right | 0 differing of 9 decodes |
| `20261207-124846-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U F' | - | accepted, right | 10.8 s | not finished (PARTIAL) | 0 differing of 11 decodes |
| `20261207-124915-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U F' | - | not accepted | - | not finished (PARTIAL) | 0 differing of 25 decodes |
| `20261207-124954-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U F' | - | accepted, right | 10.5 s | not finished (PARTIAL) | 0 differing of 11 decodes |
| `20261207-125031-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U F' | - | accepted, right | 12.8 s | finished, right | 0 differing of 13 decodes |
| `20261207-125159-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | - | R U F' L2 D B' R2 U' F2 L' D2 B R' | - | accepted, right | 10.5 s | not finished (PARTIAL) | 0 differing of 11 decodes |
| `20261207-125256-sm-s721u1` | SM-S721U1 | unknown | unknown | - | R U F' L2 D B' R2 U' F2 L' D2 B R' | - | accepted, right | 8.3 s | not finished (PARTIAL) | 0 differing of 9 decodes |
| `20261207-125351-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | - | R U F' L2 D B' R2 U' F2 L' D2 B R' U2 F D' L B2 R F' U L' D | - | accepted, right | 8.9 s | not finished (PARTIAL) | 0 differing of 9 decodes |
| `20261207-125421-sm-s721u1` | SM-S721U1 | unknown | unknown | - | R U F' L2 D B' R2 U' F2 L' D2 B R' U2 F D' L B2 R F' U L' D | - | accepted, right | 7.6 s | not finished (PARTIAL) | 0 differing of 8 decodes |
| `20261207-125542-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | layer-turned | R U F' L2 D B' R2 U' F2 L' D2 B R' U2 F D' L B2 R F' U L' D | U | accepted, right | 11.6 s | not finished (PARTIAL) | 0 differing of 12 decodes |
| `20261207-130953-sm-s721u1` | SM-S721U1 | unknown | unknown | new-lighting | U2 D2 R2 L2 F2 B2 | - | accepted, right | 11.8 s | not finished (PARTIAL) | 0 differing of 12 decodes |
| `20261207-131030-sm-s721u1` | SM-S721U1 | unknown | unknown | new-lighting | U2 D2 R2 L2 F2 B2 | - | accepted, right | 10.8 s | not finished (PARTIAL) | 0 differing of 11 decodes |
| `20261207-131119-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | new-lighting | U2 D2 R2 L2 F2 B2 | - | accepted, right | 11.7 s | not finished (PARTIAL) | 0 differing of 12 decodes |
| `20261207-131211-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | new-lighting | U2 D2 R2 L2 F2 B2 | - | accepted, right | 45.4 s | not finished (PARTIAL) | 0 differing of 45 decodes |
| `20261207-131354-sm-s721u1` | SM-S721U1 | unknown | unknown | new-lighting | U2 D2 R2 L2 F2 B2 | - | accepted, right | 12.5 s | not finished (PARTIAL) | 0 differing of 13 decodes |

### Unscorable sessions (in no count)

- `20261207-125626-sm-s721u1` (SM-S721U1): no truth entry

**Gate: FAIL (Lenovo TB128XU)**


FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':core:domain:scoreFreeOrderSessions' (registered in build file 'core/domain/build.gradle.kts').
> Process 'command '/home/abelbriones/.jdks/jdk-17.0.21+9/bin/java'' finished with non-zero exit value 1

* Try:
> Run with --stacktrace option to get the stack trace.
> Run with --info or --debug option to get more log output.
> Run with --scan to get full insights from a Build Scan (powered by Develocity).
> Get more help at https://help.gradle.org.

BUILD FAILED in 3s

## The wrong accepted scan

`20261207-124558-lenovo-tb128xu`, the cube one move from solved (`R`). Every face was read correctly, but the cube
was assembled as its mirror: the odd columns lie on the orange side, not the red side (the cube `L'`). Two legal
cubes fit these stickers. Six decodes in a row (frames 322 to 390) reported two candidates and did not accept; the
decode at frame 404 reported one fixed face and one candidate, the wrong one, and accepted. A single two-face vote
settled a mirror pair the wrong way. The Galaxy read the same cube right (19.7 s); the Lenovo read `R U` and
`R U F'` right.

## The session without truth

`20261207-125626-sm-s721u1`, the Galaxy scan with a layer turned. The sheet said `D`. The operator made this turn
twice, once in the wrong direction, and does not know which one was recorded. The accepted cube equals the cube
before the turn with `D'` applied. It is left without a truth entry and is in no count.

## Limits

- The story asks for at least 10 scans per device; this round has 8 scored on the Lenovo (7 plain, 1 turned layer) and
  10 on the Galaxy. New lighting: 2 scans on the Lenovo and 3 on the Galaxy, all of one state (the story asks for 3 per
  device). No new cube brand: both cubes were used in earlier recordings. One turned-layer scan with known truth, on
  the Lenovo (the story asks for 2 per device). The operator could not record more.
- The second Lenovo checkerboard scan took 45.4 s (45 decodes) before it accepted the right cube.
- Three of the five plain states are one to three moves from solved, the hardest case for this reader.
- The mapper columns are an offline replay of the same face reads, not the mapper running live with its own cues.
- The manifests say cube and lighting `unknown`; they were not set on the device.

## Fix round, 2026-12-07: replayed on the PC, nothing recorded again

After the PO's call (fix and re-record) the reader got two rules, in the Python reference and the Kotlin reader alike
(`spec-10-41-fix-mirror-pair-accept.md`; method and all measurements in `tools/quick-scan-freeface-spike/README.md`):

1. A two-face frame votes on how two faces touch only when both of its reads are clearly coloured (colour margin of
   the read at least 5). The three votes that settled the mirror cube had margins -0.4, -0.6 and -1.2: dark reads of
   the orange face, between red and orange, taken for the red face.
2. A cube that is the only one that fits only because of such votes (without them more than one legal cube fits) is
   accepted when the same cube has come out of 3 decodes in a row. Before, one decode was enough.

**Every number in this section is a replay on the PC of the frames recorded above. None is a device result, and the
device gate is not passed by it: that needs the re-record.** The sessions, their `decodes.jsonl` and the Scores
section above are as recorded with the first reader (reader revision 1; the fixed reader is revision 2 and writes its
revision into the manifest of what it records).

### The 18 scored recordings through the fixed reader (PC replay)

The two tables below are pasted as the tool printed them on 2026-12-07 (the same command as above, exit 1 because
the device result is unchanged; sections "Per device, the current reader replayed on the PC" and "Per session" of
its report). The frames are fed as the device fed its reader, through the Kotlin reader of this build. The Python
reference gives the same result on every session (and the same decodes: 0 differing of 1,366 on the 75 sessions in
the repository). In the per-session table the columns "Reader, on the device" and "Time to accept" are device
results, "Current reader, PC replay" and "Mapper, same frames" are PC replays, and "Replay check" compares the
decodes recorded on the device with the replay.

| Device | Scans | Accepted right | Accepted wrong | Not accepted within the recording | Time to accept, median | min | max |
|---|---|---|---|---|---|---|---|
| Lenovo TB128XU | 7 | 5 | 0 | 2 | 10.8 s | 8.9 s | 45.4 s |
| Lenovo TB128XU, layer turned | 1 | 1 | 0 | 0 | 11.6 s | 11.6 s | 11.6 s |
| SM-S721U1 | 10 | 7 | 0 | 3 | 10.8 s | 7.6 s | 12.8 s |

- The reader of this build (revision 2) fed the recorded frames as the device fed its reader. The pass line above does not use these numbers.
- A recording ends when the device's reader accepted. A reader that needs more decodes shows as not accepted within the recording; what it does when scanning goes on is not in the recording.

| Session | Device | Cube | Lighting | Tags | Scramble | Turn | Reader, on the device | Time to accept | Current reader, PC replay | Mapper, same frames | Replay check |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `20261207-124439-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R | - | accepted, right | 19.7 s | not accepted within the recording | not finished (PARTIAL) | 8 differing of 20 decodes (expected to differ: recorded with reader revision 1, replayed with 2) |
| `20261207-124558-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R | - | accepted, WRONG | 28.0 s | not accepted within the recording | not finished (PARTIAL) | 3 differing of 28 decodes (expected to differ: recorded with reader revision 1, replayed with 2) |
| `20261207-124704-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U | - | accepted, right | 8.8 s | not accepted within the recording | not finished (PARTIAL) | 1 differing of 9 decodes (expected to differ: recorded with reader revision 1, replayed with 2) |
| `20261207-124749-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U | - | accepted, right | 8.3 s | not accepted within the recording | finished, right | 1 differing of 9 decodes (expected to differ: recorded with reader revision 1, replayed with 2) |
| `20261207-124846-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U F' | - | accepted, right | 10.8 s | accepted, right, 10.8 s | not finished (PARTIAL) | 0 differing of 11 decodes (recorded with reader revision 1; replays the same with 2) |
| `20261207-124915-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U F' | - | not accepted | - | not accepted within the recording | not finished (PARTIAL) | 0 differing of 25 decodes (recorded with reader revision 1; replays the same with 2) |
| `20261207-124954-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U F' | - | accepted, right | 10.5 s | accepted, right, 10.5 s | not finished (PARTIAL) | 1 differing of 11 decodes (expected to differ: recorded with reader revision 1, replayed with 2) |
| `20261207-125031-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U F' | - | accepted, right | 12.8 s | accepted, right, 12.8 s | finished, right | 0 differing of 13 decodes (recorded with reader revision 1; replays the same with 2) |
| `20261207-125159-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | - | R U F' L2 D B' R2 U' F2 L' D2 B R' | - | accepted, right | 10.5 s | accepted, right, 10.5 s | not finished (PARTIAL) | 0 differing of 11 decodes (recorded with reader revision 1; replays the same with 2) |
| `20261207-125256-sm-s721u1` | SM-S721U1 | unknown | unknown | - | R U F' L2 D B' R2 U' F2 L' D2 B R' | - | accepted, right | 8.3 s | accepted, right, 8.3 s | not finished (PARTIAL) | 0 differing of 9 decodes (recorded with reader revision 1; replays the same with 2) |
| `20261207-125351-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | - | R U F' L2 D B' R2 U' F2 L' D2 B R' U2 F D' L B2 R F' U L' D | - | accepted, right | 8.9 s | accepted, right, 8.9 s | not finished (PARTIAL) | 0 differing of 9 decodes (recorded with reader revision 1; replays the same with 2) |
| `20261207-125421-sm-s721u1` | SM-S721U1 | unknown | unknown | - | R U F' L2 D B' R2 U' F2 L' D2 B R' U2 F D' L B2 R F' U L' D | - | accepted, right | 7.6 s | accepted, right, 7.6 s | not finished (PARTIAL) | 0 differing of 8 decodes (recorded with reader revision 1; replays the same with 2) |
| `20261207-125542-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | layer-turned | R U F' L2 D B' R2 U' F2 L' D2 B R' U2 F D' L B2 R F' U L' D | U | accepted, right | 11.6 s | accepted, right, 11.6 s | not finished (PARTIAL) | 0 differing of 12 decodes (recorded with reader revision 1; replays the same with 2) |
| `20261207-130953-sm-s721u1` | SM-S721U1 | unknown | unknown | new-lighting | U2 D2 R2 L2 F2 B2 | - | accepted, right | 11.8 s | accepted, right, 11.8 s | not finished (PARTIAL) | 1 differing of 12 decodes (expected to differ: recorded with reader revision 1, replayed with 2) |
| `20261207-131030-sm-s721u1` | SM-S721U1 | unknown | unknown | new-lighting | U2 D2 R2 L2 F2 B2 | - | accepted, right | 10.8 s | accepted, right, 10.8 s | not finished (PARTIAL) | 0 differing of 11 decodes (recorded with reader revision 1; replays the same with 2) |
| `20261207-131119-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | new-lighting | U2 D2 R2 L2 F2 B2 | - | accepted, right | 11.7 s | accepted, right, 11.7 s | not finished (PARTIAL) | 0 differing of 12 decodes (recorded with reader revision 1; replays the same with 2) |
| `20261207-131211-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | new-lighting | U2 D2 R2 L2 F2 B2 | - | accepted, right | 45.4 s | accepted, right, 45.4 s | not finished (PARTIAL) | 19 differing of 45 decodes (expected to differ: recorded with reader revision 1, replayed with 2) |
| `20261207-131354-sm-s721u1` | SM-S721U1 | unknown | unknown | new-lighting | U2 D2 R2 L2 F2 B2 | - | accepted, right | 12.5 s | accepted, right, 12.5 s | not finished (PARTIAL) | 0 differing of 13 decodes (recorded with reader revision 1; replays the same with 2) |

Summed over both devices (not printed by the tool):

| | Accepted right | Accepted wrong | Not accepted |
|---|---|---|---|
| Recorded on the devices, first reader (device result) | 16 | 1 | 1 |
| Fixed reader on the same frames (PC replay) | 13 | 0 | 5 within the recording |

- `20261207-124558-lenovo-tb128xu`, the wrong accept: not accepted at any frame. On its last frame both cubes still
  fit (2 candidates, no face fixed).
- Three scans the devices accepted right are not accepted within their recording: `124439` (Galaxy, `R`), `124704`
  (Lenovo, `R U`) and `124749` (Galaxy, `R U`). Each ends on its first decode that is unique by votes; the fixed
  reader wants two more of the same, and the recording ends where the device accepted.
- `124915` was not accepted on the device and is not accepted in the replay.
- The other 13 are accepted at the same frame, with the same cube, as on the device.
- The session without truth (`125626`) decodes and accepts as recorded; it stays in no count.
- The last column compares the recorded decodes with the replay. Seven sessions differ, as expected since the reader
  changed: mostly in the number of faces fixed by votes, and in the accept of the four scans above. The other eleven
  replay the same.

### The simulated cost (PC)

Cubes simulated from the 34 older recordings in the repository that can be sources (`resynth.py`; 25 cubes per family
per source, the same cubes and seeds before and after the fix):

| Cube family | Runs | Accepted before | after | Wrong before | after | Median time before | after |
|---|---|---|---|---|---|---|---|
| 1 to 3 moves from solved | 850 | 715 | 639 | 0 | 0 | 8.9 s | 11.0 s |
| U and D turns only | 850 | 718 | 627 | 0 | 0 | 8.9 s | 11.2 s |
| Half turns only | 850 | 546 | 488 | 0 | 0 | 11.6 s | 13.5 s |
| 4 to 6 moves from solved | 850 | 751 | 732 | 0 | 0 | 8.8 s | 8.9 s |
| Random scramble | 850 | 743 | 743 | 0 | 0 | 8.8 s | 8.8 s |
| All nine families | 6,018 | 5,077 | 4,825 | 1 | 1 | 8.8 s | 9.7 s |

- Near-solved cubes pay: about one accept in ten is lost within the length of the recording, and most of the others
  come two decodes (2.1 s in the median) later. Random scrambles lose no accept (one of 743 is 2.2 s later).
- Wrong accepts do not rise. The one in 6,018 is known from before and has no face fixed by votes.
- On a second set (680 runs, U and D turns and half turns) the first reader had 3 wrong accepts; rule 1 alone keeps
  all 3, rule 2 removes them.
- With the first-round recordings as sources (10 recordings, 250 near-solved cubes): 60 accepted with 3 wrong before,
  47 accepted with 2 wrong after. All of them come from `124915` as source, the scan the device did not accept and
  whose truth is in doubt (see "How the scans were made"). Without it: 0 wrong before and after (47 and 35 accepted
  of 225).
- The 56 older recordings in the repository: the same 33 accepted at the same frames; 37 of 1,088 decodes differ, only
  in the number of faces fixed by votes (9 sessions, listed in the tool's README).

### What is not proven

- That the scan the Lenovo accepted wrong ends right, or ends at all, when scanning goes on. The replay only shows
  that the fixed reader does not accept the mirror on the recorded frames.
- That the three near-solved scans that now need more decodes are accepted right two or more decodes later.
- That the median time to accept stays under 15 s on the devices with near-solved cubes, which now take about 2 s
  longer.
- Wrong votes that are stable and well coloured are not covered: two simulated wrong accepts remain (from the
  doubtful source). The threshold 5 rests on three reads of this one session. The three decodes are not three
  independent looks: the reader accumulates its reads, so decodes that follow each other count largely the same
  votes, and the rule is close to a delay of two decodes. That is why wrong votes that stay are not caught by it.
- What rule 1 adds beyond rule 2 is not shown by any table here: rule 2 alone gives the same counts. With rule 2
  alone the wrong vote of the failing recording stands (3 of 4), and the mirror cube would be accepted two decodes
  later if the same votes held; rule 1 removes those votes. Neither continuation is in a recording.
- Rule 1 does not sort right votes from wrong ones. Earlier in the failing recording (frame 132, a decode with no
  legal cube before and after the fix) it drops the three right votes for the white face and keeps three wrong ones,
  which then fix white the mirror's way for that decode; the votes are gone again by frame 221.
- The decode time on the devices with the second search (run when votes make a cube unique) is not measured.

Next: a short re-record on both devices, near-solved cubes first; then the PO's call for Story 10.41.
