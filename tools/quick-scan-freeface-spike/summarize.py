"""Summarise evaluate.py output. usage: python3 summarize.py OUT.jsonl [max_changed] [min_margin] [need_fixed]"""
import json
import sys
from collections import defaultdict
rows = [json.loads(l) for l in open(sys.argv[1])]
MC = int(sys.argv[2]) if len(sys.argv) > 2 else 2
MM = float(sys.argv[3]) if len(sys.argv) > 3 else 100.0
NF = int(sys.argv[4]) if len(sys.argv) > 4 else 0


def ok(h):
    return h["ok"] and h["fixed"] >= NF  # the rule itself is FreeFaceAssembler.accept


def diff(a, b):
    return sum(1 for x, y in zip(a, b) if x != "." and y != "." and x != y)


tot = defaultdict(lambda: defaultdict(int))
nets = defaultdict(list)
print("session\tdevice\tdur\told\tnew\tkind\tchanged\tfixed\twrong_vs_truth\tdiff_vs_old_committed\tlater_changes")
for r in rows:
    if "error" in r:
        print(r["session"], "ERROR", r["error"]); continue
    g = "synthetic" if r["synthetic"] else ("truth" if r["truth"] else "unlabelled")
    a = next((h for h in r["hist"] if ok(h)), None)
    later = len({h["net"] for h in r["hist"] if ok(h)}) if a else 0
    old = "%.1f" % r["old_t54"] if r["old_t54"] is not None else "-"
    T = tot[g]; T["n"] += 1
    T["old_complete"] += r["old_t54"] is not None
    w = diff(a["net"], r["truth"]) if a and r["truth"] else None
    if r["truth"] and r["old_t54"] is not None and diff(r["old_net"], r["truth"]): T["old_complete_wrong"] += 1
    if a:
        T["accepted"] += 1
        if w: T["accepted_wrong"] += 1
        if later > 1: T["accepted_then_changed"] += 1
        if not r["truth"]: nets[a["net"]].append(r["session"])
    print("\t".join(map(str, [r["session"], r["device"], r["dur"], old, a["t"] if a else "-", a["kind"] if a else "-",
          a["changed"] if a else "-", a["fixed"] if a else (r["hist"][-1]["fixed"] if r["hist"] else "-"),
          "-" if w is None else w, diff(a["net"], r["old_net"]) if a and r["old_net"] else "-", later])))
print()
for g, T in tot.items():
    print(g, dict(T))
print("unlabelled accepted nets (sessions agreeing on the same 54 stickers):")
for n, s in sorted(nets.items(), key=lambda kv: -len(kv[1])):
    print(" ", n, len(s), " ".join(x[9:] for x in s))
