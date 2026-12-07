"""Free-order face scan back end (PC spike). Input: per-frame face reads (quad + 9 RGB); output: a legal cube or nothing.

No tracking between frames. Reads are grouped per face by colour pattern (any rotation), a palette is fitted to the
session, the six centres get six different colours, frames that show two faces vote on how the faces touch, and a
search over face rotations picks the legal cube (raw labels, else a per-cubie assignment).
"""
import itertools
import math
import numpy as np
from scipy.optimize import linear_sum_assignment
from cube import (COL, CI, EI, CC, EC, ROTIDX, COMBOS, SIDEMAP, NEI, legal_mask, parity)

# W R G Y O B, typical phone readings (seed only; the palette is refitted per session)
# Rule 1 (Story 10.41 fix): a two-face frame votes on how the faces touch only when both of its reads are clearly
# coloured: the colour margin of each read (FreeFaceAssembler.read_margin) is at least this.
VOTE_MIN_COLOUR_MARGIN = 5.0
# Rule 2 (Story 10.41 fix): a cube that is the only one that fits only because of the touch votes is accepted when the
# same cube has come out of this many decodes in a row.
VOTE_STABLE_DECODES = 3
NOM_RGB = np.array([[225, 230, 225], [210, 50, 45], [60, 210, 60], [225, 240, 10], [250, 115, 20], [40, 115, 205]])
RING = [0, 1, 2, 5, 8, 7, 6, 3]


def rgb2lab(rgb):
    c = np.asarray(rgb, float) / 255.0
    c = np.where(c <= 0.04045, c / 12.92, ((c + 0.055) / 1.055) ** 2.4)
    m = np.array([[0.4124, 0.3576, 0.1805], [0.2126, 0.7152, 0.0722], [0.0193, 0.1192, 0.9505]])
    xyz = c @ m.T / np.array([0.9505, 1.0, 1.089])
    f = np.where(xyz > 0.008856, np.cbrt(xyz), 7.787 * xyz + 16 / 116)
    return np.stack([116 * f[..., 1] - 16, 500 * (f[..., 0] - f[..., 1]), 200 * (f[..., 1] - f[..., 2])], -1)


def cdist(a, b):
    d = a - b
    return np.sqrt(0.25 * d[..., 0] ** 2 + d[..., 1] ** 2 + d[..., 2] ** 2)


NOM = rgb2lab(NOM_RGB)
# rolling the ring by 2k equals rotating the grid by k (sign fixed here)
_ROLL = -1 if all((np.arange(9)[ROTIDX[k]][RING] == np.roll(np.arange(9)[RING], -2 * k)).all() for k in range(4)) else 1
assert all((np.arange(9)[ROTIDX[k]][RING] == np.roll(np.arange(9)[RING], _ROLL * 2 * k)).all() for k in range(4))


def shared_sides(qa, qb, tol=0.30):
    """Quads as (4,2) clockwise corners. Returns (side of a, side of b) when they share an edge, else None."""
    ea = np.mean([np.linalg.norm(qa[i] - qa[(i + 1) % 4]) for i in range(4)])
    eb = np.mean([np.linalg.norm(qb[i] - qb[(i + 1) % 4]) for i in range(4)])
    best = None
    for i in range(4):
        for j in range(4):
            d = np.linalg.norm(qa[i] - qb[(j + 1) % 4]) + np.linalg.norm(qa[(i + 1) % 4] - qb[j])
            if best is None or d < best[0]:
                best = (d, i, j)
    return (best[1], best[2]) if best[0] < tol * (ea + eb) else None


def _rotation(ring, cons):
    """Best rotation of a read against a face pattern: (k, matches, sure). Sure: every rotation that would give a
    different face matches at least 2 stickers fewer."""
    a = [int((np.roll(ring, _ROLL * 2 * k) == cons).sum()) for k in range(4)]
    k = int(np.argmax(a))
    other = [a[j] for j in range(4) if not (np.roll(cons, 2 * (j - k)) == cons).all()]
    return k, a[k], (not other) or a[k] - max(other) >= 2


