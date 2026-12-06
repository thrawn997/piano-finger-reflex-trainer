#!/usr/bin/env python3
"""Builds the animated effects shown above a key of a real piano: a check with a burst of sparks for
the right note, a small sparkle for a step along the way, a cross that shakes for a wrong note, and
a ring of stars for a milestone.

Run from the repository root with plain Python, no other software:

    python3 tools/make_strike_effects.py

Each file is a glTF model whose parts move in a baked animation, played once by the app. Everything
is drawn in the model's X/Y plane facing +Z, in metres, and the app tilts it towards the player.

The parts can only move, turn and grow, never fade, so a part leaves by shrinking to nothing, and
every part has gone a tenth of a second before the end: the app hides the model inside that gap. The first
frame and the bind pose share the same full-sized symbol, so it can be shown on contact even
when a device does not play the animation.
"""
import json
import math
import os
import random
import struct

FPS = 60
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "studio")
MM = .001
# Never exactly zero: a part with no size at all has no direction to light it from.
GONE = .001

MINT = (.045, .89, .32)
GOLD = (1.0, .82, .28)
CREAM = (1.0, .95, .78)
CORAL = (1.0, .065, .035)
EMBER = (1.0, .45, .30)


# ---- Easing ----

def clamp(x):
    return 0.0 if x < 0 else 1.0 if x > 1 else x


def out_cubic(x):
    x = clamp(x)
    return 1 - (1 - x) ** 3


def in_cubic(x):
    return clamp(x) ** 3


def in_out(x):
    x = clamp(x)
    return x * x * (3 - 2 * x)


def span(t, start, end):
    """How far t is from start to end, held at 0 before and 1 after."""
    return clamp((t - start) / (end - start))


def impact(t, peak_at, settle_at, peak):
    """The mark is legible on contact; the overshoot gives the next frames weight."""
    if t < peak_at:
        return .96 + (peak - .96) * out_cubic(t / peak_at)
    return peak + (1 - peak) * in_out(span(t, peak_at, settle_at))


# ---- Shapes: lists of (position, normal) triples, three to a triangle ----

def sub(a, b):
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def unit(v):
    n = math.sqrt(sum(c * c for c in v)) or 1.0
    return (v[0] / n, v[1] / n, v[2] / n)


def flat(tris):
    """Triangles given as three points each, lit as flat facets."""
    out = []
    for a, b, c in tris:
        n = unit(cross(sub(b, a), sub(c, a)))
        out += [(a, n), (b, n), (c, n)]
    return out


def bevel_stroke(points):
    """Sweep a low chisel profile along the mark. Dimensions and half widths are in millimetres."""
    body, crest = [], []
    previous = None
    for i, (x, y, width) in enumerate(points):
        before, after = points[max(0, i - 1)], points[min(i + 1, len(points) - 1)]
        # A miter at the check's elbow keeps its visible width constant through the turn.
        def normal(a, b):
            dx, dy = b[0] - a[0], b[1] - a[1]
            length = math.hypot(dx, dy)
            return (-dy / length, dx / length)
        left = normal(before, (x, y)) if i else normal((x, y), after)
        right = normal((x, y), after) if i < len(points) - 1 else left
        mx, my, _ = unit((left[0] + right[0], left[1] + right[1], 0))
        miter = width / max(.65, mx * left[0] + my * left[1])
        profile = ((-1, 0), (-.62, .48), (.30, .48), (.57, .41), (1, 0), (0, -.45))
        row = [((x + u * miter * mx) * MM, (y + u * miter * my) * MM, z * width * MM) for u, z in profile]
        if previous:
            for j in range(len(row)):
                end = (j + 1) % len(row)
                surface = crest if j == 2 else body
                surface.extend([(previous[j], row[j], row[end]), (previous[j], row[end], previous[end])])
        if i == 0 or i == len(points) - 1:
            cap = row if i == 0 else list(reversed(row))
            body.extend((cap[0], cap[j], cap[j + 1]) for j in range(1, len(cap) - 1))
        previous = row
    return flat(body), flat(crest)


