#!/usr/bin/env python3
"""Copy a recorded continuous Quick Scan session into the repository, and gate what is committed (GH #498).

    python3 tools/continuous-session-copy.py copy SESSION_DIR DEST_PARENT [--without-images]
    python3 tools/continuous-session-copy.py check [--root DIR]

A recording keeps the exact detector input on the operator's machine, area outside the camera preview included.
`copy` writes DEST_PARENT/<session>/ with every image blanked (black) outside the preview region its frame recorded,
and marks the manifest `imagesBlankedOutsidePreview`. It refuses the images when that cannot be done safely (no
recorded region, e.g. an old recording; an unreadable or unexpected image); `--without-images` then copies the numbers
only. The source is never modified.

`check` fails when a session in the repository holds an image without a region, with a pixel outside it, without the
blanked mark, with regions that no longer match the digest `copy` wrote, or any file the format does not name; and when a
file outside a session is a session image by name or by content (a 256 x 256 RGB PNG, whatever its name). It lists the
repository with git and refuses to guess when git fails inside a work tree. Standard library only.

Limits (GH #498): the gate sees files, not intent. The region digest proves the regions are the ones the copy blanked by,
not that the recording's regions were true: a region edited on the device copy before `copy` runs, or frames and digest
edited together, still pass. An image re-encoded to another format or size is not recognised outside a session.
"""

import argparse
import hashlib
import json
import re
import shutil
import struct
import subprocess
import sys
import zlib
from pathlib import Path

SIZE = 256
BLANKED = "imagesBlankedOutsidePreview"
# GH #498 gate limits: the digest of the regions the copy blanked by, so a region edited afterwards fails the gate.
REGIONS = "blankedRegionsSha256"
MANIFEST, FRAMES, SNAPSHOTS, LABELS, IMAGES = "manifest.json", "frames.jsonl", "snapshots.jsonl", "labels.json", "images"
# Story 10.40: what the free-order reader decoded; such a session has it instead of snapshots.jsonl.
DECODES = "decodes.jsonl"
IMAGE_NAME = re.compile(r"images/frame-[0-9]{5,}\.png")
STRAY_NAME = re.compile(r"frame-[0-9]{5,}\.[A-Za-z0-9]+")
TEXT_SUFFIXES = {".json", ".jsonl", ".md"}
FIXTURES = "Fixtures/continuous/"
SIGNATURE = b"\x89PNG\r\n\x1a\n"
ROW = SIZE * 3


class Refused(Exception):
    """Why a session or an image cannot be accepted."""


def read_png(data: bytes, strict: bool) -> bytearray:
    """The packed RGB of a 256 x 256 8-bit RGB PNG. `strict` (committed files) also refuses any extra chunk."""
    if data[:8] != SIGNATURE:
        raise Refused("not a PNG")
    at, chunks, compressed = 8, [], bytearray()
    while True:
        if at + 12 > len(data):
            raise Refused("truncated PNG")
        length = struct.unpack(">I", data[at : at + 4])[0]
        kind = data[at + 4 : at + 8]
        body = data[at + 8 : at + 8 + length]
        if len(body) != length or at + 12 + length > len(data):
            raise Refused("truncated PNG")
        if zlib.crc32(kind + body) != struct.unpack(">I", data[at + 8 + length : at + 12 + length])[0]:
            raise Refused("PNG checksum mismatch")
        chunks.append((kind, body))
        if kind == b"IDAT":
            compressed += body
        at += 12 + length
        if kind == b"IEND":
            break
    kinds = [kind for kind, _ in chunks]
    if strict:
        if at != len(data) or chunks[-1][1] or kinds != [b"IHDR"] + [b"IDAT"] * (len(kinds) - 2) + [b"IEND"]:
            raise Refused("PNG carries data besides its pixels")
    if kinds[0] != b"IHDR" or chunks[0][1] != struct.pack(">IIBBBBB", SIZE, SIZE, 8, 2, 0, 0, 0):
        raise Refused(f"not a {SIZE} x {SIZE} 8-bit RGB non-interlaced PNG")
    expected = SIZE * (ROW + 1)
    inflater = zlib.decompressobj()
    try:
        raw = inflater.decompress(bytes(compressed), expected + 1)
    except zlib.error as e:
        raise Refused(f"bad PNG data: {e}") from e
    if len(raw) != expected or not inflater.eof or (strict and inflater.unused_data):
        raise Refused("PNG data does not match its size")
    return unfilter(raw)


