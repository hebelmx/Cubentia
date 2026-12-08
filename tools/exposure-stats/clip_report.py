"""Report how blown out the stickers were in recorded continuous Quick Scan sessions (GitHub #477).

Per session (a directory holding `manifest.json`, `frames.jsonl` and `snapshots.jsonl`, as the developer build records
it): duration, outcome, committed stickers in the last snapshot, how many of those are wrong against the given net, and
the share of sticker samples with a colour channel at 250 or more, overall and per sticker colour.

A sample is one cell of one observation with a quality above 0. Tracking-only observations carry no colour (the
colour hold while the camera meters on the cube makes them so) and are counted apart, never as samples. A sample's
sticker colour is the cube's, not the camera's, found by matching to a face and quarter turn of the given net. The
observations the mapper tracked as one face over consecutive frames vote together (among that face's four turns once the
mapper named it), so a blown-out frame takes its colours from its neighbours; any other observation is matched alone. What
matches nothing clearly counts in the overall share only ("unassigned").

The net is 54 letters (W Y G B R O) in URFDLB row-major order, white on U and green on F, as in `snapshots.jsonl`.
Only numbers are read from the sessions; their images are never opened. Standard library only.

A session without `snapshots.jsonl` (one read by the free-order reader, Story 10.40) has no mapper state to report: it
is skipped with a message on stderr.

Usage (from the repository root):
    python3 tools/exposure-stats/clip_report.py --net <54 letters> SESSION_OR_PARENT_DIR [...]
"""

from __future__ import annotations

import argparse
import colorsys
import json
import math
import sys
from pathlib import Path

FACES = "URFDLB"
COLORS = "WYGBRO"
CENTRES = "WRGYOB"  # the centre of each face of FACES
CLIPPED = 250
# A single observation takes a face and turn when at least this share of its samples agree with it, and no other agrees
# as well; a tracked run, whose frames vote together, needs this share and this lead over the next best.
MATCH_SHARE = 2 / 3
RUN_SHARE = 0.5
RUN_LEAD = 0.1
# A tracked run ends after this many frames without the face, or when its centre jumps by half its edge length.
RUN_GAP = 3
RUN_JUMP = 0.5


def classify(rgb: list[float]) -> str:
    """A rough colour of one sample, used only to find which face and turn an observation shows."""
    hue, saturation, _ = colorsys.rgb_to_hsv(*(channel / 255 for channel in rgb))
    degrees = hue * 360
    if saturation < 0.25:
        return "W"
    if degrees < 12 or degrees >= 320:
        return "R"
    if degrees < 45:
        return "O"
    if degrees < 80:
        return "Y"
    if degrees < 170:
        return "G"
    return "B"


def turn(cells: list) -> list:
    """Nine row-major cells a quarter turn on."""
    return [cells[(2 - column) * 3 + row] for row in range(3) for column in range(3)]


def turns(face: str) -> list[str]:
    """The four quarter turns of a face's nine letters."""
    result = [list(face)]
    for _ in range(3):
        result.append(turn(result[-1]))
    return ["".join(cells) for cells in result]


def candidates_of(net: str, face: str | None = None) -> list[str]:
    """Every face and turn of the net, or the four turns of one face."""
    starts = [FACES.index(face) * 9] if face else range(0, 54, 9)
    return [candidate for start in starts for candidate in turns(net[start : start + 9])]


def read_samples(observation: dict) -> dict[int, list[float]]:
    """The cells the sampler read: those with a quality above 0."""
    rgbs = observation["cellRgbs"]
    return {
        cell: rgbs[cell * 3 : cell * 3 + 3] for cell, quality in enumerate(observation["cellQualities"]) if quality > 0
    }