def star(points, outer, inner, depth):
    """A faceted star: a rim of alternating long and short points joined to a peak front and back."""
    rim = []
    for k in range(points * 2):
        ang = math.pi / 2 + math.pi * k / points
        r = outer if k % 2 == 0 else inner
        rim.append((math.cos(ang) * r, math.sin(ang) * r, 0.0))
    front, back = (0.0, 0.0, depth), (0.0, 0.0, -depth)
    tris = []
    for k in range(len(rim)):
        a, b = rim[k], rim[(k + 1) % len(rim)]
        tris.append((front, a, b))
        tris.append((back, b, a))
    return flat(tris)


def gem(radius):
    """An eight-sided bead."""
    x, y, z = (radius, 0, 0), (0, radius, 0), (0, 0, radius)
    nx, ny, nz = (-radius, 0, 0), (0, -radius, 0), (0, 0, -radius)
    return flat([(x, y, z), (y, nx, z), (nx, ny, z), (ny, x, z), (y, x, nz), (nx, y, nz), (ny, nx, nz), (x, ny, nz)])


# ---- glTF writer ----

class Model:
    def __init__(self, name, duration):
        self.name, self.duration = name, duration
        self.blob = bytearray()
        self.views, self.accessors, self.materials, self.meshes, self.nodes = [], [], [], [], []
        self.channels, self.samplers = [], []
        # A frame every sixtieth of a second, and a last one at exactly the end.
        self.frames = int(math.ceil(duration * FPS - 1e-6)) + 1
        self.times = [min(duration, i / FPS) for i in range(self.frames)]
        self.time_accessor = self._floats(self.times, "SCALAR", bounds=True)
        self.colours = {}

    def _view(self, data, target=None):
        while len(self.blob) % 4:
            self.blob.append(0)
        view = {"buffer": 0, "byteOffset": len(self.blob), "byteLength": len(data)}
        if target:
            view["target"] = target
        self.blob += data
        self.views.append(view)
        return len(self.views) - 1

    def _floats(self, values, kind, bounds=False, target=None):
        width = {"SCALAR": 1, "VEC3": 3, "VEC4": 4}[kind]
        rows = [values[i:i + width] for i in range(0, len(values), width)] if width > 1 else [[v] for v in values]
        flat_values = [float(c) for row in rows for c in row]
        accessor = {"bufferView": self._view(struct.pack("<%df" % len(flat_values), *flat_values), target),
                    "componentType": 5126, "count": len(rows), "type": kind}
        if bounds:
            # Rounded the way the stored 32-bit numbers are, so the stated bounds match the data exactly.
            stored = struct.unpack("<%df" % len(flat_values), struct.pack("<%df" % len(flat_values), *flat_values))
            cols = [stored[i::width] for i in range(width)]
            accessor["min"] = [min(c) for c in cols]
            accessor["max"] = [max(c) for c in cols]
        self.accessors.append(accessor)
        return len(self.accessors) - 1

    def colour(self, name, rgb, strength=1.1):
        if name not in self.colours:
            self.materials.append({
                "name": name, "doubleSided": True,
                # Lit from within, at the brightness of the amber key pointers, so it shows on see-through lenses.
                "emissiveFactor": list(rgb),
                "extensions": {"KHR_materials_emissive_strength": {"emissiveStrength": strength}},
                "pbrMetallicRoughness": {"baseColorFactor": list(rgb) + [1], "metallicFactor": 0, "roughnessFactor": .5}})
            self.colours[name] = len(self.materials) - 1
        return self.colours[name]

    def mesh(self, name, shape, material, accent=None):
        surfaces = [(shape, material)]
        if accent:
            surfaces.append(accent)
        primitives = []
        for faces, colour in surfaces:
            positions = [c for p, _ in faces for c in p]
            normals = [c for _, n in faces for c in unit(n)]
            primitives.append({"attributes": {
                "POSITION": self._floats(positions, "VEC3", bounds=True, target=34962),
                "NORMAL": self._floats(normals, "VEC3", target=34962)}, "material": colour})
        self.meshes.append({"name": name, "primitives": primitives})
        return len(self.meshes) - 1

    def part(self, name, mesh, motion):
        """Adds a part. motion(t) gives (x, y, z), a turn about Z in degrees, and a size."""
        def trs(t):
            at, turn, size = motion(t)
            half = math.radians(turn) / 2
            return list(at), [0.0, 0.0, math.sin(half), math.cos(half)], [max(GONE, size)] * 3
        frames = [trs(t) for t in self.times]
        for before, after in zip(frames, frames[1:]):
            # The same turn can be written two ways; keep to the nearer one so nothing spins the long way round.
            if sum(a * b for a, b in zip(before[1], after[1])) < 0:
                after[1][:] = [-c for c in after[1]]
        rest = frames[0]
        node = {"name": name, "mesh": mesh, "translation": rest[0], "rotation": rest[1], "scale": rest[2]}
        self.nodes.append(node)
        index = len(self.nodes) - 1
        for slot, (path, kind) in enumerate((("translation", "VEC3"), ("rotation", "VEC4"), ("scale", "VEC3"))):
            values = [frame[slot] for frame in frames]
            if all(v == values[0] for v in values):
                continue
            self.samplers.append({"input": self.time_accessor, "interpolation": "LINEAR",
                                  "output": self._floats([c for v in values for c in v], kind)})
            self.channels.append({"sampler": len(self.samplers) - 1, "target": {"node": index, "path": path}})
        return index

    def write(self):
        root = {"name": self.name, "children": list(range(len(self.nodes)))}
        nodes = self.nodes + [root]
        doc = {
            "asset": {"version": "2.0", "generator": "tools/make_strike_effects.py"},
            "extensionsUsed": ["KHR_materials_emissive_strength"],
            "scene": 0, "scenes": [{"name": self.name, "nodes": [len(nodes) - 1]}],
            "nodes": nodes, "meshes": self.meshes, "materials": self.materials,
            "animations": [{"name": "strike", "channels": self.channels, "samplers": self.samplers}],
            "accessors": self.accessors, "bufferViews": self.views,
            "buffers": [{"byteLength": len(self.blob)}]}
        text = json.dumps(doc, separators=(",", ":")).encode()
        text += b" " * (-len(text) % 4)
        blob = bytes(self.blob) + b"\0" * (-len(self.blob) % 4)
        path = os.path.join(OUT, self.name + ".glb")
        with open(path, "wb") as f:
            f.write(struct.pack("<4sII", b"glTF", 2, 12 + 8 + len(text) + 8 + len(blob)))
            f.write(struct.pack("<I4s", len(text), b"JSON") + text)
            f.write(struct.pack("<I4s", len(blob), b"BIN\0") + blob)
        print("%-16s %6d bytes, %d parts, %.2f s" % (self.name + ".glb", os.path.getsize(path), len(self.nodes), self.duration))