def unfilter(raw: bytes) -> bytearray:
    out = bytearray(SIZE * ROW)
    previous = bytes(ROW)
    for y in range(SIZE):
        start = y * (ROW + 1)
        kind = raw[start]
        row = bytearray(raw[start + 1 : start + 1 + ROW])
        if kind > 4:
            raise Refused("unknown PNG filter")
        if kind:
            for i in range(ROW):
                a = row[i - 3] if i >= 3 else 0
                b = previous[i]
                c = previous[i - 3] if i >= 3 else 0
                if kind == 1:
                    add = a
                elif kind == 2:
                    add = b
                elif kind == 3:
                    add = (a + b) // 2
                else:
                    p = a + b - c
                    pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                    add = a if pa <= pb and pa <= pc else (b if pb <= pc else c)
                row[i] = (row[i] + add) & 0xFF
        out[y * ROW : (y + 1) * ROW] = row
        previous = row
    return out


def write_png(rgb: bytes) -> bytes:
    """A PNG of `rgb` holding nothing but its pixels."""

    def chunk(kind: bytes, body: bytes) -> bytes:
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))

    raw = b"".join(b"\x00" + bytes(rgb[y * ROW : (y + 1) * ROW]) for y in range(SIZE))
    header = struct.pack(">IIBBBBB", SIZE, SIZE, 8, 2, 0, 0, 0)
    return SIGNATURE + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")


def region_of(frame: dict) -> tuple[int, int, int, int]:
    region = frame.get("preview")
    if not isinstance(region, dict):
        raise Refused("no recorded preview region")
    values = [region.get(key) for key in ("left", "top", "right", "bottom")]
    if not all(type(v) is int for v in values):
        raise Refused("preview region is not four integers")
    left, top, right, bottom = values
    if not (0 <= left <= right <= SIZE and 0 <= top <= bottom <= SIZE):
        raise Refused("preview region is outside the image")
    return left, top, right, bottom


def regions_digest(named: dict[str, dict]) -> str:
    """SHA-256 of every image name with its preview region, in name order, as the copy recorded them."""
    entries = [[name, *region_of(frame)] for name, frame in sorted(named.items())]
    return hashlib.sha256(json.dumps(entries, separators=(",", ":")).encode("utf-8")).hexdigest()


def is_session_png(path: Path) -> bool:
    """True when `path` starts like a session image: a PNG whose header says 256 x 256, 8-bit RGB."""
    try:
        with path.open("rb") as stream:
            head = stream.read(33)
    except OSError:
        return False
    return (
        len(head) == 33
        and head[:8] == SIGNATURE
        and head[12:16] == b"IHDR"
        and head[16:29] == struct.pack(">IIBBBBB", SIZE, SIZE, 8, 2, 0, 0, 0)
    )


def blank(rgb: bytearray, region: tuple[int, int, int, int]) -> bytearray:
    left, top, right, bottom = region
    out = bytearray(len(rgb))
    for y in range(top, bottom):
        out[y * ROW + left * 3 : y * ROW + right * 3] = rgb[y * ROW + left * 3 : y * ROW + right * 3]
    return out


def read_frames(path: Path) -> list[dict]:
    frames = []
    for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip():
            continue
        try:
            frame = json.loads(line)
        except ValueError as e:
            raise Refused(f"{FRAMES} line {number} is not JSON") from e
        if not isinstance(frame, dict):
            raise Refused(f"{FRAMES} line {number} is not a frame")
        frames.append(frame)
    return frames


def read_manifest(path: Path) -> dict:
    try:
        manifest = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        raise Refused(f"unreadable {MANIFEST}") from e
    if not isinstance(manifest, dict):
        raise Refused(f"unreadable {MANIFEST}")
    return manifest