def sticker_colors(samples: dict[int, list[float]], net: str) -> dict[int, str] | None:
    """The true colours under one observation's cells, or None when no face and turn matches clearly."""
    seen = {cell: classify(rgb) for cell, rgb in samples.items()}
    scored = sorted(
        ((sum(candidate[cell] == color for cell, color in seen.items()), candidate) for candidate in set(candidates_of(net))),
        reverse=True,
    )
    best, candidate = scored[0]
    if best < MATCH_SHARE * len(seen) or scored[1][0] == best:
        return None
    return {cell: candidate[cell] for cell in seen}


def corners(quad: list[float]) -> list[tuple[float, float]]:
    return [(quad[i], quad[i + 1]) for i in range(0, 8, 2)]


def tracked_as(observation: dict, snapshot: dict) -> tuple[dict, list[int]] | None:
    """The tracked quad that is this observation's, and the observation cell under each of the tracked quad's cells."""
    seen = corners(observation["quad"])
    for tracked in snapshot["trackedQuads"]:
        aligned = corners(tracked["quad"])
        cells = list(range(9))
        for shift in range(4):
            if all(math.dist(aligned[i], seen[(i + shift) % 4]) < 1e-6 for i in range(4)):
                return tracked, cells
            cells = turn_back(cells)
    return None


def turn_back(cells: list[int]) -> list[int]:
    """The cell order after the quad's corners are rolled by one: the new top-left is the old top-right."""
    return turn(turn(turn(cells)))


def tracked_runs(frames: list[dict], snapshots: list[dict]) -> list[dict]:
    """The observations the mapper tracked as one face over consecutive frames, each with its cell order."""
    by_frame = {snapshot["frameIndex"]: snapshot for snapshot in snapshots}
    runs: list[dict] = []
    open_runs: dict[str, dict] = {}
    for frame in frames:
        snapshot = by_frame.get(frame["frameIndex"])
        if snapshot is None:
            continue
        for observation in frame["observations"]:
            match = None if observation.get("trackingOnly") else tracked_as(observation, snapshot)
            if match is None:
                continue
            tracked, cells = match
            points = corners(tracked["quad"])
            centre = (sum(x for x, _ in points) / 4, sum(y for _, y in points) / 4)
            edge = sum(math.dist(points[i], points[(i + 1) % 4]) for i in range(4)) / 4
            run = open_runs.get(tracked["localFace"])
            if (
                run is None
                or frame["frameIndex"] - run["frame"] > RUN_GAP
                or math.dist(centre, run["centre"]) > RUN_JUMP * edge
            ):
                run = {"members": [], "faces": set()}
                runs.append(run)
                open_runs[tracked["localFace"]] = run
            run["frame"] = frame["frameIndex"]
            run["centre"] = centre
            if tracked["face"]:
                run["faces"].add(tracked["face"])
            run["members"].append((observation, cells))
    return runs


def run_colors(run: dict, net: str) -> dict[int, dict[int, str]]:
    """Per member observation (by identity) its true colours, empty when the run's votes name no face and turn clearly."""
    face = next(iter(run["faces"])) if len(run["faces"]) == 1 else None
    options = sorted(set(candidates_of(net, face)))
    votes = [0] * len(options)
    total = 0
    for observation, cells in run["members"]:
        samples = read_samples(observation)
        for aligned, cell in enumerate(cells):
            if cell not in samples:
                continue
            total += 1
            color = classify(samples[cell])
            for index, option in enumerate(options):
                votes[index] += option[aligned] == color
    ranked = sorted(zip(votes, options), reverse=True)
    best, option = ranked[0]
    second = ranked[1][0] if len(ranked) > 1 else 0
    if not total or best < RUN_SHARE * total or best - second < RUN_LEAD * total:
        return {}
    return {
        id(observation): {cell: option[aligned] for aligned, cell in enumerate(cells)}
        for observation, cells in run["members"]
    }


def read_lines(path: Path) -> list[dict]:
    with path.open(encoding="utf-8") as lines:
        return [json.loads(line) for line in lines if line.strip()]


