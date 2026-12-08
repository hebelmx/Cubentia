"""Writes simulated scans (resynth.py) as the reads fed to the back end plus what freeface.py decodes on them, for the
Kotlin comparison (./gradlew :core:domain:compareFreeFaceSimulation --args='OUT.jsonl').

usage: python3 export_sim.py OUT.jsonl INDEX.jsonl [workers] [scans per family per source, default 2]
       python3 export_sim.py --sample OUT.jsonl SAMPLE.jsonl   (one scan per cube family, for the build test)
INDEX.jsonl is an evaluate.py output, as for resynth.py. The jobs are those of a full resynth.py run (25 cubes per
family per source, same cubes and seeds); the first scans of every family of every source are kept, and each source
replayed as its own cube. 36 sources at 2 scans per family give 576 scans, 78 MB in all; the 34 sources in the repository
at 3 scans per family give 782 scans, 109 MB (both measured).
The resynth.py environment switches (NOISE, DROP, QMIN, DT, FAMS, JUNK, ANCHOR, SURE, MINVOTES, FULL) must not be set:
the Kotlin replay cannot mirror them.

One line per scan: {"scan", "source", "family", "moves", "seed", "target",
 "reads": [[frameIndex, colour ok (0/1), 8 quad numbers, 27 Lab numbers (9 cells, row-major)], ...],
 "at": [number of reads fed before each decode, ...],
 "decodes": [[frameIndex, kind, fixed, alternatives, accepted, net, colour margin, by votes], ...]}   (rows as export_golden.py)
A scan ends at its first accepted decode, as in resynth.py.
"""
import json
import os
import sys
from collections import defaultdict
from multiprocessing import Pool
from cube import SOLVED, apply, to_str
import resynth

FULL_PER = 25
_SRC = {}


def job(a):
    n, (d, truth, fam, moves, seed, _) = a
    if d not in _SRC:
        _SRC[d] = resynth.Source(d, truth)
        _SRC[d].keep = True
    s = _SRC[d]
    target = apply(SOLVED, moves) if fam != "same cube" else s.truth
    s.replay(target, seed)
    rows, prev = [], None
    for _, fi, r, ok in s.rows:
        if r is None:
            rows.append([fi, "few", 0, 0, 0, "", None, 0])
            continue
        net = r.net or ""
        rows.append([fi, "legal" if r.net else "none", r.fixed_faces, r.alternatives, int(ok),
                     "=" if net and net == prev else net, round(r.lmargin, 6), int(r.by_votes)])
        prev = net or prev
    reads = [[int(fi), int(good)] + [float(x) for x in quad.reshape(-1)] + [float(x) for x in lab.reshape(-1)]
             for fi, good, quad, lab in s.fed]
    return json.dumps({"scan": n, "source": os.path.basename(d), "family": fam, "moves": moves, "seed": seed,
                       "target": to_str(target), "reads": reads, "at": [int(x[0]) for x in s.rows], "decodes": rows},
                      separators=(",", ":"))


def sample(path, out):
    """One scan per cube family: an accepted one that also has a six-face decode that was not accepted and, when the
    family has one, a cube that was unique only by votes; the smallest of those."""
    best = {}
    for line in open(path):
        r = json.loads(line)
        if r["family"] == "same cube":
            continue
        d = r["decodes"]
        score = (any(x[4] for x in d), any(x[1] == "legal" and not x[4] for x in d) + any(x[1] == "none" for x in d),
                 any(x[7] for x in d), -len(line))
        if r["family"] not in best or score > best[r["family"]][0]:
            best[r["family"]] = (score, line)
    missing = [fam for fam, (score, _) in best.items() if not score[0]]
    if missing:
        sys.exit("no accepted scan in %s for: %s (export more scans per family)" % (path, ", ".join(missing)))
    with open(out, "w") as fh:
        for fam, (score, line) in best.items():
            fh.write(line)
            print(fam, len(line), "bytes", score[:3])
    print("total", sum(len(line) for _, line in best.values()), "bytes")


SWITCHES = ("NOISE", "DROP", "QMIN", "DT", "FAMS", "JUNK", "ANCHOR", "SURE", "MINVOTES", "FULL")

if __name__ == "__main__":
    if len(sys.argv) < 3 or (sys.argv[1] == "--sample" and len(sys.argv) < 4):
        sys.exit(__doc__)
    switches = [x for x in SWITCHES if x in os.environ]
    if switches:
        sys.exit("unset %s: the Kotlin comparison replays the default back end only" % ", ".join(switches))
    if sys.argv[1] == "--sample":
        sample(sys.argv[2], sys.argv[3]); sys.exit()
    out, index = sys.argv[1], sys.argv[2]
    workers = int(sys.argv[3]) if len(sys.argv) > 3 else os.cpu_count()
    take = int(sys.argv[4]) if len(sys.argv) > 4 else 2
    jobs, skipped = resynth.build_jobs(index, FULL_PER)
    count, kept = defaultdict(int), []
    for j in jobs:
        count[(j[0], j[2])] += 1
        if count[(j[0], j[2])] <= take:
            kept.append(j)
    print("sources", len({j[0] for j in kept}), "scans", len(kept), "skipped", skipped, flush=True)
    decodes = accepted = 0
    with Pool(workers) as pool, open(out, "w") as fh:
        for line in pool.imap(job, list(enumerate(kept)), chunksize=1):
            fh.write(line + "\n")
            row = json.loads(line)
            decodes += len(row["decodes"])
            accepted += any(x[4] for x in row["decodes"])
    print("scans %d, decodes %d, accepted %d" % (len(kept), decodes, accepted))