def _warm(lab):
    """Orders red before orange: hue angle plus half the lightness."""
    return math.degrees(math.atan2(lab[2], lab[1])) + 0.5 * lab[0]


class Result:
    def __init__(self, kind, net, changed, margin, support, fixed_faces, alternatives):
        self.kind, self.net, self.changed, self.margin = kind, net, changed, margin
        self.support, self.fixed_faces, self.alternatives = support, fixed_faces, alternatives
        # one legal cube with the touch votes, more than one without them (set by FreeFaceAssembler.decode)
        self.by_votes = False

    def accepted(self, max_changed=0, min_margin=100.0):
        """Stateless part of the rule; FreeFaceAssembler.accept adds the two-colour-pattern rule."""
        if self.net is None or self.alternatives > 1:
            return False
        return self.kind == "hard" or (self.changed <= max_changed and self.margin >= min_margin)


_OPP = {"W": "Y", "Y": "W", "R": "O", "O": "R", "G": "B", "B": "G"}


def two_colour_pattern(net):
    """Every face shows only its own colour and the opposite one (solved, checkerboards, half-turn patterns).
    On these a misread sticker pair can give another legal cube, so legality is weak evidence."""
    return all(net[f * 9 + p] in (net[f * 9 + 4], _OPP[net[f * 9 + 4]]) for f in range(6) for p in range(9))


