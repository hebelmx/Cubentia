#!/usr/bin/env python3
"""Tests of continuous-session-copy.py (GH #498): blanking, refusals and the repository gate. Standard library only."""

import importlib.util
import json
import struct
import subprocess
import sys
import tempfile
import unittest
import zlib
from pathlib import Path

HERE = Path(__file__).resolve().parent
SCRIPT = HERE / "continuous-session-copy.py"
spec = importlib.util.spec_from_file_location("session_copy", SCRIPT)
tool = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tool)

SIZE = tool.SIZE
REGION = {"left": 40, "top": 10, "right": 200, "bottom": 250}
NAME = "images/frame-00000.png"


def noise() -> bytes:
    return bytes(1 + (i * 7) % 255 for i in range(SIZE * SIZE * 3))


def inside(x, y, region=REGION):
    return region["left"] <= x < region["right"] and region["top"] <= y < region["bottom"]


def make_session(parent: Path, region=REGION, name="20261205-000000-device", png=None) -> Path:
    session = parent / name
    (session / "images").mkdir(parents=True)
    frame = {"frameIndex": 0, "image": NAME}
    if region is not None:
        frame["preview"] = region
    (session / "frames.jsonl").write_text(json.dumps(frame) + "\n" + json.dumps({"frameIndex": 1, "image": None}) + "\n")
    (session / "snapshots.jsonl").write_text("{}\n")
    (session / "manifest.json").write_text(json.dumps({"sessionId": name, "imageEvery": 3, "bytes": 1}))
    (session / NAME).write_bytes(png or tool.write_png(noise()))
    return session


class CopyTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.device = self.root / "device"
        self.repo = self.root / "repo"
        self.fixtures = self.repo / "Fixtures" / "continuous"
        self.fixtures.mkdir(parents=True)

    def problems(self):
        return tool.check(self.repo)[0]

    def test_copy_blanks_outside_the_region_and_keeps_inside_exact(self):
        source = make_session(self.device)
        before = {p: p.read_bytes() for p in source.rglob("*") if p.is_file()}
        dest = tool.copy_session(source, self.fixtures, True)
        rgb = tool.read_png((dest / NAME).read_bytes(), strict=True)
        original = noise()
        for y in range(SIZE):
            for x in range(SIZE):
                i = (y * SIZE + x) * 3
                self.assertEqual(rgb[i : i + 3], original[i : i + 3] if inside(x, y) else bytes(3), (x, y))
        manifest = json.loads((dest / "manifest.json").read_text())
        self.assertIs(manifest[tool.BLANKED], True)
        self.assertEqual(len(manifest[tool.REGIONS]), 64)
        self.assertEqual((dest / "frames.jsonl").read_bytes(), (source / "frames.jsonl").read_bytes())
        self.assertEqual(before, {p: p.read_bytes() for p in source.rglob("*") if p.is_file()})
        self.assertEqual(self.problems(), [])

    def test_a_free_order_session_keeps_its_decodes_and_its_reader(self):
        decodes = '{"frameIndex":0,"kind":"few","fixedFaces":0,"alternatives":0,"accepted":false,"net":"","colorMargin":null}\n'
        for with_images in (True, False):
            with self.subTest(with_images=with_images):
                source = make_session(self.device, name=f"free-{with_images}")
                (source / "snapshots.jsonl").unlink()
                (source / "decodes.jsonl").write_text(decodes)
                manifest = json.loads((source / "manifest.json").read_text())
                manifest["reader"] = "free-order"
                (source / "manifest.json").write_text(json.dumps(manifest))
                dest = tool.copy_session(source, self.fixtures, with_images)
                self.assertEqual((dest / "decodes.jsonl").read_bytes(), (source / "decodes.jsonl").read_bytes())
                self.assertFalse((dest / "snapshots.jsonl").exists())
                copied = json.loads((dest / "manifest.json").read_text())
                self.assertEqual(copied["reader"], "free-order")
                if with_images:
                    sizes = [(dest / f).stat().st_size for f in ("frames.jsonl", "decodes.jsonl", NAME)]
                    self.assertEqual(copied["bytes"], sum(sizes))
                self.assertEqual(self.problems(), [])

    def test_a_recording_without_a_region_has_its_images_refused(self):
        source = make_session(self.device, region=None)
        with self.assertRaisesRegex(tool.Refused, "no recorded preview region"):
            tool.copy_session(source, self.fixtures, True)
        self.assertEqual(list(self.fixtures.iterdir()), [])
        dest = tool.copy_session(source, self.fixtures, False)
        self.assertFalse((dest / "images").exists())
        self.assertNotIn(tool.BLANKED, json.loads((dest / "manifest.json").read_text()))
        self.assertEqual(self.problems(), [])

    def test_bad_regions_images_and_sources_are_refused(self):
        cases = {
            "outside": dict(region={"left": 0, "top": 0, "right": SIZE + 1, "bottom": SIZE}),
            "reversed": dict(region={"left": 9, "top": 0, "right": 8, "bottom": SIZE}),
            "real": dict(region={"left": 0.5, "top": 0, "right": 8, "bottom": SIZE}),
            "junk": dict(png=b"junk"),
        }
        for name, arguments in cases.items():
            with self.subTest(name), self.assertRaises(tool.Refused):
                tool.copy_session(make_session(self.device, name=name, **arguments), self.fixtures, True)
        missing = make_session(self.device, name="missing")
        (missing / NAME).unlink()
        with self.assertRaisesRegex(tool.Refused, "missing"):
            tool.copy_session(missing, self.fixtures, True)
        with self.assertRaises(tool.Refused):
            tool.copy_session(make_session(self.device, name=".tmp-x"), self.fixtures, True)
        self.assertEqual(list(self.fixtures.iterdir()), [])

    def test_an_empty_region_blanks_everything_and_filtered_sources_decode(self):
        rgb = noise()
        row = SIZE * 3
        for kind in range(5):
            raw = bytearray()
            previous = bytes(row)
            for y in range(SIZE):
                line = rgb[y * row : (y + 1) * row]
                raw.append(kind)
                for i in range(row):
                    a = line[i - 3] if i >= 3 else 0
                    b = previous[i]
                    c = previous[i - 3] if i >= 3 else 0
                    p = a + b - c
                    pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                    paeth = a if pa <= pb and pa <= pc else (b if pb <= pc else c)
                    raw.append((line[i] - (0, a, b, (a + b) // 2, paeth)[kind]) & 0xFF)
                previous = line
            png = tool.write_png(rgb)
            body = zlib.compress(bytes(raw))
            idat = struct.pack(">I", len(body)) + b"IDAT" + body + struct.pack(">I", zlib.crc32(b"IDAT" + body))
            png = png[:33] + idat + png[-12:]
            self.assertEqual(tool.read_png(png, strict=True), rgb, kind)
        empty = {"left": 5, "top": 5, "right": 5, "bottom": 5}
        dest = tool.copy_session(make_session(self.device, region=empty), self.fixtures, True)
        self.assertEqual(tool.read_png((dest / NAME).read_bytes(), strict=True), bytearray(SIZE * SIZE * 3))

    def test_gate_fails_a_raw_recording_copied_by_hand(self):
        make_session(self.fixtures, region=None, name="old")
        make_session(self.repo / "docs" / "evidence" / "x", name="unmarked")
        found = "\n".join(self.problems())
        self.assertIn("old/images/frame-00000.png", found)
        self.assertIn("does not mark", found)
        self.assertEqual(len(self.problems()), 2)

    def test_gate_fails_each_way_a_blanked_copy_can_be_spoiled(self):
        def spoiled(change):
            dest = tool.copy_session(make_session(self.device), self.fixtures, True)
            change(dest)
            found = self.problems()
            subprocess.run(["rm", "-rf", str(dest)], check=True)
            subprocess.run(["rm", "-rf", str(self.device)], check=True)
            self.assertTrue(found, change.__name__)
            return "\n".join(found)

        def one_pixel(dest):
            rgb = tool.read_png((dest / NAME).read_bytes(), True)
            rgb[0] = 1
            (dest / NAME).write_bytes(tool.write_png(rgb))

        def no_region(dest):
            (dest / "frames.jsonl").write_text(json.dumps({"frameIndex": 0, "image": NAME}) + "\n")

        def trailing_bytes(dest):
            (dest / NAME).write_bytes((dest / NAME).read_bytes() + b"hidden")

        def extra_image(dest):
            (dest / "images" / "frame-00003.png").write_bytes(tool.write_png(noise()))

        def other_file(dest):
            (dest / "thumbnail.jpg").write_bytes(b"x")

        def no_frames(dest):
            (dest / "frames.jsonl").unlink()

        def full_frame_region(dest):
            full = {"left": 0, "top": 0, "right": SIZE, "bottom": SIZE}
            (dest / "frames.jsonl").write_text(json.dumps({"frameIndex": 0, "image": NAME, "preview": full}) + "\n")

        self.assertIn("outside the preview", spoiled(one_pixel))
        self.assertIn("no recorded preview region", spoiled(no_region))
        self.assertIn("besides its pixels", spoiled(trailing_bytes))
        self.assertIn("not an image", spoiled(extra_image))
        self.assertIn("not an image", spoiled(other_file))
        self.assertIn("no frames.jsonl", spoiled(no_frames))
        self.assertIn("do not match", spoiled(full_frame_region))

    def test_gate_fails_a_blanked_copy_without_its_region_digest(self):
        dest = tool.copy_session(make_session(self.device), self.fixtures, True)
        manifest = json.loads((dest / "manifest.json").read_text())
        del manifest[tool.REGIONS]
        (dest / "manifest.json").write_text(json.dumps(manifest))
        self.assertIn("do not match", "\n".join(self.problems()))

    def test_gate_finds_a_session_image_by_content_whatever_its_name(self):
        dest = tool.copy_session(make_session(self.device), self.fixtures, True)
        elsewhere = self.repo / "docs" / "evidence" / "z"
        elsewhere.mkdir(parents=True)
        (dest / NAME).rename(elsewhere / "picture.dat")
        found = "\n".join(self.problems())
        self.assertIn("docs/evidence/z/picture.dat", found)
        self.assertIn("shaped like a session image", found)
        other = tool.write_png(noise())
        (elsewhere / "picture.dat").write_bytes(other[:16] + struct.pack(">II", 128, 128) + other[24:])
        self.assertNotIn("docs/evidence/z/picture.dat", "\n".join(self.problems()))

    def test_a_git_failure_inside_a_work_tree_is_an_error_not_a_walk(self):
        (self.repo / ".git").mkdir()
        with self.assertRaisesRegex(tool.Refused, "cannot list the repository with git"):
            tool.check(self.repo)
        result = subprocess.run([sys.executable, str(SCRIPT), "check", "--root", str(self.repo)], capture_output=True, text=True)
        self.assertEqual(result.returncode, 2, result.stderr)
        self.assertIn("does not fall back", result.stderr)

    def test_gate_fails_stray_images_and_passes_numbers_only_sessions(self):
        numbers = make_session(self.fixtures, region=None, name="numbers")
        (numbers / NAME).unlink()
        self.assertEqual(self.problems(), [])
        stray = self.repo / "docs" / "evidence" / "y" / "images"
        stray.mkdir(parents=True)
        (stray / "frame-00000.png").write_bytes(b"x")
        (self.fixtures / "loose.png").write_bytes(b"x")
        self.assertEqual(len(self.problems()), 2)

    def test_the_command_line_and_this_repository(self):
        refused = subprocess.run(
            [sys.executable, str(SCRIPT), "copy", str(make_session(self.device, region=None)), str(self.fixtures)],
            capture_output=True,
            text=True,
        )
        self.assertEqual(refused.returncode, 3, refused.stderr)
        committed = subprocess.run([sys.executable, str(SCRIPT), "check"], capture_output=True, text=True)
        self.assertEqual(committed.returncode, 0, committed.stderr)


if __name__ == "__main__":
    unittest.main()
