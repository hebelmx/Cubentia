#!/usr/bin/env python3
"""Write the shields.io endpoint JSON for the README coverage badge.

Usage: coverage-badge.py REPORT.xml [REPORT.xml ...]

Each argument is a Kover XML report (`koverXmlReport`). The badge shows the combined line coverage
of the pure modules (the sum of the report-level LINE counters). Stdlib only.
"""

import json
import sys
import xml.etree.ElementTree as ET


def line_counter(path):
    """Return (covered, missed) from the report-level LINE counter (a direct child of <report>)."""
    root = ET.parse(path).getroot()
    for counter in root.findall("counter"):
        if counter.get("type") == "LINE":
            return int(counter.get("covered")), int(counter.get("missed"))
    raise SystemExit(f"coverage-badge: no report-level LINE counter in {path}")


def color(percent):
    if percent >= 90:
        return "brightgreen"
    if percent >= 80:
        return "green"
    if percent >= 70:
        return "yellowgreen"
    if percent >= 60:
        return "yellow"
    return "orange"


def badge(paths):
    covered = missed = 0
    for path in paths:
        c, m = line_counter(path)
        covered += c
        missed += m
    total = covered + missed
    if total == 0:
        raise SystemExit("coverage-badge: the reports contain no lines")
    percent = 100.0 * covered / total
    return {"schemaVersion": 1, "label": "coverage", "message": f"{percent:.1f}%", "color": color(percent)}


def main(argv):
    if not argv:
        raise SystemExit("usage: coverage-badge.py REPORT.xml [REPORT.xml ...]")
    print(json.dumps(badge(argv)))


if __name__ == "__main__":
    main(sys.argv[1:])