def image_frames(frames: list[dict]) -> dict[str, dict]:
    named = {}
    for frame in frames:
        name = frame.get("image")
        if name is None:
            continue
        if not isinstance(name, str) or not IMAGE_NAME.fullmatch(name) or name in named:
            raise Refused(f"bad or repeated image name {name!r}")
        named[name] = frame
    return named


def copy_session(source: Path, dest_parent: Path, with_images: bool) -> Path:
    source = source.resolve()
    if not source.is_dir() or source.name.startswith(".") or not (source / MANIFEST).is_file():
        raise Refused(f"{source} is not a saved session (a directory with {MANIFEST}, never .tmp-*)")
    dest = dest_parent.resolve() / source.name
    if dest.exists():
        raise Refused(f"{dest} already exists")
    if dest == source or source in dest.parents:
        raise Refused("the destination must lie outside the source")
    manifest = read_manifest(source / MANIFEST)
    if not (source / FRAMES).is_file():
        raise Refused(f"{source} has no {FRAMES}")
    named = image_frames(read_frames(source / FRAMES))
    blanked = {}
    if with_images:
        # Every image is read and blanked before anything is written: a session is copied whole or not at all.
        for name, frame in named.items():
            image = source / name
            try:
                if image.is_symlink() or not image.is_file():
                    raise Refused("referenced image is missing")
                region = region_of(frame)
                blanked[name] = write_png(blank(read_png(image.read_bytes(), strict=False), region))
            except Refused as e:
                raise Refused(f"images refused, {name}: {e}. Use --without-images to copy the numbers only.") from e
    dest.parent.mkdir(parents=True, exist_ok=True)
    temp = dest.parent / f".tmp-{dest.name}"
    temp.mkdir()
    try:
        for file in (FRAMES, SNAPSHOTS, DECODES, LABELS):
            if (source / file).is_file():
                shutil.copyfile(source / file, temp / file)
        if blanked:
            (temp / IMAGES).mkdir()
            for name, data in blanked.items():
                (temp / name).write_bytes(data)
            manifest[BLANKED] = True
            manifest[REGIONS] = regions_digest({name: named[name] for name in blanked})
            manifest["bytes"] = sum(len(d) for d in blanked.values()) + sum(
                (temp / f).stat().st_size for f in (FRAMES, SNAPSHOTS, DECODES) if (temp / f).is_file()
            )
            (temp / MANIFEST).write_text(json.dumps(manifest, indent=4) + "\n", encoding="utf-8")
        else:
            shutil.copyfile(source / MANIFEST, temp / MANIFEST)
        temp.rename(dest)
    finally:
        if temp.exists():
            shutil.rmtree(temp)
    return dest


