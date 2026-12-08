"""Replay recorded Quick Scan sessions through FreeFaceAssembler and score them.

usage: python3 evaluate.py OUT.jsonl SESSION_ROOT...   (env: QMIN, DT, ADJ=0/1, SOFT=0/1)
Truth: labels.json when present; else the R F L U R F net for folders named in RFLURF_HINTS; else none.
A session without snapshots.jsonl (one read by the free-order reader, Story 10.40) has no result of the current back end
to compare with: it is skipped with a message. Score those with ./gradlew :core:domain:scoreFreeOrderSessions.
"""
import glob
import json
import os
import sys
import numpy as np
from cube import TRUTH_RFLURF
from freeface import FreeFaceAssembler

QMIN = float(os.environ.get("QMIN", "0.3"))
DT = float(os.environ.get("DT", "1.0"))
ADJ = os.environ.get("ADJ", "1") == "1"
SOFT = os.environ.get("SOFT", "0") == "1"
RFLURF_HINTS = ("473-recordings", "473-exposure", "recordings-b790ea56", "exposure-runs", "exposure-offset")
NAME = {"WHITE": "W", "RED": "R", "GREEN": "G", "YELLOW": "Y", "ORANGE": "O", "BLUE": "B"}


def truth_of(d):
    p = os.path.join(d, "labels.json")
    if os.path.exists(p):
        st = json.load(open(p))["stickers"]
        if all(s.get("color") for s in st):
            return "".join(NAME[s["color"]] for s in st), "labels"
    if any(h in d for h in RFLURF_HINTS):
        return TRUTH_RFLURF, "RFLURF"
    return None, None


def decodes(frames):
    """Yields (frame, seconds, result, accepted) for every decode of a session, in order (result may be None)."""
    t0 = frames[0]["timestampMs"]
    asm = FreeFaceAssembler(use_adjacency=ADJ, soft=SOFT, balanced=os.environ.get("BAL", "1") == "1",
                            anchor=os.environ.get("ANCHOR", "1") == "1")
    last_t, dirty = -9.0, False
    for f in frames:
        t = (f["timestampMs"] - t0) / 1000.0
        for o in f["observations"]:
            good = not (o.get("trackingOnly") or o.get("hasGlare") or min(o["cellQualities"]) < QMIN or o["sharpness"] < 0.5)
            if not good and min(o["cellQualities"]) <= 0.0:
                continue
            asm.add(f["frameIndex"], o["quad"], o["cellRgbs"], colour_ok=good)
            dirty = dirty or good
        if dirty and t - last_t >= DT:
            dirty, last_t = False, t
            r = asm.decode()
            yield f, t, r, asm.accept(r)


def run(d):
    man = json.load(open(os.path.join(d, "manifest.json")))
    frames = [json.loads(l) for l in open(os.path.join(d, "frames.jsonl"))]
    snaps = {}
    for l in open(os.path.join(d, "snapshots.jsonl")):
        j = json.loads(l)
        snaps[j["frameIndex"]] = j
    t0 = frames[0]["timestampMs"]
    old_t54 = None
    for f in frames:
        s = snaps.get(f["frameIndex"])
        if s and s["committedCount"] >= 54:
            old_t54 = (f["timestampMs"] - t0) / 1000.0
            break
    hist = []
    for _, t, r, ok in decodes(frames):
        if r is not None and r.net is not None:
            hist.append({"t": round(t, 2), "kind": r.kind, "net": r.net, "changed": r.changed,
                         "margin": None if r.margin == float("inf") else round(r.margin, 1),
                         "support": r.support, "fixed": r.fixed_faces, "alt": r.alternatives,
                         "lmargin": getattr(r, "lmargin", None), "by_votes": bool(r.by_votes),
                         "ok": bool(ok)})
    last = snaps[max(snaps)] if snaps else None
    truth, src = truth_of(d)
    return {"session": man["sessionId"], "dir": d, "device": man["device"]["model"], "synthetic": man.get("synthetic", False),
            "dur": round((frames[-1]["timestampMs"] - t0) / 1000.0, 1), "old_t54": old_t54,
            "old_net": last["net"] if last else None, "old_outcome": man.get("outcome"), "truth": truth, "truth_src": src,
            "hist": hist}


if __name__ == "__main__":
    out = sys.argv[1]
    seen = set()
    with open(out, "w") as fh:
        for root in sys.argv[2:]:
            for man in sorted(glob.glob(root + "/**/manifest.json", recursive=True)):
                d = os.path.dirname(man)
                sid = json.load(open(man)).get("sessionId")
                if sid is None or not os.path.exists(os.path.join(d, "frames.jsonl")) or sid in seen or "/.tmp-" in d or "original-manifests" in d:
                    continue
                seen.add(sid)
                if not os.path.exists(os.path.join(d, "snapshots.jsonl")):
                    print(sid, "skipped: no snapshots.jsonl (reader: %s)" % json.load(open(man)).get("reader", "continuous"), flush=True)
                    continue
                try:
                    r = run(d)
                except Exception as e:  # a broken session is reported, not hidden
                    r = {"session": sid, "dir": d, "error": repr(e)}
                fh.write(json.dumps(r) + "\n")
                fh.flush()
                a = next((h for h in r.get("hist", []) if h["ok"]), None)
                print(sid, "accept" if a else "none", a["t"] if a else "", r.get("error", ""), flush=True)
