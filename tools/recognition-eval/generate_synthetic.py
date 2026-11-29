#!/usr/bin/env python3
"""
Synthetic recognition scenes for P8A (SRS P8A-FR-02 / FR-03 test infrastructure).

Renders photographs-like images of ArUco gate blocks (DICT_4X4_50) joined by dark wires on a
light surface, plus a ground-truth file per image. Output is deterministic (fixed seeds), so
no images need to be stored in the repository:

    python3 generate_synthetic.py OUT_DIR

Each scene writes OUT_DIR/<name>.png and OUT_DIR/<name>.expected.json:

    {
      "image": "...png", "category": "...", "synthetic": true,
      "markers": [{"id": 0, "cx": .., "cy": .., "angle": deg, "side": px}],
      "graph": {"nodes": [...types left to right...], "links": [[src,"Z",dst,pin]],
                "inputs": [[[node,pin],...]], "outputs": [[node,"Z"]], "issues": [[kind,"node_1,node_2"]]}
    }

The ground truth encodes the *intended* circuit semantics agreed for IR v1 (see SDD Section 6):
no invented ports; unwired pins and contention are issues.

IMPORTANT: synthetic images measure the software pipeline under controlled conditions only.
They do not replace the SRS baseline image set of real photographs taken on the approved
device under CC-01..CC-06 (put those in dataset/real/ with hand-written .expected.json files).
"""
import json
import math
import os
import sys

import cv2
import numpy as np

GATES = {"AND": (0, 2), "OR": (1, 2), "NOT": (2, 1), "NAND": (3, 2), "NOR": (4, 2), "XOR": (5, 2)}
ARUCO = cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_50)
BG, BLOCK, INK = 200, 250, 30
PIN_Y = 0.3          # wire ends at local y = -/+0.3 marker sides (see TestBoard.kt)
END_X = 0.85         # wire ends 0.85 marker sides from the centre, just outside the marker


class Gate:
    def __init__(self, kind, cx, cy, rot=0.0, side=90):
        self.kind, self.cx, self.cy, self.rot, self.s = kind, cx, cy, rot, side
        self.id, self.inputs = GATES[kind]

    def p(self, lx, ly):
        c, s = math.cos(math.radians(self.rot)), math.sin(math.radians(self.rot))
        return (self.cx + self.s * (lx * c - ly * s), self.cy + self.s * (lx * s + ly * c))

    def pin(self, name):
        if name == "Z":
            return self.p(END_X, 0)
        if self.inputs == 1:
            return self.p(-END_X, 0)
        return self.p(-END_X, -PIN_Y if name == "A" else PIN_Y)

    def stub(self, name, d=1.6):
        if name == "Z":
            return self.p(d, 0)
        if self.inputs == 1:
            return self.p(-d, 0)
        return self.p(-d, -PIN_Y if name == "A" else PIN_Y)


def draw_block(img, g):
    # white tile 1.7 s wide (no dark outline: an outline would look like a wire)
    corners = np.array([g.p(x, y) for x, y in [(-.85, -.85), (.85, -.85), (.85, .85), (-.85, .85)]], np.float32)
    cv2.fillConvexPoly(img, corners.astype(np.int32), BLOCK, lineType=cv2.LINE_AA)
    n = 120
    m = cv2.aruco.generateImageMarker(ARUCO, g.id, n, borderBits=1)
    src = np.array([[0, 0], [n, 0], [n, n], [0, n]], np.float32)
    dst = np.array([g.p(x, y) for x, y in [(-.5, -.5), (.5, -.5), (.5, .5), (-.5, .5)]], np.float32)
    H = cv2.getPerspectiveTransform(src, dst)
    warped = cv2.warpPerspective(m, H, (img.shape[1], img.shape[0]), flags=cv2.INTER_LINEAR, borderValue=255)
    mask = cv2.warpPerspective(np.full((n, n), 255, np.uint8), H, (img.shape[1], img.shape[0]))
    img[mask > 127] = warped[mask > 127]


def draw_wire(img, pts, width):
    pts = np.array([[round(x), round(y)] for x, y in pts], np.int32)
    cv2.polylines(img, [pts], False, INK, width, lineType=cv2.LINE_AA)


