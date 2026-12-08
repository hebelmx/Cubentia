# Free-order reader: re-record of 2026-12-07 (Story 10.41, second round)

Twenty-eight sessions recorded with the debug build of the fixed reader (commit `f778380b`, free-order reader revision
2) from the Solve tab: 16 on the Lenovo TB128XU and 12 on the Galaxy S24 FE, by one operator, torch off, backlight (the
light used throughout the tests). Each folder holds `manifest.json`, `frames.jsonl` and `decodes.jsonl`; the images
are not in the repository. `truth.json` holds the written scramble of each scan.

**Result: no wrong cube accepted on either device. The Galaxy passes. The Lenovo misses one line of the gate: its median
time to accept is 16.0 s against the limit of 15 s.** PO call 2026-12-07: the Lenovo time is accepted, as the minimal
device; release switches to the free-order reader (Story 10.42).

## How the scans were made

Four cubes (stla, stlb, stka, stkb; see the index README for the ids), each brought to the same state and scanned, for
four states held white on top and green in front: `R`, `R U`, `R U F'`, and `R U F' M2 E2 S2`. The order of the
cubes within a state was not fixed and was not noted, so the manifests say `unknown` for the cube; with the images
(kept outside the repository) each cube can be told from its white centre. The Galaxy was recorded first, in that order
of states; the Lenovo after it, in the reverse order.

The last state is written in `truth.json` as `R U F' R2 L2 U2 D2 F2 B2`: the three slice half turns move the centres,
and with the centres taken as home, as the reader does, they are the same cube as the six outer half turns.

Sessions were matched to the states by device and time of recording: the scans of one state lie together. The operator
did not label the scans. Four scans were not accepted; their state is taken from their place in the order and is not
certain (noted in `truth.json`). The operator missed some cubes: the counts per state are, on the Galaxy, 4, 3, 2 and 3,
and on the Lenovo 3, 5, 4 and 4, counting the unaccepted scans where they were placed.

## Scores