def repository_files(root: Path) -> list[str]:
    """Tracked and not-ignored files under `root`; every file only when `root` is no git work tree at all.

    Inside a work tree a git failure (git missing, an unsafe-directory refusal) is an error, never a walk of every
    file: the walk would read ignored raw pulls such as captures/ (GH #498).
    """
    try:
        result = subprocess.run(
            ["git", "-C", str(root), "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
            capture_output=True,
        )
    except OSError:
        result = None
    if result is not None and result.returncode == 0:
        names = result.stdout.decode("utf-8", "surrogateescape").split("\0")
        return sorted({n for n in names if n and ((root / n).exists() or (root / n).is_symlink())})
    if any((parent / ".git").exists() for parent in (root, *root.parents)):
        detail = "git is not installed" if result is None else result.stderr.decode("utf-8", "replace").strip()
        raise Refused(f"cannot list the repository with git ({detail}); the gate does not fall back to every file")
    return sorted(p.relative_to(root).as_posix() for p in root.rglob("*") if p.is_file() or p.is_symlink())


def check_session(root: Path, directory: str, files: list[str]) -> list[str]:
    base = root / directory
    problems = []
    others = [f for f in files if Path(f).suffix.lower() not in TEXT_SUFFIXES]
    try:
        if any((base / f).is_symlink() for f in files):
            raise Refused("holds a symbolic link")
        if not others:
            return []
        manifest = read_manifest(base / MANIFEST)
        if not (base / FRAMES).is_file():
            raise Refused(f"holds {others[0]} but no {FRAMES}")
        named = image_frames(read_frames(base / FRAMES))
    except Refused as e:
        return [f"{directory}: {e}"]
    for file in others:
        try:
            if file not in named:
                raise Refused(f"not an image {FRAMES} names")
            if manifest.get(BLANKED) is not True:
                raise Refused(f"{MANIFEST} does not mark the session {BLANKED}")
            region = region_of(named[file])
            rgb = read_png((base / file).read_bytes(), strict=True)
            if rgb != blank(rgb, region):
                raise Refused("keeps pixels outside the preview region")
        except Refused as e:
            problems.append(f"{directory}/{file}: {e}")
    stored = {name: frame for name, frame in named.items() if name in others}
    if stored and manifest.get(BLANKED) is True:
        try:
            if manifest.get(REGIONS) != regions_digest(stored):
                raise Refused(f"preview regions do not match {MANIFEST} {REGIONS}: edited after the copy, or not copied by this tool")
        except Refused as e:
            problems.append(f"{directory}: {e}")
    return problems


def check(root: Path) -> tuple[list[str], int, int]:
    """The problems, the number of sessions and the number of their images under `root`."""
    files = repository_files(root)
    sessions = {}
    for name in files:
        path = Path(name)
        if path.name == FRAMES:
            sessions[path.parent.as_posix()] = []
        elif path.name == MANIFEST:
            try:
                keys = read_manifest(root / name).keys()
            except Refused:
                keys = ()
            if "sessionId" in keys and "imageEvery" in keys:
                sessions[path.parent.as_posix()] = []
    problems, images = [], 0
    for name in files:
        path = Path(name)
        owner = next((p.as_posix() for p in path.parents if p.as_posix() in sessions and p.as_posix() != "."), None)
        if owner is not None:
            relative = path.relative_to(owner).as_posix()
            sessions[owner].append(relative)
            images += Path(relative).suffix.lower() not in TEXT_SUFFIXES
        elif STRAY_NAME.fullmatch(path.name) and path.parent.name == IMAGES:
            problems.append(f"{name}: a session image outside a session (no {FRAMES} beside {IMAGES}/)")
        elif name.startswith(FIXTURES) and path.suffix.lower() not in TEXT_SUFFIXES:
            problems.append(f"{name}: not a file of a continuous session")
        elif path.suffix.lower() not in TEXT_SUFFIXES and is_session_png(root / name):
            problems.append(f"{name}: a 256 x 256 RGB PNG outside a session, shaped like a session image whatever its name")
    for directory, members in sorted(sessions.items()):
        problems += check_session(root, directory, members)
    return problems, len(sessions), images


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    copy = commands.add_parser("copy", help="copy a session into the repository, blanking outside the preview")
    copy.add_argument("session", type=Path)
    copy.add_argument("dest_parent", type=Path)
    copy.add_argument("--without-images", action="store_true", help="copy manifest, frames, snapshots, decodes and labels only")
    gate = commands.add_parser("check", help="fail on a committed session image that keeps more than the preview")
    gate.add_argument("--root", type=Path, default=Path(__file__).resolve().parent.parent)
    args = parser.parse_args(argv)
    if args.command == "copy":
        try:
            dest = copy_session(args.session, args.dest_parent, not args.without_images)
        except (Refused, OSError, UnicodeError) as e:
            print(f"error: {e}", file=sys.stderr)
            return 3
        print(f"copied to {dest}")
        return 0
    try:
        problems, sessions, images = check(args.root.resolve())
    except Refused as e:
        print(f"error: {e}", file=sys.stderr)
        return 2
    for problem in problems:
        print(f"error: {problem}", file=sys.stderr)
    print(f"continuous sessions: {sessions}, image files: {images}, problems: {len(problems)}")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