class FreeFaceAssembler:
    def __init__(self, min_support=3, cap=80, window=600, use_adjacency=True, soft=False, balanced=True, anchor=True, sure_votes=True,
                 min_votes=3):
        self.balanced, self.anchor, self.sure_votes, self.min_votes = balanced, anchor, sure_votes, min_votes
        self.min_support, self.cap, self.window = min_support, cap, window
        self.use_adjacency, self.soft = use_adjacency, soft
        self.lab, self.frame, self.quad, self.colour = [], [], [], []
        self._streak = (None, 0)

    def accept(self, res, stable=4, vote_stable=VOTE_STABLE_DECODES):
        """Call once per decode, in order. Accepts a cube that is legal exactly as read and the only one that fits.
        When it is the only one only because of the touch votes (res.by_votes), it needs the same cube vote_stable
        decodes in a row. On a two-colour pattern it also needs every sticker nearest to its own colour, or the same
        cube 4 decodes in a row. Another cube, or a decode that is not unique, starts the count again."""
        if res is None or res.net is None or res.kind != "hard" or res.alternatives > 1:
            self._streak = (None, 0)
            return False
        self._streak = (res.net, self._streak[1] + 1 if self._streak[0] == res.net else 1)
        if res.by_votes and self._streak[1] < vote_stable:
            return False
        if not two_colour_pattern(res.net):
            return True
        return (res.lmargin is not None and res.lmargin >= 0) or self._streak[1] >= stable

    def add(self, frame_index, quad, rgb9, colour_ok=True):
        """colour_ok=False: a weak read (oblique, low quality); it never votes on colours, only on how faces touch."""
        self.lab.append(rgb2lab(np.asarray(rgb9, float).reshape(9, 3)))
        self.frame.append(frame_index)
        self.quad.append(np.asarray(quad, float).reshape(4, 2))
        self.colour.append(bool(colour_ok))

    def _palette(self, x, seed=None):
        p = (NOM if seed is None else seed).copy()
        for _ in range(12):
            lab = cdist(x[:, None, :], p[None]).argmin(1)
            p = np.array([np.median(x[lab == j], 0) if (lab == j).sum() >= 3 else p[j] for j in range(6)])
        return p

    def _group(self, obs, strong, pal):
        """Labels every cell with the palette, groups strong reads per face by ring pattern, gives centres colours.
        The last item returned says which reads have a certain rotation in this grouping."""
        sure = {}
        dall = cdist(obs[:, :, None, :], pal[None, None])
        lab = dall.argmin(2)
        ring = lab[:, RING]
        clusters = []
        member = {}
        cen_lab = lab[:, 4]
        for i in np.nonzero(strong)[0]:
            best = (-1, -1, None, 0)  # (ring matches + centre match, ring matches, cluster, rotation)
            for ci, c in enumerate(clusters):
                cm = int(cen_lab[i] == c["cen"])
                for k in range(4):
                    a = int((np.roll(ring[i], _ROLL * 2 * k) == c["cons"]).sum())
                    if (a + cm, a) > best[:2]:
                        best = (a + cm, a, ci, k)
            tot, a, bc, bk = best
            # same face: the centre and 7 of 8 outer stickers. The centre must match: on half-turn patterns opposite
            # faces have the same outer stickers.
            if bc is not None and tot - a == 1 and a >= 7:
                c = clusters[bc]
                c["m"].append((i, bk))
                member[i] = (bc, bk)
                if len(c["m"]) <= 30 or len(c["m"]) % 10 == 0:
                    recent = c["m"][-self.cap:]
                    al = np.stack([np.roll(ring[a_], _ROLL * 2 * k_) for a_, k_ in recent])
                    c["cons"] = np.array([np.bincount(al[:, q], minlength=6).argmax() for q in range(8)])
                    c["cen"] = int(np.bincount(cen_lab[[a_ for a_, _ in recent]], minlength=6).argmax())
            elif bc is None or a <= 5 or tot == a:  # another face: 3+ outer stickers differ, or the centre does
                clusters.append({"cons": ring[i].copy(), "cen": int(cen_lab[i]), "m": [(i, 0)]})
                member[i] = (len(clusters) - 1, 0)
        order = sorted(range(len(clusters)), key=lambda ci: -len(clusters[ci]["m"]))
        order = [ci for ci in order if len(clusters[ci]["m"]) >= self.min_support][:6]
        if len(order) < 6:
            return None
        for i, (ci, k) in list(member.items()):  # which reads have a rotation that is certain (they may vote on touch)
            sure[i] = _rotation(ring[i], clusters[ci]["cons"])[2]
        cen = np.stack([np.median(dall[[i for i, _ in clusters[ci]["m"][-self.cap:]], 4, :], 0) for ci in order])
        _, face_of = linear_sum_assignment(cen)
        cl_face = {ci: int(face_of[j]) for j, ci in enumerate(order)}
        cmed = np.zeros((6, 3))  # median centre colour per face
        for ci in order:
            cmed[cl_face[ci]] = np.median(obs[[i for i, _ in clusters[ci]["m"][-self.cap:]], 4], 0)
        if False:  # superseded by _named
            for ci in order:
                cl_face[ci] = {1: 4, 4: 1}.get(cl_face[ci], cl_face[ci])
            cmed[[1, 4]] = cmed[[4, 1]]
        return dall, ring, clusters, member, order, cl_face, cmed, sure

    def decode(self):
        n0 = max(0, len(self.lab) - self.window)
        obs = np.array(self.lab[n0:])
        strong = np.array(self.colour[n0:])
        if strong.sum() < 6 * self.min_support:
            return None
        x = obs[strong].reshape(-1, 3)
        pal = self._palette(x)
        g = self._group(obs, strong, pal)
        if g is None:
            return None
        if self.anchor:  # group again with the six named colours: the first palette can merge two colours
            self._named(obs, g[2], g[4], g[5])
            g2 = self._group(obs, strong, self.protos)
            if g2 is not None:
                g = g2
        # the certain reads are those of the grouping that is kept
        dall, ring, clusters, member, order, cl_face, _, self._sure = g
        self.g, self.pal = g, pal  # kept for inspection
        d = np.zeros((6, 9, 6))
        full = np.zeros((6, 9), int)
        support = [0] * 6
        for ci in order:
            f = cl_face[ci]
            mem = clusters[ci]["m"][-self.cap:]
            d[f] = np.median(np.stack([dall[i][ROTIDX[k]] for i, k in mem]), 0)
            full[f] = d[f].argmin(1)
            full[f][4] = f
            support[f] = len(mem)
        if self.use_adjacency:  # weak reads join a face only for the touch votes
            for i in np.nonzero(~strong)[0]:
                sc = sorted(((_rotation(ring[i], clusters[ci]["cons"]), ci) for ci in order), key=lambda v: -v[0][1])
                (k1, a1, sure), c1 = sc[0]
                if a1 >= 5 and a1 - sc[1][0][1] >= 2:
                    member[i] = (c1, k1)
                    self._sure[i] = sure
        if self.anchor:
            full, d, support = self._named(obs, clusters, order, cl_face)
        elif self.balanced:
            full, d = self._balanced(obs, clusters, order, cl_face, pal)
        self.full = full  # kept for inspection; read_margin uses it
        self._obs, self._member, self._clface = obs, member, cl_face
        mask, fixed = self._adjacency_mask(n0, member, cl_face)
        res = self._search(full, d, support, mask, fixed)
        if res.kind == "hard" and res.alternatives == 1 and fixed > 0:
            res.by_votes = self._search(full, d, support, np.ones(len(COMBOS), bool), 0).alternatives > 1
        res.lmargin = getattr(self, "lmargin", None) if self.anchor else None
        return res

    def _named(self, obs, clusters, order, cl_face):
        """Six groups of nine stickers, one around each centre; the groups are then named by colour order, not by
        fixed values: the least colourful is white, the rest by hue are red, orange, yellow, green, blue.
        Rewrites cl_face. Returns labels (6,9), distances (6,9,6) and support, all indexed by named face."""
        mems = [clusters[ci]["m"][-self.cap:] for ci in order]
        med = np.stack([np.median(np.stack([obs[i][ROTIDX[k]] for i, k in mem]), 0) for mem in mems])
        others = np.delete(med, 4, 1).reshape(48, 3)
        protos = med[:, 4].copy()
        lab = None
        for _ in range(6):
            cost = cdist(others[:, None, :], protos[None])
            r, c = linear_sum_assignment(np.repeat(cost, 8, 1))
            lab = np.empty(48, int)
            lab[r] = c // 8
            protos = np.array([np.median(np.vstack([others[lab == j], med[j:j + 1, 4]]), 0) for j in range(6)])
        chroma = np.hypot(protos[:, 1], protos[:, 2])
        white = int(chroma.argmin())
        hue = (np.degrees(np.arctan2(protos[:, 2], protos[:, 1])) + 45.0) % 360.0
        rest = sorted((j for j in range(6) if j != white), key=lambda j: hue[j])
        name = np.empty(6, int)
        name[white] = 0
        for j, colour in zip(rest, (1, 4, 3, 2, 5)):  # red, orange, yellow, green, blue
            name[j] = colour
        self.protos = protos[np.argsort(name)]
        grp = np.insert(lab.reshape(6, 8), 4, np.arange(6), 1)
        dist = cdist(med[:, :, None, :], self.protos[None, None])
        own = np.take_along_axis(dist, name[grp][:, :, None], 2)[:, :, 0]
        gap = np.sort(np.where(np.arange(6)[None, None] == name[grp][:, :, None], np.inf, dist), 2)[:, :, 0] - own
        # colour margin: how much closer the weakest sticker is to its colour than to the next one (centres excluded)
        self.lmargin = float(np.delete(gap, 4, 1).min())
        full, d, support = np.zeros((6, 9), int), np.zeros((6, 9, 6)), [0] * 6
        for j, ci in enumerate(order):
            cl_face[ci] = int(name[j])
            full[name[j]], d[name[j]], support[name[j]] = name[grp[j]], dist[j], len(mems[j])
        return full, d, support

    def _balanced(self, obs, clusters, order, cl_face, pal):
        """Per-face median colours, then exactly nine stickers per colour (centres fixed), prototypes refitted."""
        med = np.zeros((6, 9, 3))
        for ci in order:
            mem = clusters[ci]["m"][-self.cap:]
            med[cl_face[ci]] = np.median(np.stack([obs[i][ROTIDX[k]] for i, k in mem]), 0)
        others = np.delete(med, 4, 1).reshape(48, 3)
        protos = pal.copy()
        lab = None
        for _ in range(4):
            cost = cdist(others[:, None, :], protos[None])
            r, c = linear_sum_assignment(np.repeat(cost, 8, 1))
            lab = np.empty(48, int)
            lab[r] = c // 8
            protos = np.array([np.median(np.vstack([others[lab == j], med[j:j + 1, 4]]), 0) for j in range(6)])
        full = np.insert(lab.reshape(6, 8), 4, np.arange(6), 1)
        return full, cdist(med[:, :, None, :], protos[None, None])

    def read_margin(self, i):
        """Colour margin of one read (index in the decode window) against the face it was grouped with: the median
        over its 9 cells of (distance to the nearest other named colour - distance to the colour that cell has on
        the face). Near 0 or negative: the read lies between two colours and may belong to another face."""
        ci, k = self._member[i]
        expected = self.full[self._clface[ci]]
        dist = cdist(self._obs[i][ROTIDX[k]][:, None, :], self.protos[None])
        own = dist[np.arange(9), expected]
        dist[np.arange(9), expected] = np.inf
        return float(np.median(dist.min(1) - own))

    def _adjacency_mask(self, n0, member, cl_face):
        """Frames showing two grouped faces that share an edge vote on (side of a, side of b) in group frames.
        With named colours (anchor), a pair votes only when both reads have a colour margin of at least
        VOTE_MIN_COLOUR_MARGIN."""
        mask = np.ones(len(COMBOS), bool)
        if not self.use_adjacency:
            return mask, 0
        by_frame = {}
        for i in member:
            by_frame.setdefault(self.frame[n0 + i], []).append(i)
        votes = {}  # (face, neighbour) -> {side of face that touches the neighbour: count}; one vote per read
        for idx in by_frame.values():
            for a, b in itertools.combinations(idx, 2):
                (ca, ka), (cb, kb) = member[a], member[b]
                if ca == cb or ca not in cl_face or cb not in cl_face:
                    continue
                sh = shared_sides(self.quad[n0 + a], self.quad[n0 + b])
                if sh is None:
                    continue
                fa, fb = cl_face[ca], cl_face[cb]
                if self.anchor and min(self.read_margin(a), self.read_margin(b)) < VOTE_MIN_COLOUR_MARGIN:
                    continue
                for i, f, g, k, s in ((a, fa, fb, ka, sh[0]), (b, fb, fa, kb, sh[1])):
                    if self._sure.get(i, False) or not self.sure_votes:
                        v = votes.setdefault((f, g), {})
                        v[SIDEMAP[k][s]] = v.get(SIDEMAP[k][s], 0) + 1
        self.votes = votes  # kept for inspection
        allowed = {}
        for (f, g), v in votes.items():
            s, n = max(v.items(), key=lambda kv: kv[1])
            if n < self.min_votes or n < 0.7 * sum(v.values()) or g not in NEI[f]:
                continue
            ks = {k for k in range(4) if NEI[f][SIDEMAP[k][s]] == g}
            allowed[f] = allowed[f] & ks if f in allowed else ks
        fixed = 0
        self.allowed = allowed  # kept for inspection
        for f, ks in allowed.items():
            if not ks:  # neighbours disagree about this face: no evidence
                continue
            m2 = mask & np.isin(COMBOS[:, f], list(ks))
            if m2.any():
                mask = m2
                fixed += 1
        return mask, fixed

    def _search(self, full, d, support, mask, fixed):
        combos = COMBOS[mask]
        nets = np.stack([np.stack([full[f][ROTIDX[k]] for k in range(4)]) for f in range(6)])
        n = np.concatenate([nets[f][combos[:, f]] for f in range(6)], 1)
        ok = legal_mask(n)
        sols = sorted({"".join(COL[x] for x in row) for row in n[ok]})
        if sols:
            r = Result("hard", sols[0], 0, float("inf"), support, fixed, len(sols))
            r.sols = sols
            return r
        if not self.soft:
            return Result("none", None, 0, 0.0, support, fixed, 0)
        dr = np.stack([np.stack([d[f][ROTIDX[k]] for k in range(4)]) for f in range(6)])

        def table(idx, pc, m):
            k = idx.shape[1]
            rots = list(itertools.product(range(4), repeat=k))
            cost = np.empty((m, len(rots), m))
            tw = np.empty((m, len(rots), m), int)
            for pos in range(m):
                for ri, rt in enumerate(rots):
                    rows = [dr[idx[pos][i] // 9, rt[i], idx[pos][i] % 9] for i in range(k)]
                    v = np.stack([sum(rows[i][pc[:, (i + t) % k]] for i in range(k)) for t in range(k)])
                    cost[pos, ri] = v.min(0)
                    tw[pos, ri] = v.argmin(0)
            return cost, tw

        cct, ctt = table(CI, CC, 8)
        eet, ett = table(EI, EC, 12)
        cf, ef = CI // 9, EI // 9
        best = []
        for combo in combos:
            cr = combo[cf[:, 0]] * 16 + combo[cf[:, 1]] * 4 + combo[cf[:, 2]]
            er = combo[ef[:, 0]] * 4 + combo[ef[:, 1]]
            cc, ct = cct[np.arange(8), cr], ctt[np.arange(8), cr]
            ee, et = eet[np.arange(12), er], ett[np.arange(12), er]
            _, c1 = linear_sum_assignment(cc)
            _, c2 = linear_sum_assignment(ee)
            r8, r12 = np.arange(8), np.arange(12)
            if ct[r8, c1].sum() % 3 or et[r12, c2].sum() % 2 or parity(c1) != parity(c2):
                continue
            best.append((cc[r8, c1].sum() + ee[r12, c2].sum(), tuple(combo), tuple(c1), tuple(c2)))
        if not best:
            return Result("none", None, 0, 0.0, support, fixed, 0)
        best.sort()
        uniq = []
        for cost, combo, c1, c2 in best[:200]:
            combo = np.array(combo)
            cr = combo[cf[:, 0]] * 16 + combo[cf[:, 1]] * 4 + combo[cf[:, 2]]
            er = combo[ef[:, 0]] * 4 + combo[ef[:, 1]]
            net = [None] * 54
            for f in range(6):
                net[f * 9 + 4] = f
            for pos in range(8):
                t = ctt[pos, cr[pos], c1[pos]]
                for i in range(3):
                    net[CI[pos][i]] = CC[c1[pos]][(i + t) % 3]
            for pos in range(12):
                t = ett[pos, er[pos], c2[pos]]
                for i in range(2):
                    net[EI[pos][i]] = EC[c2[pos]][(i + t) % 2]
            s = "".join(COL[x] for x in net)
            if s not in [u[1] for u in uniq]:
                uniq.append((cost, s))
            if len(uniq) == 2:
                break
        margin = uniq[1][0] - uniq[0][0] if len(uniq) > 1 else 999.0
        dec = np.array([COL.index(ch) for ch in uniq[0][1]]).reshape(6, 9)
        changed = sum(min(int((full[f][ROTIDX[k]] != dec[f]).sum()) for k in range(4)) for f in range(6))
        return Result("soft", uniq[0][1], changed, float(margin), support, fixed, 1)
