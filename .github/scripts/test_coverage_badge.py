"""Tests for coverage-badge.py: python3 .github/scripts/test_coverage_badge.py"""

import importlib.util
import tempfile
from pathlib import Path

spec = importlib.util.spec_from_file_location("coverage_badge", Path(__file__).with_name("coverage-badge.py"))
cb = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cb)


def report(directory, name, covered, missed):
    path = Path(directory) / name
    # A nested LINE counter (inside a package) must be ignored; only the report-level one counts.
    path.write_text(
        '<?xml version="1.0" ?><report name="r"><package name="p">'
        '<counter type="LINE" missed="1" covered="1"/></package>'
        f'<counter type="LINE" missed="{missed}" covered="{covered}"/></report>'
    )
    return str(path)


with tempfile.TemporaryDirectory() as tmp:
    a = report(tmp, "a.xml", 90, 10)
    b = report(tmp, "b.xml", 10, 0)
    assert cb.badge([a]) == {"schemaVersion": 1, "label": "coverage", "message": "90.0%", "color": "brightgreen"}
    assert cb.badge([a, b])["message"] == "90.9%"  # 100 of 110 lines
    low = report(tmp, "low.xml", 55, 45)
    assert cb.badge([low])["color"] == "orange"
    mid = report(tmp, "mid.xml", 85, 15)
    assert cb.badge([mid])["color"] == "green"

assert [cb.color(x) for x in (95, 85, 75, 65, 10)] == ["brightgreen", "green", "yellowgreen", "yellow", "orange"]
print("ok")