def report(session: Path, net: str) -> dict:
    manifest = json.loads((session / "manifest.json").read_text(encoding="utf-8"))
    frames = read_lines(session / "frames.jsonl")
    snapshots = read_lines(session / "snapshots.jsonl")
    last = snapshots[-1] if snapshots else None
    committed_net = last["net"] if last else "." * 54
    wrong = [
        f"{FACES[i // 9]}{i % 9}" for i, letter in enumerate(committed_net) if letter != "." and letter != net[i]
    ]
    # [clipped, samples] overall, per sticker colour and for the unassigned.
    counts = {key: [0, 0] for key in ("all", *COLORS, "unassigned")}
    tracking_only = 0
    known: dict[int, dict[int, str]] = {}
    for run in tracked_runs(frames, snapshots):
        known.update(run_colors(run, net))
    for frame in frames:
        for observation in frame["observations"]:
            if observation.get("trackingOnly"):
                tracking_only += 1
                continue
            samples = read_samples(observation)
            if not samples:
                continue
            truth = known.get(id(observation)) or sticker_colors(samples, net)
            for cell, rgb in samples.items():
                clipped = max(rgb) >= CLIPPED
                for key in ("all", truth[cell] if truth else "unassigned"):
                    counts[key][0] += clipped
                    counts[key][1] += 1
    return {
        "device": manifest["device"]["model"],
        "build": manifest.get("buildCommit", "unknown")[:8],
        "seconds": manifest["timing"]["durationMs"] / 1000,
        "outcome": manifest["outcome"],
        "stop": manifest.get("stopReason", "-"),
        "committed": last["committedCount"] if last else 0,
        "wrong": wrong,
        "counts": counts,
        "trackingOnly": tracking_only,
    }


def share(count: list[int]) -> str:
    clipped, samples = count
    return f"{100 * clipped / samples:.1f}% of {samples}" if samples else "- of 0"


def render(session: Path, result: dict) -> str:
    wrong = result["wrong"]
    counts = result["counts"]
    lines = [
        f"{session}",
        f"  device={result['device']} build={result['build']}",
        f"  duration={result['seconds']:.1f}s outcome={result['outcome']} stop={result['stop']}",
        f"  committed={result['committed']} wrong={len(wrong)}" + (f" ({','.join(wrong)})" if wrong else ""),
        f"  clipped (a channel >= {CLIPPED}): {share(counts['all'])}",
        "  by sticker colour: " + "; ".join(f"{color} {share(counts[color])}" for color in COLORS),
        f"  unassigned: {share(counts['unassigned'])}; tracking-only observations left out: {result['trackingOnly']}",
    ]
    return "\n".join(lines)


def check_net(net: str) -> str:
    if len(net) != 54 or any(net.count(color) != 9 for color in COLORS):
        raise argparse.ArgumentTypeError("the net needs 54 letters, nine each of W Y G B R O")
    if net[4::9] != CENTRES:
        raise argparse.ArgumentTypeError(f"the net's centres must read {CENTRES} (white on U, green on F)")
    return net


def sessions_under(path: Path) -> list[Path]:
    return sorted(manifest.parent for manifest in path.rglob("manifest.json"))


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--net", required=True, type=check_net, help="the cube's 54 stickers, URFDLB row-major")
    parser.add_argument("paths", nargs="+", type=Path, help="session directories, or directories holding them")
    args = parser.parse_args(argv)
    found = [(path, sessions_under(path)) for path in args.paths]
    empty = [path for path, under in found if not under]
    if empty:
        for path in empty:
            print(f"no session (manifest.json) found: {path}", file=sys.stderr)
        return 1
    sessions = []
    for _, under in found:
        for session in under:
            if (session / "snapshots.jsonl").is_file():
                sessions.append(session)
            else:
                print(f"skipped, no snapshots.jsonl (not a mapper session): {session}", file=sys.stderr)
    if sessions:
        print("\n\n".join(render(session, report(session, args.net)) for session in sessions))
    return 0


if __name__ == "__main__":
    sys.exit(main())
