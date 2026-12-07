"""Sticker-permuted replay: new cubes from real recordings.

A recorded session with a known cube is replayed as a different cube. Every read is attributed to a face and rotation
of the true cube; each of the 48 non-centre stickers then has a stream of real readings. A target cube is produced by
moving whole sticker streams to new places (same colour, same face when possible), so quads, timing, two-face frames,
quality flags and each sticker's real colour errors (including consistent ones) are kept. Target == truth reproduces
the recording exactly.

usage: python3 resynth.py INDEX.jsonl OUT.jsonl [targets per family per source] [workers]
       python3 resynth.py --summary OUT.jsonl
INDEX.jsonl is an evaluate.py output (gives session folders, truth and the real result). env: NOISE (default 1.0)
scales every reading's distance from its sticker colour; DROP (default 0) drops that share of reads.
"""
import json
import os
import random
import sys
from collections import defaultdict
from multiprocessing import Pool
import numpy as np
from scipy.optimize import linear_sum_assignment
from cube import SOLVED, ROTIDX, apply, to_str, from_str
from freeface import FreeFaceAssembler, rgb2lab, cdist, RING
from sweep import KNOWN
from ambiguity import SUNE, ANTI, FRU, TPERM, rnd, last_layer

QMIN = float(os.environ.get("QMIN", "0.3"))
DT = float(os.environ.get("DT", "1.0"))
NOISE = float(os.environ.get("NOISE", "1.0"))
DROP = float(os.environ.get("DROP", "0"))
FULL = os.environ.get("FULL", "0") == "1"  # decode to the end of the session and keep every decode (for rule sweeps)
MAXCH = int(os.environ.get("MAXCH", "1"))
FAMS = [x for x in os.environ.get("FAMS", "").split(",") if x]
JUNK = os.environ.get("JUNK", "drop")  # reads that fit no face of the true cube: "drop", or "keep" with their old colours
INSERTS = ["U R U' R' U' F' U F", "U' L' U L U F U' F'", "U F U' F' U' L' U L", "U' R' U R U B U' B'",
           "U B U' B' U' R' U R", "U' B' U B U L U' L'", "U L U' L' U' B' U B", "U' F' U F U R U' R'"]
FAMILIES = {
    "random scramble": lambda: rnd(20),
    "1-3 moves from solved": lambda: rnd(random.randint(1, 3)),
    "4-6 moves from solved": lambda: rnd(random.randint(4, 6)),
    "last layer left": last_layer,
    "bottom layer done": lambda: " ".join(random.choice(INSERTS + ["U", "U2", "U'", SUNE, FRU]) for _ in range(random.randint(3, 8))),
    "U and D turns only": lambda: rnd(random.randint(1, 4), "UD"),
    "half turns only": lambda: " ".join(random.choice("URFDLB") + "2" for _ in range(random.randint(2, 10))),
    "solved": lambda: "",
}


def symmetric(net):
    f = from_str(net).reshape(6, 9)
    return any((f[i][ROTIDX[k]] == f[i]).all() for i in range(6) for k in (1, 2, 3))