Produced by `./gradlew :core:domain:scoreFreeOrderSessions --args='docs/evidence/quick-scan-2026-12/free-order-2026-12-07-rerecord docs/evidence/quick-scan-2026-12/free-order-2026-12-07-rerecord/truth.json'` (exit 1, for the Lenovo's time).

Sessions found: 28; scored: 28; unscorable: 0.
scoreFreeOrderSessions: the gate fails

### Per device, as recorded on the device

| Device | Scans | Accepted | Wrong accepted | Time to accept, median | min | max | Mapper finished | Mapper wrong | Gate |
|---|---|---|---|---|---|---|---|---|---|
| Lenovo TB128XU | 16 | 14 | 0 | 16.0 s | 6.9 s | 41.3 s | 1 | 0 | FAIL: median 16.0 s, not under 15 s |
| SM-S721U1 | 12 | 10 | 0 | 9.7 s | 6.2 s | 21.8 s | 1 | 0 | PASS |

Pass line per device: 0 wrong accepted scans (layer-turned scans included), more scans accepted than the mapper finishes, and a median time to accept under 15 s; the last two on the scans without a turned layer.

- Truth is the written scramble applied to the solved cube (white on top, green in front). A layer-turned scan is right as the cube before or after the turn.
- Time to accept is sensor time from the first frame with a face read to the accepting frame; the time before the cube is in view does not count.
- The mapper columns are an offline replay of the same recorded face reads, not the mapper running live with its own cues. Inexact: the recording lacks frames the device read.

### Per device, the current reader replayed on the PC (not a device result)

| Device | Scans | Accepted right | Accepted wrong | Not accepted within the recording | Time to accept, median | min | max |
|---|---|---|---|---|---|---|---|
| Lenovo TB128XU | 16 | 14 | 0 | 2 | 16.0 s | 6.9 s | 41.3 s |
| SM-S721U1 | 12 | 10 | 0 | 2 | 9.7 s | 6.2 s | 21.8 s |

- The reader of this build (revision 2) fed the recorded frames as the device fed its reader. The pass line above does not use these numbers.
- A recording ends when the device's reader accepted. A reader that needs more decodes shows as not accepted within the recording; what it does when scanning goes on is not in the recording.

### Per session

| Session | Device | Cube | Lighting | Tags | Scramble | Turn | Reader, on the device | Time to accept | Current reader, PC replay | Mapper, same frames | Replay check |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `20261207-181527-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R | - | not accepted | - | not accepted within the recording | not finished (PARTIAL) | 0 differing of 25 decodes |
| `20261207-181600-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R | - | accepted, right | 12.4 s | accepted, right, 12.4 s | not finished (LOST_TRACKING) | 0 differing of 13 decodes |
| `20261207-181630-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R | - | accepted, right | 9.4 s | accepted, right, 9.4 s | not finished (PARTIAL) | 0 differing of 10 decodes |
| `20261207-181653-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R | - | accepted, right | 9.7 s | accepted, right, 9.7 s | finished, right | 0 differing of 10 decodes |
| `20261207-181733-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U | - | accepted, right | 9.6 s | accepted, right, 9.6 s | not finished (PARTIAL) | 0 differing of 10 decodes |
| `20261207-181753-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U | - | accepted, right | 9.7 s | accepted, right, 9.7 s | not finished (PARTIAL) | 0 differing of 10 decodes |
| `20261207-181817-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U | - | accepted, right | 21.8 s | accepted, right, 21.8 s | not finished (PARTIAL) | 0 differing of 22 decodes |
| `20261207-181921-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U F' | - | accepted, right | 6.2 s | accepted, right, 6.2 s | not finished (PARTIAL) | 0 differing of 7 decodes |
| `20261207-182022-sm-s721u1` | SM-S721U1 | unknown | unknown | near-solved | R U F' | - | not accepted | - | not accepted within the recording | not finished (PARTIAL) | 0 differing of 23 decodes |
| `20261207-182445-sm-s721u1` | SM-S721U1 | unknown | unknown | - | R U F' R2 L2 U2 D2 F2 B2 | - | accepted, right | 9.3 s | accepted, right, 9.3 s | not finished (PARTIAL) | 0 differing of 10 decodes |
| `20261207-182510-sm-s721u1` | SM-S721U1 | unknown | unknown | - | R U F' R2 L2 U2 D2 F2 B2 | - | accepted, right | 7.4 s | accepted, right, 7.4 s | not finished (PARTIAL) | 0 differing of 8 decodes |
| `20261207-182529-sm-s721u1` | SM-S721U1 | unknown | unknown | - | R U F' R2 L2 U2 D2 F2 B2 | - | accepted, right | 9.7 s | accepted, right, 9.7 s | not finished (PARTIAL) | 0 differing of 10 decodes |
| `20261207-182655-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | - | R U F' R2 L2 U2 D2 F2 B2 | - | accepted, right | 9.8 s | accepted, right, 9.8 s | not finished (PARTIAL) | 0 differing of 10 decodes |
| `20261207-182752-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | - | R U F' R2 L2 U2 D2 F2 B2 | - | accepted, right | 20.2 s | accepted, right, 20.2 s | not finished (PARTIAL) | 0 differing of 20 decodes |
| `20261207-182831-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | - | R U F' R2 L2 U2 D2 F2 B2 | - | accepted, right | 6.9 s | accepted, right, 6.9 s | not finished (PARTIAL) | 0 differing of 7 decodes |
| `20261207-182851-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | - | R U F' R2 L2 U2 D2 F2 B2 | - | accepted, right | 9.6 s | accepted, right, 9.6 s | not finished (PARTIAL) | 0 differing of 10 decodes |
| `20261207-183109-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U F' | - | accepted, right | 12.9 s | accepted, right, 12.9 s | not finished (PARTIAL) | 0 differing of 13 decodes |
| `20261207-183139-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U F' | - | accepted, right | 41.3 s | accepted, right, 41.3 s | finished, right | 0 differing of 41 decodes |
| `20261207-183235-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U F' | - | accepted, right | 10.8 s | accepted, right, 10.8 s | not finished (PARTIAL) | 0 differing of 11 decodes |
| `20261207-183300-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U F' | - | accepted, right | 8.6 s | accepted, right, 8.6 s | not finished (PARTIAL) | 0 differing of 9 decodes |
| `20261207-183356-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U | - | not accepted | - | not accepted within the recording | not finished (PARTIAL) | 0 differing of 40 decodes |
| `20261207-183440-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U | - | accepted, right | 16.9 s | accepted, right, 16.9 s | not finished (PARTIAL) | 0 differing of 17 decodes |
| `20261207-183508-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U | - | accepted, right | 17.9 s | accepted, right, 17.9 s | not finished (PARTIAL) | 0 differing of 18 decodes |
| `20261207-183541-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U | - | accepted, right | 24.9 s | accepted, right, 24.9 s | not finished (PARTIAL) | 0 differing of 25 decodes |
| `20261207-183617-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R U | - | accepted, right | 18.5 s | accepted, right, 18.5 s | not finished (PARTIAL) | 0 differing of 16 decodes |
| `20261207-183704-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R | - | not accepted | - | not accepted within the recording | not finished (PARTIAL) | 0 differing of 36 decodes |
| `20261207-183805-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R | - | accepted, right | 22.9 s | accepted, right, 22.9 s | not finished (PARTIAL) | 0 differing of 23 decodes |
| `20261207-183841-lenovo-tb128xu` | Lenovo TB128XU | unknown | unknown | near-solved | R | - | accepted, right | 15.2 s | accepted, right, 15.2 s | not finished (PARTIAL) | 0 differing of 15 decodes |

### Unscorable sessions (in no count)

None.

**Gate: FAIL (Lenovo TB128XU)**

## What the round shows

- **No wrong accept.** 24 accepted scans, all the written cube; 21 of the 28 scans are cubes one to three moves from
  solved, the family where the first round accepted a mirror cube. The `R` state was accepted right on both devices
  (Lenovo 2 of 3, Galaxy 3 of 4).
- **The Lenovo is slow where votes decide.** Its `R` and `R U` scans took 15.2 to 24.9 s; the last state, which needs
  no votes, took 6.9 to 9.8 s in three of four scans. The simulation had put the cost of the fix at about 2 s on the
  median; on the Lenovo it is more.
- **Four scans were not accepted** (two per device). All four ran to the recorder's limit of 600 frames with no legal
  cube on any decode with six faces: some sticker was read wrong throughout. That is not the vote rule.
- **The replay check is exact** on all 28: the reader of the repository gives the decodes the devices recorded.

## Limits

- The round answers the first round's failure; it is not a full round by the story's counts: no scan with a layer
  turned, no new lighting, and the cube is not known per scan.
- The scrambles were assigned by the order of recording, checked against the operator's statement that every finished
  scan showed the written cube. An accepted cube that was none of the four states would have stood out; none did.
- Time to accept on the Lenovo is over the story's limit. The PO accepted it; it is not met.
- Whether the four unaccepted scans would have finished with more time is not in the recordings.