# ---- Moving parts shared by the effects ----

def arc(radius, sweep, width):
    """A tapered segment with a raised spine and two bevels. Its origin is the segment midpoint."""
    tris = []
    previous = None
    for i in range(11):
        u = i / 10
        angle = (u - .5) * math.radians(sweep)
        half = width * (.12 + .88 * math.sin(math.pi * u))
        def point(offset, z):
            return ((radius + offset) * math.cos(angle) - radius, (radius + offset) * math.sin(angle), z)
        row = (point(-half, 0), point(0, half * .85), point(half, 0))
        if previous:
            for j in range(2):
                tris.extend([(previous[j], previous[j + 1], row[j + 1]), (previous[j], row[j + 1], row[j])])
        previous = row
    return flat(tris)


def ring(model, name, colour, count, start, end, from_r, to_r, width, turn=0.0):
    mesh = model.mesh(name, arc(to_r, 220 / count, width), colour)
    for k in range(count):
        bearing = 360 * k / count + turn
        def motion(t, bearing=bearing):
            u = span(t, start, end)
            sweep = bearing + 18 * out_cubic(u)
            ang = math.radians(sweep)
            r = from_r + (to_r - from_r) * out_cubic(u)
            # Radial expansion and inward-tapering crests, followed by clear space around the key.
            size = r / to_r * (1 - in_out(span(u, .40, 1))) if t >= start else GONE
            return (math.cos(ang) * r, math.sin(ang) * r, (-2 + 3 * u) * MM), sweep, size
        model.part("%s %d" % (name, k), mesh, motion)