class Source:
    """A recorded session with every read attributed to (face, rotation) of its true cube."""

    keep = False  # export_sim.py: keep the reads fed to the assembler (fed) and every decode (rows)

    def __init__(self, d, truth):
        self.dir, self.truth = d, from_str(truth)
        frames = [json.loads(l) for l in open(os.path.join(d, "frames.jsonl"))]
        t0 = frames[0]["timestampMs"]
        self.reads = []  # (frame index, t, quad, lab 9x3, good)
        for f in frames:
            for o in f["observations"]:
                good = not (o.get("trackingOnly") or o.get("hasGlare") or min(o["cellQualities"]) < QMIN or o["sharpness"] < 0.5)
                if not good and min(o["cellQualities"]) <= 0.0:
                    continue
                self.reads.append((f["frameIndex"], (f["timestampMs"] - t0) / 1000.0, o["quad"],
                                   rgb2lab(np.asarray(o["cellRgbs"], float).reshape(9, 3)), good))
        self.lab = np.array([r[3] for r in self.reads])
        self.good = np.array([r[4] for r in self.reads])
        tf = self.truth.reshape(6, 9)
        pal = FreeFaceAssembler()._palette(self.lab[self.good].reshape(-1, 3))
        for _ in range(2):
            lbl = cdist(self.lab[:, :, None, :], pal[None, None]).argmin(2)
            match = np.zeros((len(self.reads), 6, 4), int)
            cost = np.zeros((len(self.reads), 6, 4))
            for f in range(6):
                for k in range(4):
                    canon = self.lab[:, ROTIDX[k]]
                    match[:, f, k] = (lbl[:, ROTIDX[k]][:, RING] == tf[f][RING]).sum(1)
                    cost[:, f, k] = cdist(canon, pal[tf[f]][None]).sum(1)
            flat = (match - cost / 1e4).reshape(len(self.reads), 24)
            best = flat.argmax(1)
            top = np.sort(match.reshape(-1, 24), 1)
            need = np.where(self.good, 6, 5)
            ok = (top[:, -1] >= need) & (top[:, -1] - top[:, -2] >= 2)
            self.face = np.where(ok, best // 4, -1)
            self.rot = best % 4
            canon = np.array([self.lab[i][ROTIDX[self.rot[i]]] for i in range(len(self.reads))])
            sel = ok & self.good
            cols = np.array([tf[self.face[i]] for i in np.nonzero(sel)[0]]).reshape(-1)
            pts = canon[sel].reshape(-1, 3)
            pal = np.array([np.median(pts[cols == c], 0) if (cols == c).sum() >= 3 else pal[c] for c in range(6)])
        self.canon, self.pal = canon, pal
        self.attributed = float((self.face[self.good] >= 0).mean())
        self.by_face = [np.nonzero((self.face == f) & self.good)[0] for f in range(6)]
        self.usable = all(len(b) >= 3 for b in self.by_face)

    def replay(self, target, seed):
        """Returns (accepted history entry or None, last entry or None) for the session replayed as cube target."""
        rng = np.random.default_rng(seed)
        tgt, tru = np.asarray(target), self.truth
        same = bool((tgt == tru).all())
        idx = [j for j in range(54) if j % 9 != 4]
        c = np.full((48, 48), 99.0)
        for a, j in enumerate(idx):
            for b, d in enumerate(idx):
                if tgt[j] == tru[d]:
                    c[a, b] = 0 if j == d else (1 if j // 9 == d // 9 else 3)
        r, col = linear_sum_assignment(c + rng.random((48, 48)) * 0.5)
        donor = {idx[a]: idx[b] for a, b in zip(r, col)}
        assert all(tgt[j] == tru[d] for j, d in donor.items())
        asm = self.asm = FreeFaceAssembler(anchor=os.environ.get("ANCHOR", "1") == "1",
                                           sure_votes=os.environ.get("SURE", "1") == "1",
                                           min_votes=int(os.environ.get("MINVOTES", "3")))
        last_t, dirty, hist = -9.0, False, None
        self.hist, self.fed, self.rows = [], [], []
        for i, (fi, t, quad, lab, good) in enumerate(self.reads):
            if DROP and rng.random() < DROP:
                continue
            f, k = self.face[i], self.rot[i]
            if f < 0 and JUNK == "drop" and not same:
                continue
            if f >= 0:
                new = self.canon[i].copy()
                other = [self.canon[b[rng.integers(len(b))]] for b in self.by_face]  # one random real read per other face
                for p in range(9):
                    if p == 4:
                        continue
                    d = donor[f * 9 + p]
                    new[p] = self.canon[i][d % 9] if d // 9 == f else other[d // 9][d % 9]
                if NOISE != 1.0:
                    ref = self.pal[tgt[f * 9:f * 9 + 9]]
                    new = ref + (new - ref) * NOISE
                lab = np.empty((9, 3))
                lab[ROTIDX[k]] = new
            asm.lab.append(lab); asm.frame.append(fi); asm.quad.append(np.asarray(quad, float).reshape(4, 2)); asm.colour.append(bool(good))
            if self.keep:
                self.fed.append((fi, bool(good), asm.quad[-1], lab))
            dirty = dirty or good
            nxt = self.reads[i + 1][0] if i + 1 < len(self.reads) else None
            if dirty and nxt != fi and t - last_t >= DT:
                dirty, last_t = False, t
                res = asm.decode()
                ok = asm.accept(res)
                if self.keep:  # (reads fed so far, frame, result, accepted)
                    self.rows.append((len(asm.lab), fi, res, bool(ok)))
                if res is not None and res.net is not None:
                    hist = {"t": round(t, 2), "kind": res.kind, "net": res.net, "changed": res.changed,
                            "fixed": res.fixed_faces, "alt": res.alternatives, "lmargin": res.lmargin, "by_votes": bool(res.by_votes),
                            "margin": None if res.margin == float("inf") else round(res.margin, 1),
                            "ok": bool(ok)}
                    self.hist.append(hist)
                    if hist["ok"] and not FULL:
                        return hist
        return hist


_SRC = {}


def job(a):
    d, truth, fam, moves, seed, real_t = a
    if d not in _SRC:
        _SRC[d] = Source(d, truth)
    s = _SRC[d]
    target = apply(SOLVED, moves) if fam != "same cube" else s.truth
    h = s.replay(target, seed)
    tn = to_str(target)
    acc = bool(h and h["ok"])
    diag = {}
    if acc and h["net"] != tn:  # raw errors up to face rotation, and how many faces came out rotated
        full, tf, af = s.asm.full, np.asarray(target).reshape(6, 9), from_str(h["net"]).reshape(6, 9)
        mt = [[int((full[f][ROTIDX[k]] != tf[f]).sum()) for k in range(4)] for f in range(6)]
        ma = [[int((full[f][ROTIDX[k]] != af[f]).sum()) for k in range(4)] for f in range(6)]
        diag = {"raw_err": sum(min(m) for m in mt), "faces_rotated": sum(int(np.argmin(mt[f]) != np.argmin(ma[f]) and not (af[f] == tf[f]).all()) for f in range(6)),
                "faces_differ": sum(int(not (af[f] == tf[f]).all()) for f in range(6))}
    if FULL:
        return {"dir": d, "family": fam, "moves": moves, "seed": seed, "target": tn,
                "hist": [{**x, "right": x["net"] == tn, "net": None} for x in s.hist]}
    return {"dir": d, "family": fam, "moves": moves, "seed": seed, "target": tn, "real_t": real_t, "accepted": acc, **diag,
            "t": h["t"] if acc else None, "kind": h["kind"] if h else None, "changed": h["changed"] if h else None,
            "fixed": h["fixed"] if h else None, "alt": h["alt"] if h else None,
            "wrong": sum(x != y for x, y in zip(h["net"], tn)) if acc else None}


def summary(path):
    rows = [json.loads(l) for l in open(path)]
    fam = defaultdict(list)
    for r in rows:
        fam[r["family"]].append(r)
    print("family\truns\taccepted\twrong accepts\tmedian t\trefused: several cubes fit\tmedian faces fixed by two-face frames")
    for name, rs in fam.items():
        acc = [r for r in rs if r["accepted"]]
        ts = sorted(r["t"] for r in acc)
        print("%s\t%d\t%d\t%d\t%s\t%d\t%s" % (name, len(rs), len(acc), sum(r["wrong"] > 0 for r in acc),
              ts[len(ts) // 2] if ts else "-", sum((r["alt"] or 0) > 1 for r in rs if not r["accepted"]),
              sorted(r["fixed"] or 0 for r in rs)[len(rs) // 2]))
    bad = [r for r in rows if r["accepted"] and r["wrong"]]
    print("total runs %d accepted %d wrong accepts %d" % (len(rows), sum(r["accepted"] for r in rows), len(bad)))
    for r in bad:
        print("  WRONG", os.path.basename(r["dir"]), r["family"], r["moves"], "seed", r.get("seed"), "wrong", r["wrong"], r["kind"], "changed", r["changed"], "fixed", r["fixed"],
              "raw_err", r.get("raw_err"), "faces differ/rotated", r.get("faces_differ"), r.get("faces_rotated"))


def build_jobs(index, per):
    """The job list of a run: (session folder, truth, family, moves, seed, real accept time) and the skipped sessions."""
    random.seed(11)
    jobs, skipped = [], []
    index_rows = [r for r in (json.loads(l) for l in open(index)) if "error" not in r and not r["synthetic"]]
    first = {r["session"]: next((h for h in r["hist"] if h["ok"]), None) for r in index_rows}
    seen_nets = defaultdict(int)  # a cube without written truth counts when two sessions read the same 54 stickers
    for h in first.values():
        if h:
            seen_nets[h["net"]] += 1
    for r in index_rows:
        acc = first[r["session"]]
        truth = r["truth"] or (acc["net"] if acc and (acc["net"] in KNOWN.values() or seen_nets[acc["net"]] >= 2) else None)
        if truth is None or symmetric(truth):
            skipped.append((r["session"], "no truth" if truth is None else "symmetric faces")); continue
        s = Source(r["dir"], truth)
        if not s.usable or s.attributed < 0.6:
            skipped.append((r["session"], "attributed %.2f, a face has under 3 reads" % s.attributed)); continue
        real_t = acc["t"] if acc else None
        jobs.append((r["dir"], truth, "same cube", "", 0, real_t))
        for fam, gen in FAMILIES.items():
            for n in range(1 if fam == "solved" else per):
                jobs.append((r["dir"], truth, fam, gen(), random.randrange(1 << 30), real_t))
    if FAMS:  # filtered after generation, so every job keeps the cube and seed it has in a full run
        jobs = [j for j in jobs if any(x in j[2] for x in FAMS)]
    return jobs, skipped


if __name__ == "__main__":
    if sys.argv[1] == "--summary":
        summary(sys.argv[2]); sys.exit()
    index, out = sys.argv[1], sys.argv[2]
    per = int(sys.argv[3]) if len(sys.argv) > 3 else 5
    workers = int(sys.argv[4]) if len(sys.argv) > 4 else os.cpu_count()
    jobs, skipped = build_jobs(index, per)
    print("sources", len({j[0] for j in jobs}), "jobs", len(jobs), "skipped", skipped, flush=True)
    with Pool(workers) as pool, open(out, "w") as fh:
        for n, res in enumerate(pool.imap_unordered(job, jobs, chunksize=4)):
            fh.write(json.dumps(res) + "\n"); fh.flush()
            if n % 50 == 0:
                print(n, flush=True)
    if not FULL:
        summary(out)