def finish(img, rng, *, gain=1.0, offset=0, gradient=0.0, blur=0.8, noise=3.0, jpeg=None):
    f = img.astype(np.float32)
    if gradient:
        h, w = f.shape
        f *= (1.0 - gradient) + gradient * np.tile(np.linspace(0, 1, w, dtype=np.float32), (h, 1))
    f = f * gain + offset
    if blur:
        f = cv2.GaussianBlur(f, (0, 0), blur)
    f += rng.normal(0, noise, f.shape).astype(np.float32)
    out = np.clip(f, 0, 255).astype(np.uint8)
    if jpeg:
        ok, enc = cv2.imencode(".jpg", out, [cv2.IMWRITE_JPEG_QUALITY, jpeg])
        out = cv2.imdecode(enc, cv2.IMREAD_GRAYSCALE)
    return out


def board_order(gates):
    """Gate order in the circuit's own frame: the same rule as gatesLeftToRight in GateLibrary.kt.

    Every gate marker gives a direction (its own "right", the way it is turned). The board direction is the one most
    markers agree with (largest sum of cosines, a tie goes to the lowest marker ID), averaged over the markers within
    45 degrees of it. Gates are then ordered by position along that direction; gates whose positions along it differ
    by less than 0.3 of a marker side form a column and are ordered top to bottom, then by marker ID.
    Returns the indices of the recognised gates in IR order (node_1, node_2, ...).
    """
    known = [i for i, g in enumerate(gates) if g.kind in GATES]
    if len(known) < 2:
        return known
    dirs = [(gates[i].id, math.cos(math.radians(gates[i].rot)), math.sin(math.radians(gates[i].rot))) for i in known]
    scored = [(d, sum(d[1] * e[1] + d[2] * e[2] for e in dirs)) for d in dirs]
    top = max(sc for _, sc in scored)
    best = min((d for d, sc in scored if sc >= top - 1e-3), key=lambda d: d[0])
    sx = sum(e[1] for e in dirs if best[1] * e[1] + best[2] * e[2] >= 0.70710678)
    sy = sum(e[2] for e in dirs if best[1] * e[1] + best[2] * e[2] >= 0.70710678)
    n = math.hypot(sx, sy)
    ux, uy = (best[1], best[2]) if n < 1e-6 else (sx / n, sy / n)
    along = lambda i: gates[i].cx * ux + gates[i].cy * uy
    across = lambda i: gates[i].cx * -uy + gates[i].cy * ux
    side = sorted(gates[i].s for i in known)[len(known) // 2]
    ordered = sorted(known, key=lambda i: (along(i), gates[i].id))
    out, k = [], 0
    while k < len(ordered):
        j = k + 1
        while j < len(ordered) and along(ordered[j]) - along(ordered[k]) < 0.3 * side:
            j += 1
        out += sorted(ordered[k:j], key=lambda i: (across(i), gates[i].id))
        k = j
    return out


def truth(gates, wires):
    """Intended IR v1 semantics. wires: list of (terminal list [(gate_index, 'A'|'B'|'Z')], has_free_end)."""
    known = board_order(gates)
    name = {gi: f"node_{k + 1}" for k, gi in enumerate(known)}
    links, inputs, outputs, issues = [], [], [], []
    driven, used = {}, set()
    for terms, free in wires:
        if not terms:          # extra branch of a wire already described elsewhere
            continue
        outs = [t for t in terms if t[1] == "Z"]
        ins = [t for t in terms if t[1] != "Z"]
        if outs and ins:
            for o in outs:
                for i in ins:
                    links.append([name[o[0]], "Z", name[i[0]], i[1]])
            if len(outs) > 1:
                issues.append(["CONTENTION", ",".join(sorted(name[o[0]] for o in outs))])
        elif len(outs) > 1:
            issues.append(["CONTENTION_NO_LOAD", ",".join(sorted(name[o[0]] for o in outs))])
        elif outs:
            outputs.append([name[outs[0][0]], "Z"])
        else:
            inputs.append(sorted([name[i[0]], i[1]] for i in ins))
        for o in outs:
            used.add(o[0])
        for i in ins:
            driven[(i[0], i[1])] = driven.get((i[0], i[1]), 0) + 1
    for gi in known:
        g = gates[gi]
        pins = ["A"] if g.inputs == 1 else ["A", "B"]
        for p in pins:
            n = driven.get((gi, p), 0)
            if n == 0:
                issues.append(["UNWIRED_INPUT", name[gi]])
            elif n > 1:
                issues.append(["MULTIPLE_DRIVERS", name[gi]])
        if gi not in used:
            issues.append(["UNWIRED_OUTPUT", name[gi]])
    return {
        "nodes": [gates[i].kind for i in known],
        "links": sorted(links), "inputs": sorted(inputs), "outputs": sorted(outputs), "issues": sorted(issues),
    }


def render(path_base, category, gates, wires_geom, wires_truth, rng, size=(1600, 1200), width=3, turn=0, **fx):
    """turn = 0, 90, 180 or 270: the finished picture is then turned clockwise by that much, as if the sheet or the
    phone were rotated. The expected graph does not change (it never depends on orientation); only the marker
    positions and angles in the expected file follow the turn."""
    w, h = size
    img = np.full((h, w), BG, np.uint8)
    for g in gates:
        draw_block(img, g)
    for pts in wires_geom:
        draw_wire(img, pts, width)
    out = finish(img, rng, **fx)
    cv2.imwrite(path_base + ".png", out)
    if turn:
        code = {90: cv2.ROTATE_90_CLOCKWISE, 180: cv2.ROTATE_180, 270: cv2.ROTATE_90_COUNTERCLOCKWISE}[turn]
        out = cv2.rotate(out, code)
        cv2.imwrite(path_base + ".png", out)

    def turned(x, y):
        return {0: (x, y), 90: (h - y, x), 180: (w - x, h - y), 270: (y, w - x)}[turn]
    expected = {
        "image": os.path.basename(path_base) + ".png",
        "category": category,
        "synthetic": True,
        "render": {"wire_px": width, **{k: v for k, v in fx.items()}},
        "markers": [{"id": g.id, "cx": round(turned(g.cx, g.cy)[0], 1), "cy": round(turned(g.cx, g.cy)[1], 1),
                     "angle": (g.rot + turn) % 360, "side": g.s} for g in gates],
        "graph": truth(gates, wires_truth),
    }
    with open(path_base + ".expected.json", "w") as f:
        json.dump(expected, f, indent=2)


# ---- wire helpers (geometry + truth together) ----
def in_wire(g, gi, pin, length=3.0):
    y = 0 if g.inputs == 1 else (-PIN_Y if pin == "A" else PIN_Y)
    return [g.p(-length, y), g.pin(pin)], ([(gi, pin)], True)


def out_wire(g, gi, length=3.0):
    return [g.pin("Z"), g.p(length, 0)], ([(gi, "Z")], True)


def full(g, gi):
    pins = ["A"] if g.inputs == 1 else ["A", "B"]
    return [in_wire(g, gi, p) for p in pins] + [out_wire(g, gi)]


def link(a, ai, b, bi, pin):
    s0, s1 = a.stub("Z"), b.stub(pin)
    mid = (s0[0] + s1[0]) / 2
    pts = [a.pin("Z"), s0, (mid, s0[1]), (mid, s1[1]), s1, b.pin(pin)]
    return pts, ([(ai, "Z"), (bi, pin)], False)


def scene(out, name, category, gates, parts, rng, **kw):
    geom = [p[0] for p in parts]
    tr = [p[1] for p in parts]
    render(os.path.join(out, name), category, gates, geom, tr, rng, **kw)


def main(out):
    os.makedirs(out, exist_ok=True)
    rng = np.random.default_rng(2026)

    # 1. every approved gate type, single, fully wired
    for k, kind in enumerate(GATES):
        g = Gate(kind, 800, 600)
        scene(out, f"t{k + 1:02d}_{kind.lower()}", "gate-type", [g], full(g, 0), rng)

    # 2. orientations
    for k, rot in enumerate([15, 30, 45, 90, 180]):
        g = Gate("AND", 800, 600, rot)
        scene(out, f"r{k + 1:02d}_and_rot{rot}", "orientation", [g], full(g, 0), rng)

    # 3. multi-gate circuits
    a, n = Gate("AND", 500, 600), Gate("NOT", 1050, 600)
    scene(out, "m01_and_not", "multi-gate", [a, n],
          [in_wire(a, 0, "A"), in_wire(a, 0, "B"), link(a, 0, n, 1, "A"), out_wire(n, 1)], rng)

    a, nd, o = Gate("AND", 450, 380), Gate("NAND", 480, 820), Gate("OR", 1050, 600)
    scene(out, "m02_tree", "multi-gate", [a, nd, o],
          [in_wire(a, 0, "A"), in_wire(a, 0, "B"), in_wire(nd, 1, "A"), in_wire(nd, 1, "B"),
           link(a, 0, o, 2, "A"), link(nd, 1, o, 2, "B"), out_wire(o, 2)], rng)

    t, b = Gate("AND", 900, 400), Gate("OR", 960, 800)
    jx, jy = t.p(-2.2, 0)[0], 600
    fan = ([t.pin("B"), t.stub("B"), (jx, t.stub("B")[1]), (jx, jy), (jx - 400, jy)],
           ([(0, "B")], True))
    fan2 = ([(jx, jy), (jx, b.stub("A")[1]), b.stub("A"), b.pin("A")], ([(1, "A")], False))
    # one physical wire: merge truth of both branches
    fan_truth = ([(0, "B"), (1, "A")], True)
    scene(out, "m03_fanout_input", "multi-gate", [t, b],
          [(fan[0], fan_truth), (fan2[0], ([], False)), in_wire(t, 0, "A"), in_wire(b, 1, "B"),
           out_wire(t, 0), out_wire(b, 1)], rng)

    g1, g2 = Gate("NOR", 450, 600), Gate("XOR", 1150, 600)
    scene(out, "m04_two_outputs", "multi-gate", [g1, g2], full(g1, 0) + full(g2, 1), rng)

    s = 70
    c = [Gate("AND", 250, 600, side=s), Gate("OR", 650, 600, side=s), Gate("NAND", 1050, 600, side=s), Gate("NOT", 1450, 600, side=s)]
    parts = [in_wire(c[0], 0, "A"), in_wire(c[0], 0, "B"), link(c[0], 0, c[1], 1, "A"), link(c[1], 1, c[2], 2, "A"),
             link(c[2], 2, c[3], 3, "A"), out_wire(c[3], 3)]
    for gi in (1, 2):   # B inputs fed from below
        g = c[gi]
        parts.append(([g.pin("B"), g.stub("B"), (g.stub("B")[0], g.cy + 3.5 * s)], ([(gi, "B")], True)))
    scene(out, "m05_chain4", "multi-gate", c, parts, rng, size=(1800, 1200))

    # 4. eight gates (boundary)
    kinds = ["AND", "OR", "NOT", "NAND", "NOR", "XOR", "AND", "NOT"]
    s = 60
    g8 = [Gate(k, 260 + (i % 4) * 480, 380 + (i // 4) * 640, side=s) for i, k in enumerate(kinds)]
    parts = [p for i, g in enumerate(g8) for p in full(g, i)]
    scene(out, "e01_eight_independent", "eight-gates", g8, parts, rng, size=(2000, 1400))

    parts = []
    g8 = [Gate("AND", 250, 350, side=s), Gate("NOT", 600, 350, side=s), Gate("OR", 1150, 350, side=s), Gate("NOT", 1500, 350, side=s),
          Gate("NAND", 250, 1050, side=s), Gate("NOT", 600, 1050, side=s), Gate("XOR", 1150, 1050, side=s), Gate("NOT", 1500, 1050, side=s)]
    for a_i in (0, 2, 4, 6):
        a, nn = g8[a_i], g8[a_i + 1]
        parts += [in_wire(a, a_i, "A"), in_wire(a, a_i, "B"), link(a, a_i, nn, a_i + 1, "A"), out_wire(nn, a_i + 1)]
    scene(out, "e02_eight_pairs", "eight-gates", g8, parts, rng, size=(2000, 1400))

    # 5. lighting / image quality within CC-01..CC-06
    def and_not(name, **fx):
        a, n = Gate("AND", 500, 600), Gate("NOT", 1050, 600)
        scene(out, name, "lighting", [a, n],
              [in_wire(a, 0, "A"), in_wire(a, 0, "B"), link(a, 0, n, 1, "A"), out_wire(n, 1)], rng, **fx)
    and_not("l01_dim", gain=0.55)
    and_not("l02_bright_low_contrast", gain=0.8, offset=50)
    and_not("l03_side_gradient", gradient=0.5)
    and_not("l04_soft_focus", blur=2.0)
    and_not("l05_noise_jpeg", noise=10.0, jpeg=70)

    # 6. ambiguous / incomplete connections
    a = Gate("AND", 800, 600)
    scene(out, "a01_unwired_input_b", "ambiguous", [a], [in_wire(a, 0, "A"), out_wire(a, 0)], rng)

    a, o = Gate("AND", 600, 350), Gate("OR", 630, 850)
    jx = a.stub("Z")[0] + 60
    net = ([a.pin("Z"), a.stub("Z"), (jx, a.cy), (jx, o.cy), o.stub("Z"), o.pin("Z")], ([(0, "Z"), (1, "Z")], False))
    scene(out, "a02_outputs_shorted", "ambiguous", [a, o],
          [in_wire(a, 0, "A"), in_wire(a, 0, "B"), in_wire(o, 1, "A"), in_wire(o, 1, "B"), net], rng)

    a, o, n = Gate("AND", 450, 350), Gate("OR", 480, 850), Gate("NOT", 1150, 600)
    jx = a.stub("Z")[0] + 80
    net1 = [a.pin("Z"), a.stub("Z"), (jx, a.cy), (jx, n.cy), n.stub("A"), n.pin("A")]
    net2 = [o.pin("Z"), o.stub("Z"), (jx, o.cy), (jx, n.cy)]
    scene(out, "a03_contention_with_load", "ambiguous", [a, o, n],
          [in_wire(a, 0, "A"), in_wire(a, 0, "B"), in_wire(o, 1, "A"), in_wire(o, 1, "B"),
           (net1, ([(0, "Z"), (1, "Z"), (2, "A")], False)), (net2, ([], False)), out_wire(n, 2)], rng)

    a = Gate("AND", 800, 600)
    passing = ([a.p(-0.95, -3.0), a.p(-0.95, 3.0)], ([], False))
    scene(out, "a04_wire_passing_by", "ambiguous", [a], [passing, out_wire(a, 0)], rng)

    a = Gate("AND", 800, 600)
    scene(out, "a05_thick_wires_7px", "wire-width", [a], full(a, 0), rng, width=7)
    a = Gate("AND", 800, 600)
    scene(out, "a06_thin_wires_2px", "wire-width", [a], full(a, 0), rng, width=2)

    scene(out, "a07_small_markers_45px", "marker-size", [Gate("AND", 800, 600, side=45)],
          full(Gate("AND", 800, 600, side=45), 0), rng)

    # 6. the same circuits with the whole board turned (added last, so every scene above is unchanged).
    # The expected graph is the unturned one: gate numbers, connections and port names must not depend on rotation.
    s = 70
    chain = [Gate("AND", 250, 600, side=s), Gate("OR", 650, 600, side=s), Gate("NAND", 1050, 600, side=s), Gate("NOT", 1450, 600, side=s)]
    chain_parts = [in_wire(chain[0], 0, "A"), in_wire(chain[0], 0, "B"), link(chain[0], 0, chain[1], 1, "A"),
                   link(chain[1], 1, chain[2], 2, "A"), link(chain[2], 2, chain[3], 3, "A"), out_wire(chain[3], 3)]
    for gi in (1, 2):
        g = chain[gi]
        chain_parts.append(([g.pin("B"), g.stub("B"), (g.stub("B")[0], g.cy + 3.5 * s)], ([(gi, "B")], True)))
    for k, turn in enumerate((90, 180, 270)):
        scene(out, f"q{k + 1:02d}_chain4_turn{turn}", "board-rotation", chain, chain_parts, rng, size=(1800, 1200), turn=turn)

    a, nd, o = Gate("AND", 450, 380), Gate("NAND", 480, 820), Gate("OR", 1050, 600)
    tree_parts = [in_wire(a, 0, "A"), in_wire(a, 0, "B"), in_wire(nd, 1, "A"), in_wire(nd, 1, "B"),
                  link(a, 0, o, 2, "A"), link(nd, 1, o, 2, "B"), out_wire(o, 2)]
    for k, turn in enumerate((90, 180, 270)):
        scene(out, f"q{k + 4:02d}_tree_turn{turn}", "board-rotation", [a, nd, o], tree_parts, rng, turn=turn)

    print(f"wrote {len([f for f in os.listdir(out) if f.endswith('.png')])} scenes to {out}")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "build/synthetic")