def comet(length):
    """A bright faceted head with a long tapered tail; local +X is the flight direction."""
    width = .83 * MM
    rim = [(length * .22, width, 0), (length * .22, 0, width),
           (length * .22, -width, 0), (length * .22, 0, -width)]
    tip, tail = (length * .50, 0, 0), (-length * .72, 0, 0)
    tris = []
    for i, p in enumerate(rim):
        q = rim[(i + 1) % len(rim)]
        tris.extend([(tip, p, q), (tail, q, p)])
    return flat(tris)


def sparks(model, colours, count, seed, start, reach, life, fall, length=4.2 * MM, lean=0.0):
    """Streaks thrown outwards that slow, droop and burn out."""
    rng = random.Random(seed)
    meshes = [model.mesh("spark", comet(length), c) for c in colours]
    for k in range(count):
        ang = 2 * math.pi * (k + rng.uniform(-.28, .28)) / count + math.radians(lean)
        far = rng.uniform(*reach)
        lasts = rng.uniform(*life)
        begins = start + rng.uniform(0, .03)
        depth = rng.uniform(-5, 7) * MM

        def place(u, ang=ang, far=far):
            d = 4 * MM + (far - 4 * MM) * out_cubic(u)
            return (math.cos(ang) * d, math.sin(ang) * d - fall * u * u)

        def motion(t, begins=begins, lasts=lasts, depth=depth, place=place):
            u = span(t, begins, begins + lasts)
            x, y = place(u)
            # Pointing the way it is travelling.
            x2, y2 = place(min(1.0, u + .02))
            x1, y1 = place(max(0.0, u - .02))
            turn = math.degrees(math.atan2(y2 - y1, x2 - x1))
            size = 0.0 if t < begins else 1 - in_out(span(u, .4, 1.0))
            return (x, y, depth * math.sin(math.pi * u)), turn, size
        model.part("spark %d" % k, meshes[k % len(meshes)], motion)


def twinkles(model, colour, places, life=.28, outer=3.4 * MM):
    mesh = model.mesh("twinkle", star(4, outer, outer * .28, .8 * MM), colour)
    for k, (x, y, begins) in enumerate(places):
        def motion(t, x=x, y=y, begins=begins):
            u = span(t, begins, begins + life)
            size = 0.0 if u <= 0 or u >= 1 else math.sin(math.pi * u) ** .8
            return (x * MM, y * MM, 1.5 * MM), 70 * u, size
        model.part("twinkle %d" % k, mesh, motion)


# ---- The four effects ----

def strike_ok():
    m = Model("strike_ok", .78)
    mint, gold, cream = m.colour("Mint check", MINT), m.colour("Gold spark", GOLD), m.colour("Cream spark", CREAM)
    body, crest = bevel_stroke([(-8.4, .3, .42), (-7.2, -.7, 1.65), (-2.6, -5.5, 2.0),
                                (6.9, 5.9, 1.60), (8.5, 7.5, .32)])
    check = m.mesh("check", body, mint, (crest, m.colour("Ice mint crest", (.50, 1, .72), .95)))

    def landing(t):
        size = impact(t, .055, .17, 1.16) * (1 - in_cubic(span(t, .52, .68)))
        return (0.0, 7 * MM * out_cubic(span(t, 0, .68)), 0.0), -3 * (1 - out_cubic(span(t, 0, .16))), size
    m.part("check", check, landing)

    ring(m, "ripple", mint, 3, .015, .44, 9 * MM, 21 * MM, .9 * MM, turn=20)
    sparks(m, [gold, cream], 8, 7, .0, (15 * MM, 26 * MM), (.42, .60), 7 * MM)
    twinkles(m, cream, [(15, 12, .14), (-17, 6, .22), (9, -14, .30)])
    m.write()


