"""Writes what freeface.py decodes on recorded sessions, decode by decode, for the Kotlin parity test.

usage: python3 export_golden.py OUT.jsonl REPO_ROOT SESSION_ROOT...   (session roots relative to REPO_ROOT)
One line per session: {"session", "dir" (relative to REPO_ROOT), "decodes": [[frameIndex, kind, fixed, alternatives,
accepted, net, colour margin, by votes], ...]}. by votes: 1 when the cube is the only one that fits only because of
the touch votes. kind: "few" (fewer than six faces), "none" (no legal cube) or "legal".
net: "" when there is none, "=" when it equals the previous net of the session.
"""
import glob
import json
import os
import sys
from evaluate import decodes

if __name__ == "__main__":
    out, repo = sys.argv[1], sys.argv[2]
    seen = set()
    with open(out, "w") as fh:
        for root in sys.argv[3:]:
            for man in sorted(glob.glob(os.path.join(repo, root) + "/**/manifest.json", recursive=True)):
                d = os.path.dirname(man)
                sid = json.load(open(man)).get("sessionId")
                if sid is None or sid in seen or not os.path.exists(os.path.join(d, "frames.jsonl")) or "/.tmp-" in d:
                    continue
                seen.add(sid)
                frames = [json.loads(l) for l in open(os.path.join(d, "frames.jsonl"))]
                rows, prev = [], None
                for f, _, r, ok in decodes(frames):
                    if r is None:
                        rows.append([f["frameIndex"], "few", 0, 0, 0, "", None, 0])
                        continue
                    net = r.net or ""
                    rows.append([f["frameIndex"], "legal" if r.net else "none", r.fixed_faces, r.alternatives, int(bool(ok)),
                                 "=" if net and net == prev else net, round(r.lmargin, 6), int(r.by_votes)])
                    prev = net or prev
                fh.write(json.dumps({"session": sid, "dir": os.path.relpath(d, repo), "decodes": rows}, separators=(",", ":")) + "\n")
                print(sid, len(rows), sum(1 for x in rows if x[4]), flush=True)
