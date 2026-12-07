"""Compares two decode files (export_golden.py and the Kotlin replayFreeFace). usage: python3 compare_golden.py A.jsonl B.jsonl"""
import json
import sys


def load(p):
    out = {}
    for l in open(p):
        j = json.loads(l)
        prev, rows = None, []
        for r in j["decodes"]:
            net = prev if r[5] == "=" else r[5]
            prev = net or prev
            rows.append(r[:5] + [net, r[6], r[7] if len(r) > 7 else 0])
        out[j["session"]] = rows
    return out


if __name__ == "__main__":
    a, b = load(sys.argv[1]), load(sys.argv[2])
    bad = 0
    for s in sorted(set(a) | set(b)):
        if s not in a or s not in b:
            print(s, "only in", "A" if s in a else "B"); bad += 1; continue
        if len(a[s]) != len(b[s]):
            print(s, "decode count", len(a[s]), len(b[s])); bad += 1
        for x, y in zip(a[s], b[s]):
            same = x[:6] == y[:6] and (x[6] is None) == (y[6] is None) and (x[6] is None or abs(x[6] - y[6]) < 1e-5) and x[7] == y[7]
            if not same:
                print(s, "A", x, "B", y); bad += 1
    n = sum(len(v) for v in a.values())
    acc = lambda d: sum(1 for v in d.values() if any(r[4] for r in v))
    print("sessions %d, decodes %d, accepted A %d B %d, differences %d" % (len(a), n, acc(a), acc(b), bad))
    sys.exit(1 if bad else 0)
