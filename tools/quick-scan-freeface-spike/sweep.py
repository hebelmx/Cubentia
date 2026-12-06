"""Sweep acceptance rules over evaluate.py outputs. usage: python3 sweep.py OUT.jsonl...
Truth: the session's own truth; else a known cube (confirmed by several sessions) that the session's old committed
stickers or any accepted-rule-free decode equals; else unverified."""
import json
import sys
import itertools
import statistics
import os
VERBOSE = os.environ.get("VERBOSE") == "1"
KNOWN = {
    "RFLURF": "BBROWGYOGOWWGRBYRYOWWYGRBBRRRGGYWYYOWGGOORBYWGOOWBYBBR",
    "477-A": "RBWOWBBWOWYBYRYOOYYGGOGRBOYOWGWYGBGRGBRWOYWRYORWGBBGRR",
    "477-B": "GROBWROOBRGWBRWOGWYYWYGOOWYWBGRYWYGGRYBROGBYGBBYOBWROR",
    "checker": "WYWYWYWYWRORORORORGBGBGBGBGYWYWYWYWYOROROROROBGBGBGBGB",
    "1128-stkb": "OBYBWGGGYOWRGROGORWYGRGRBWWOOORYYRGYBRRYOYBWYGWWBBBBOW",
    "1128-stka": "YBRYWYWWGRRYGRGYYWROYRGWGOOOYBGYBRRBOGGBOWBRWBOGOBWOBW",
}


def diff(a, b):
    return sum(1 for x, y in zip(a, b) if x != "." and y != "." and x != y)


def truth(r):
    if r.get("truth"):
        return r["truth"]
    if r["session"].startswith("20261130-"):  # both device sessions of 2026-11-30 used the checkerboard cube
        return KNOWN["checker"]
    old = r.get("old_net") or ""
    com = sum(c != "." for c in old)
    if com >= 20:
        best = min(KNOWN.values(), key=lambda k: diff(old, k))
        if diff(old, best) <= 0.2 * com:
            return best
    for h in r.get("hist", []):
        if h["net"] in KNOWN.values():
            return h["net"]
    return None


for path in (sys.argv[1:] if __name__ == "__main__" else []):
    rows = [json.loads(l) for l in open(path)]
    rows = [r for r in rows if "error" not in r and not r["synthetic"]]
    print(path.split("/")[-1], "real sessions", len(rows), "with truth", sum(truth(r) is not None for r in rows),
          "old complete", sum(r["old_t54"] is not None for r in rows))
    out = []
    for mc, stable, ms, nf, hard_only in itertools.product((0, 1, 2, 3, 5), (1, 2, 3), (3, 5), (0, 4, 6), (0, 1)):
        acc = wrong = unver = 0
        times = []
        for r in rows:
            run = 0
            prev = None
            for h in r["hist"]:
                good = h["alt"] <= 1 and min(h["support"]) >= ms and h["fixed"] >= nf and (
                    h["kind"] == "hard" or (not hard_only and h["changed"] <= mc and (h["margin"] or 0) >= 100))
                run = (run + 1 if h["net"] == prev else 1) if good else 0
                prev = h["net"] if good else None
                if run >= stable:
                    acc += 1
                    times.append(h["t"])
                    t = truth(r)
                    old = r.get("old_net") or ""
                    if t is None and sum(c != "." for c in old) >= 40 and diff(old, h["net"]) == 0:
                        pass  # no truth, but the current back end committed 40+ stickers and all agree
                    elif t is None:
                        unver += 1
                        if VERBOSE: print("    unverified", r["session"], h["t"], h["net"])
                    elif t != h["net"]:
                        wrong += 1
                    break
        out.append((wrong, -acc, mc, stable, ms, nf, hard_only, unver, statistics.median(times) if times else 0))
    seen = set()
    for w, a, mc, st, ms, nf, ho, un, med in sorted(out):
        key = (w, a)
        if key in seen:
            continue
        seen.add(key)
        print("  wrong=%d accepted=%d unverified=%d median_t=%.1f | max_changed=%d stable=%d min_support=%d fixed>=%d hard_only=%d"
              % (w, -a, un, med, mc, st, ms, nf, ho))
        if len(seen) >= 6:
            break
