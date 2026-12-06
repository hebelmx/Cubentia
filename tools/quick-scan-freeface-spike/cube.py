"""Cube tables for the free-face spike: URFDLB net, cubies, legality, moves, face adjacency."""
import itertools
import numpy as np

FACES = "URFDLB"
COL = "WRGYOB"  # colour index == face index (white U, red R, green F, yellow D, orange L, blue B)


def fl(s):
    return FACES.index(s[0]) * 9 + int(s[1]) - 1


CORN = [("U9", "R1", "F3"), ("U7", "F1", "L3"), ("U1", "L1", "B3"), ("U3", "B1", "R3"),
        ("D3", "F9", "R7"), ("D1", "L9", "F7"), ("D7", "B9", "L7"), ("D9", "R9", "B7")]
EDGE = [("U6", "R2"), ("U8", "F2"), ("U4", "L2"), ("U2", "B2"), ("D6", "R8"), ("D2", "F8"),
        ("D4", "L8"), ("D8", "B8"), ("F6", "R4"), ("F4", "L6"), ("B6", "L4"), ("B4", "R6")]
CI = np.array([[fl(x) for x in c] for c in CORN])
EI = np.array([[fl(x) for x in e] for e in EDGE])
CC = CI // 9
EC = EI // 9
CLUT = -np.ones((216, 2), int)
ELUT = -np.ones((36, 2), int)
for p in range(8):
    for t in range(3):
        a, b, c = [CC[p][(i + t) % 3] for i in range(3)]
        CLUT[a * 36 + b * 6 + c] = (p, t)
for p in range(12):
    for t in range(2):
        a, b = [EC[p][(i + t) % 2] for i in range(2)]
        ELUT[a * 6 + b] = (p, t)

# ROTIDX[k]: grid rotated by k quarter turns: rotated[p] = grid[ROTIDX[k][p]]
ROTIDX = [np.rot90(np.arange(9).reshape(3, 3), -k).reshape(9) for k in range(4)]
COMBOS = np.array(list(itertools.product(range(4), repeat=6)))
MID = [1, 5, 7, 3]  # mid-edge cell of side top, right, bottom, left
# SIDEMAP[k][s]: where side s of a grid lands after rotation k
SIDEMAP = [[MID.index(int(np.nonzero(ROTIDX[k] == MID[s])[0][0])) for s in range(4)] for k in range(4)]

# geometry of the net: per face normal, right, up
_GEO = {"U": ((0, 1, 0), (1, 0, 0), (0, 0, -1)), "F": ((0, 0, 1), (1, 0, 0), (0, 1, 0)),
        "R": ((1, 0, 0), (0, 0, -1), (0, 1, 0)), "B": ((0, 0, -1), (-1, 0, 0), (0, 1, 0)),
        "L": ((-1, 0, 0), (0, 0, 1), (0, 1, 0)), "D": ((0, -1, 0), (1, 0, 0), (0, 0, 1))}
_N = {f: np.array(_GEO[f][0]) for f in FACES}


def _pos(i):
    f = FACES[i // 9]
    n, r, u = (np.array(v) for v in _GEO[f])
    row, col = divmod(i % 9, 3)
    return n + r * (col - 1) - u * (row - 1), n


_POS = [_pos(i) for i in range(54)]
_LOOK = {(tuple(p), tuple(n)): i for i, (p, n) in enumerate(_POS)}
# NEI[f][side] = neighbour face index across side (top, right, bottom, left) of face f in the net
NEI = [[next(FACES.index(g) for g in FACES if (_N[g] == d).all())
        for d in (np.array(_GEO[f][2]), np.array(_GEO[f][1]), -np.array(_GEO[f][2]), -np.array(_GEO[f][1]))]
       for f in FACES]


def _move_perm(face):
    n = _N[face]
    ax = int(np.nonzero(n)[0][0])
    s = int(n[ax])
    a, b = [i for i in range(3) if i != ax]

    def rot(v):  # clockwise seen from outside
        w = v.copy()
        sign = s if (a, b) in ((1, 2), (2, 0), (0, 1)) else -s
        w[a], w[b] = sign * v[b], -sign * v[a]
        return w

    perm = np.arange(54)
    for i, (p, nn) in enumerate(_POS):
        if p[ax] * s >= 1:
            perm[_LOOK[(tuple(rot(p)), tuple(rot(nn)))]] = i
    return perm


MOVES = {f: _move_perm(f) for f in FACES}
SOLVED = np.repeat(np.arange(6), 9)


def apply(net, moves):
    net = np.array(net)
    for m in moves.split():
        n = {"": 1, "2": 2, "'": 3}[m[1:]]
        for _ in range(n):
            net = net[MOVES[m[0]]]
    return net


def to_str(net):
    return "".join(COL[x] for x in net)


def from_str(s):
    return np.array([COL.index(c) for c in s])


def parity(perm):
    perm = list(perm)
    s = 0
    for i in range(len(perm)):
        while perm[i] != i:
            j = perm[i]
            perm[i], perm[j] = perm[j], perm[i]
            s ^= 1
    return s


def legal_mask(N):
    """N: (m,54) colour indices. Returns bool mask of legal cubes (centres assumed home)."""
    c = CLUT[N[:, CI[:, 0]] * 36 + N[:, CI[:, 1]] * 6 + N[:, CI[:, 2]]]
    e = ELUT[N[:, EI[:, 0]] * 6 + N[:, EI[:, 1]]]
    ok = (c[..., 0] >= 0).all(1) & (e[..., 0] >= 0).all(1)
    ok &= (np.sort(c[..., 0], 1) == np.arange(8)).all(1) & (np.sort(e[..., 0], 1) == np.arange(12)).all(1)
    ok &= (c[..., 1].sum(1) % 3 == 0) & (e[..., 1].sum(1) % 2 == 0)
    for i in np.nonzero(ok)[0]:
        if parity(c[i, :, 0]) != parity(e[i, :, 0]):
            ok[i] = False
    return ok


TRUTH_RFLURF = "BBROWGYOGOWWGRBYRYOWWYGRBBRRRGGYWYYOWGGOORBYWGOOWBYBBR"
_t = to_str(apply(SOLVED, "R F L U R F"))
if _t != TRUTH_RFLURF:  # try the mirrored turn sense once, then insist
    MOVES = {f: np.argsort(MOVES[f]) for f in FACES}
    _t = to_str(apply(SOLVED, "R F L U R F"))
assert _t == TRUTH_RFLURF, _t
assert legal_mask(from_str(TRUTH_RFLURF)[None])[0]
