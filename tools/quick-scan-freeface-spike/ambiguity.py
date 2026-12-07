"""How often does cube legality alone fix the six face rotations? Perfect labels, no touch evidence.

For each state: rotate every face reading by 0..3 quarter turns (4096 combinations), keep the legal cubes,
count the distinct ones. 1 = legality is enough; >1 = two-face (touch) evidence is needed.
usage: python3 ambiguity.py [states per family]
"""
import random
import sys
import numpy as np
from cube import SOLVED, COMBOS, ROTIDX, apply, legal_mask

MAIN = __name__ == "__main__"
N = int(sys.argv[1]) if MAIN and len(sys.argv) > 1 else 200
if MAIN:
    random.seed(7)
SUNE, ANTI, FRU, TPERM = "R U R' U R U2 R'", "R U2 R' U' R U' R'", "F R U R' U' F'", "R U R' U' R' F R2 U' R' U' R U R' F'"


def rnd(n, faces="URFDLB"):
    out, last = [], ""
    while len(out) < n:
        f = random.choice(faces)
        if f != last:
            out.append(f + random.choice(["", "'", "2"]))
            last = f
    return " ".join(out)


def last_layer():
    return " ".join(random.choice([SUNE, ANTI, FRU, TPERM, "U", "U2", "U'"]) for _ in range(random.randint(2, 6)))


FAMILIES = {
    "random scramble (20 moves)": lambda: rnd(20),
    "1-3 moves from solved": lambda: rnd(random.randint(1, 3)),
    "4-6 moves from solved": lambda: rnd(random.randint(4, 6)),
    "first two layers solved, last layer mixed": last_layer,
    "only U and D layers turned": lambda: rnd(random.randint(1, 4), "UD"),
    "half turns only": lambda: " ".join(random.choice("URFDLB") + "2" for _ in range(random.randint(2, 10))),
}


def distinct(net):
    faces = net.reshape(6, 9)
    rot = np.stack([np.stack([faces[f][ROTIDX[k]] for k in range(4)]) for f in range(6)])
    n = np.concatenate([rot[f][COMBOS[:, f]] for f in range(6)], 1)
    return len({row.tobytes() for row in n[legal_mask(n)]})


if MAIN:
    print("family\tstates\tunique\tambiguous\tmax distinct cubes")
for name, gen in (FAMILIES.items() if MAIN else []):
    counts = [distinct(apply(SOLVED, gen())) for _ in range(N)]
    print("%s\t%d\t%d\t%d\t%d" % (name, N, sum(c == 1 for c in counts), sum(c > 1 for c in counts), max(counts)))
if MAIN:
    print("solved\t1\t%d" % distinct(SOLVED))