def strike_tick():
    """A step of a run, or the first hand of two: noticed, not yet finished."""
    m = Model("strike_tick", .40)
    mint, cream = m.colour("Mint check", MINT), m.colour("Cream spark", CREAM)
    glint = m.mesh("glint", star(4, 5.2 * MM, 1.5 * MM, 1.1 * MM), mint)
    m.part("glint", glint, lambda t: ((0.0, 3 * MM * out_cubic(span(t, 0, .30)), 0.0), 45 + 80 * out_cubic(span(t, 0, .30)),
                                      impact(t, .05, .14, 1.16) * (1 - in_cubic(span(t, .17, .30)))))
    ring(m, "ripple", cream, 2, .015, .25, 5 * MM, 11 * MM, .65 * MM, turn=18)
    m.write()


def strike_miss():
    m = Model("strike_miss", .64)
    coral, ember = m.colour("Coral cross", CORAL), m.colour("Ember", EMBER)
    rising = [(-7.2, -6.8, .7), (-6.1, -6.0, 1.75), (6.1, 6.0, 1.75), (7.2, 6.8, .7)]
    body, crest = bevel_stroke(rising)
    arm, bevel = bevel_stroke([(x, -y, width) for x, y, width in rising])
    # Lift one chisel cut above the intersecting one so the two crests never fight for a pixel.
    def raised(faces):
        return [((x, y, z + .25 * MM), n) for (x, y, z), n in faces]
    cross_mesh = m.mesh("cross", body + raised(arm), coral,
                        (crest + raised(bevel), m.colour("Apricot crest", EMBER, .9)))

    def refusal(t):
        # A quick side-to-side shake that dies away: the same "no" as a wrong password.
        since = t - .05
        shake = 0.0 if since < 0 or since > .36 else 3.2 * MM * math.sin(2 * math.pi * 13 * since) * (1 - since / .36) ** 2
        size = impact(t, .045, .14, 1.12) * (1 - in_cubic(span(t, .42, .54)))
        return (shake, -2 * MM * out_cubic(span(t, 0, .5)), 0.0), 0.0, size
    m.part("cross", cross_mesh, refusal)

    # A few embers fall away: no burst, nothing festive.
    rng = random.Random(11)
    bit = m.mesh("ember", gem(1.05 * MM), ember)
    for k, ang in enumerate((-155, -118, -62, -25, 160, 20)):
        far = rng.uniform(8, 12) * MM
        lasts = rng.uniform(.36, .46)

        def motion(t, ang=math.radians(ang), far=far, lasts=lasts):
            u = span(t, .04, .04 + lasts)
            d = far * out_cubic(u)
            size = 0.0 if t < .04 else 1 - in_out(span(u, .35, 1.0))
            return (math.cos(ang) * d, math.sin(ang) * d - 12 * MM * u * u, 1 * MM), 90 * u, size
        m.part("ember %d" % k, bit, motion)
    m.write()


def strike_star():
    """A milestone: a level gained, a personal best, the daily goal. Shown around the check."""
    m = Model("strike_star", 1.04)
    gold, cream, mint = m.colour("Gold spark", GOLD), m.colour("Cream spark", CREAM), m.colour("Mint check", MINT)
    crown = m.mesh("crown", star(5, 6.6 * MM, 2.9 * MM, 1.6 * MM), gold)

    def rise(t):
        size = impact(t, .10, .25, 1.22) * (1 - in_cubic(span(t, .76, .93)))
        return (0.0, (19 + 6 * out_cubic(span(t, .06, .9))) * MM, 2 * MM), -24 * (1 - out_cubic(span(t, .06, .40))), size
    m.part("crown", crown, rise)
    ring(m, "gold ripple", gold, 4, .025, .62, 11 * MM, 34 * MM, 1.1 * MM, turn=15)
    ring(m, "mint ripple", mint, 3, .12, .66, 10 * MM, 25 * MM, .8 * MM, turn=46)
    sparks(m, [gold, cream, mint], 12, 23, .02, (27 * MM, 44 * MM), (.60, .84), 12 * MM, length=5 * MM, lean=11)
    twinkles(m, cream, [(24, 14, .16), (-27, 9, .24), (17, -19, .32), (-19, -16, .40), (31, -3, .48), (-8, 30, .56)], life=.32, outer=3.9 * MM)
    m.write()


if __name__ == "__main__":
    strike_ok()
    strike_tick()
    strike_miss()
    strike_star()
