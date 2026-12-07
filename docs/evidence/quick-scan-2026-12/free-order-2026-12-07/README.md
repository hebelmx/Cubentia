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
