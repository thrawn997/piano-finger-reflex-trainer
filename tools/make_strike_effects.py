#!/usr/bin/env python3
"""Builds what is shown at a key of a real piano when it is played: a check with a burst of sparks
for the right note, a small sparkle for a step along the way, a cross that shakes for a wrong note,
a waving hand for the right note played with the wrong hand, a ring of stars for a milestone, and
the slabs of light that lie on the key itself.

Run from the repository root with plain Python, no other software:

    python3 tools/make_strike_effects.py

Each effect is a glTF model whose parts move in a baked animation, played once by the app. They are
drawn in the model's X/Y plane facing +Z, in metres, and the app tilts them towards the player.

The parts can only move, turn and grow, never fade, so a part leaves by shrinking to nothing, and
every part has gone a tenth of a second before the end: the app hides the model inside that gap. The first
frame and the bind pose share the same full-sized symbol, so it can be shown on contact even
when a device does not play the animation.

Every shape is written as corners plus the order to join them in (an index list). The glasses'
renderer refuses a model whose shapes come without one: it reports "Invalid index range" and the
effect never appears. tools/make_studio_glow.py writes its slabs the same way.

Beside each effect goes <name>_still.glb, the symbol alone with no moving parts, in the plainest
form a model can take. The app falls back to it should a device refuse the animated one.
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
CYAN = (.14, .92, 1.0)
GOLD = (1.0, .82, .28)
CREAM = (1.0, .95, .78)
CORAL = (1.0, .065, .035)
EMBER = (1.0, .45, .30)
# Right note, wrong hand: neither the green of a right answer nor the red of a wrong note.
AMBER = (1.0, .54, .07)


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


def capsule(a, b, radius, around=10, cap=3):
    """A rounded stroke from a to b in the X/Y plane."""
    ax, ay = a
    bx, by = b
    length = math.hypot(bx - ax, by - ay)
    ux, uy = (bx - ax) / length, (by - ay) / length
    # Rings of the two hemispheres and the tube between, as (distance along, radius, normal slope).
    rows = []
    for k in range(cap + 1):
        phi = math.pi / 2 * (1 - k / cap)
        rows.append((-math.sin(phi) * radius, math.cos(phi) * radius, -math.sin(phi)))
    for k in range(cap + 1):
        phi = math.pi / 2 * k / cap
        rows.append((length + math.sin(phi) * radius, math.cos(phi) * radius, math.sin(phi)))

    def at(row, i):
        along, r, slope = rows[row]
        ang = 2 * math.pi * i / around
        # Across the stroke in the plane, and out of the plane.
        side, up = math.cos(ang), math.sin(ang)
        px = ax + ux * along - uy * side * r
        py = ay + uy * along + ux * side * r
        flat_n = math.sqrt(max(0.0, 1 - slope * slope))
        n = (ux * slope - uy * side * flat_n, uy * slope + ux * side * flat_n, up * flat_n)
        return ((px, py, up * r), n)
    out = []
    for row in range(len(rows) - 1):
        for i in range(around):
            p, q, r, s = at(row, i), at(row, i + 1), at(row + 1, i + 1), at(row + 1, i)
            out += [p, r, q, p, s, r]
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


def weld(shape):
    """Turns a list of triangle corners into each distinct corner once, and the order to join them in."""
    seen, points, normals, order = {}, [], [], []
    for p, n in shape:
        key = tuple(round(c, 7) for c in p) + tuple(round(c, 5) for c in unit(n))
        if key not in seen:
            seen[key] = len(points)
            points.append(key[:3])
            normals.append(key[3:])
        order.append(seen[key])
    # A triangle that has closed up to a line draws nothing.
    kept = []
    for i in range(0, len(order), 3):
        a, b, c = order[i:i + 3]
        if a != b and b != c and a != c:
            kept += [a, b, c]
    return points, normals, kept


# ---- glTF writer ----

def save(name, doc, blob, note):
    text = json.dumps(doc, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    blob = bytes(blob) + b"\0" * (-len(blob) % 4)
    path = os.path.join(OUT, name + ".glb")
    with open(path, "wb") as f:
        f.write(struct.pack("<4sII", b"glTF", 2, 12 + 8 + len(text) + 8 + len(blob)))
        f.write(struct.pack("<I4s", len(text), b"JSON") + text)
        f.write(struct.pack("<I4s", len(blob), b"BIN\0") + blob)
    print("%-22s %6d bytes, %s" % (name + ".glb", os.path.getsize(path), note))


class Glb:
    """One buffer of numbers and the lists that describe it, shared by every kind of model written here."""

    def __init__(self, name):
        self.name = name
        self.blob = bytearray()
        self.views, self.accessors, self.materials, self.meshes = [], [], [], []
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

    def _primitive(self, shape, material):
        points, normals, order = weld(shape)
        return {"attributes": {"POSITION": self._floats([c for p in points for c in p], "VEC3", bounds=True, target=34962),
                               "NORMAL": self._floats([c for n in normals for c in n], "VEC3", target=34962)},
                "indices": self._indices(order), "material": material}

    def _indices(self, order):
        assert order and len(order) % 3 == 0 and max(order) < 65535
        self.accessors.append({"bufferView": self._view(struct.pack("<%dH" % len(order), *order), 34963),
                               "componentType": 5123, "count": len(order), "type": "SCALAR"})
        return len(self.accessors) - 1


class Model(Glb):
    """An effect: parts that move through one baked animation."""

    def __init__(self, name, duration):
        super().__init__(name)
        self.duration = duration
        self.nodes, self.channels, self.samplers = [], [], []
        # A frame every sixtieth of a second, and a last one at exactly the end.
        self.frames = int(math.ceil(duration * FPS - 1e-6)) + 1
        self.times = [min(duration, i / FPS) for i in range(self.frames)]
        self.time_accessor = self._floats(self.times, "SCALAR", bounds=True)
        # What each mesh was made from, and where the first part rests: enough to write the symbol on its own.
        self.shapes, self.symbol = [], []

    def mesh(self, name, shape, material, accent=None):
        primitives = [self._primitive(shape, material)]
        if accent:
            primitives.append(self._primitive(*accent))
        self.meshes.append({"name": name, "primitives": primitives})
        self.shapes.append([(shape, material)] + ([accent] if accent else []))
        return len(self.meshes) - 1

    def part(self, name, mesh, motion, include_in_still=False):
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
        if not self.symbol or include_in_still:
            self.symbol.append((mesh, motion(0)))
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
        save(self.name, doc, self.blob, "%d parts, %.2f s" % (len(self.nodes), self.duration))
        self._write_still()

    def _write_still(self):
        """Bake the contact pose into one node, keeping the crest or highlighted finger visible."""
        still = Static(self.name + "_still")
        pieces = []
        for mesh, (at, turn, size) in self.symbol:
            c, s = math.cos(math.radians(turn)), math.sin(math.radians(turn))

            def placed(p, n):
                return ((at[0] + size * (c * p[0] - s * p[1]), at[1] + size * (s * p[0] + c * p[1]), at[2] + size * p[2]),
                        (c * n[0] - s * n[1], s * n[0] + c * n[1], n[2]))
            for shape, material in self.shapes[mesh]:
                pieces.append(([placed(p, n) for p, n in shape], len(still.materials)))
                still.materials.append(self.materials[material])
        still.mesh(self.name, pieces)
        still.write("the symbol alone")


class Static(Glb):
    """A model that does not move: one node, one mesh, a primitive for each material."""

    def mesh(self, name, pieces):
        self.meshes.append({"name": name, "primitives": [self._primitive(shape, material) for shape, material in pieces]})

    def write(self, note):
        doc = {
            "asset": {"version": "2.0", "generator": "tools/make_strike_effects.py"},
            "extensionsUsed": ["KHR_materials_emissive_strength"],
            "scene": 0, "scenes": [{"name": self.name, "nodes": [0]}],
            "nodes": [{"name": self.name, "mesh": 0}], "meshes": self.meshes, "materials": self.materials,
            "accessors": self.accessors, "bufferViews": self.views,
            "buffers": [{"byteLength": len(self.blob)}]}
        save(self.name, doc, self.blob, note)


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

def beam(height, width):
    """A shaft of light standing on its foot: it grows upwards out of the key as its size does."""
    foot, tip = (0.0, 0.0, 0.0), (0.0, height, 0.0)
    waist = height * .16
    rim = [(width, waist, 0), (0, waist, width), (-width, waist, 0), (0, waist, -width)]
    tris = []
    for k, a in enumerate(rim):
        b = rim[(k + 1) % len(rim)]
        tris.extend([(tip, a, b), (foot, b, a)])
    return flat(tris)


def shaft(model, name, colour, height, width, start, peak, end, lean=0.0, at=(0.0, 0.0)):
    """A beam that shoots up, stands for a moment and is drawn back down into the key."""
    mesh = model.mesh(name, beam(height, width), colour)

    def motion(t):
        if t < start:
            return (at[0], at[1], -1 * MM), lean, GONE
        size = out_cubic(span(t, start, peak)) * (1 - in_cubic(span(t, peak, end)))
        return (at[0], at[1], -1 * MM), lean, size
    model.part(name, mesh, motion)


def strike_ok():
    """The right note: the check lands hard, light shoots up out of the key, and rings and a diamond fountain of sparks go out from it."""
    m = Model("strike_ok", 1.00)
    mint = m.colour("Mint check", MINT)
    gold = m.colour("Gold spark", GOLD)
    cream = m.colour("Cream spark", CREAM)
    cyan = m.colour("Cyan spark", CYAN)
    body, crest = bevel_stroke([(-8.4, .3, .42), (-7.2, -.7, 1.65), (-2.6, -5.5, 2.0),
                                (6.9, 5.9, 1.60), (8.5, 7.5, .32)])
    check = m.mesh("check", body, mint, (crest, m.colour("Ice mint crest", (.58, 1, .78), 1.05)))

    def landing(t):
        # Larger than it was drawn for, and it lands harder: seen past the hand that played the note.
        size = 1.35 * impact(t, .06, .20, 1.30) * (1 - in_cubic(span(t, .70, .88)))
        return (0.0, 13 * MM * out_cubic(span(t, 0, .88)), 0.0), -6 * (1 - out_cubic(span(t, 0, .18))), size
    m.part("check", check, landing)

    shaft(m, "shaft", cream, 68 * MM, 2.7 * MM, .0, .11, .40)
    shaft(m, "shaft left", cyan, 44 * MM, 1.8 * MM, .025, .15, .44, lean=24)
    shaft(m, "shaft right", mint, 44 * MM, 1.8 * MM, .025, .15, .44, lean=-24)
    ring(m, "ripple", mint, 4, .012, .50, 10 * MM, 32 * MM, 1.35 * MM, turn=20)
    ring(m, "gold ripple", gold, 4, .09, .66, 12 * MM, 46 * MM, 1.05 * MM, turn=52)
    # Most of them thrown upwards, away from the hand, and falling back in an arc.
    sparks(m, [gold, cream, cyan, mint], 18, 7, .0, (26 * MM, 55 * MM), (.50, .80), 16 * MM, length=6.2 * MM)
    twinkles(m, cream, [(24, 20, .14), (-27, 12, .22), (15, -20, .30), (-12, 36, .38), (34, 4, .46), (-30, -8, .54)],
             life=.30, outer=4.6 * MM)
    m.write()


def strike_tick():
    """A step of a run, or the first hand of two: a crisp 6-point aqua-mint crystal flare."""
    m = Model("strike_tick", .44)
    mint, cream, cyan = m.colour("Mint check", MINT), m.colour("Cream spark", CREAM), m.colour("Cyan spark", CYAN)
    glint = m.mesh("glint", star(6, 5.4 * MM, 1.8 * MM, 1.2 * MM), mint)
    m.part("glint", glint, lambda t: ((0.0, 6 * MM * out_cubic(span(t, 0, .32)), 0.0), 18 + 90 * out_cubic(span(t, 0, .32)),
                                      1.3 * impact(t, .05, .14, 1.22) * (1 - in_cubic(span(t, .19, .32)))))
    shaft(m, "shaft", cream, 34 * MM, 1.6 * MM, .0, .09, .26)
    ring(m, "ripple", cyan, 3, .015, .28, 6 * MM, 18 * MM, .85 * MM, turn=18)
    m.write()


def strike_miss():
    """A wrong note: the cross slams down and shakes hard, a red ring goes out along the keys and embers are thrown down from it."""
    m = Model("strike_miss", .90)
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
        # A hard side-to-side shake that dies away, and a twist with it: the same "no" as a wrong password, said louder.
        since = t - .05
        fade = 0.0 if since < 0 or since > .50 else (1 - since / .50) ** 2
        shake = 5.6 * MM * math.sin(2 * math.pi * 12 * since) * fade
        twist = 9 * math.sin(2 * math.pi * 12 * since + .8) * fade
        # It jolts twice as it lands, and is gone before anything festive could be read into it.
        jolt = 1 + .16 * math.sin(math.pi * span(t, .16, .30)) ** 2
        size = 1.45 * impact(t, .045, .15, 1.28) * jolt * (1 - in_cubic(span(t, .62, .78)))
        return (shake, -3 * MM * out_cubic(span(t, 0, .6)), 0.0), twist, size
    m.part("cross", cross_mesh, refusal)

    ring(m, "shock", coral, 3, .0, .40, 9 * MM, 36 * MM, 1.5 * MM, turn=-30)
    ring(m, "after shock", ember, 2, .12, .52, 8 * MM, 24 * MM, 1.0 * MM, turn=60)
    # Two streaks to each side, along the keys: where the right key might have been.
    streak = m.mesh("streak", comet(7 * MM), coral)
    for k, (ang, far) in enumerate(((0, 40), (180, 40), (14, 30), (166, 30))):
        def flight(t, ang=math.radians(ang), far=far * MM):
            u = span(t, .02, .36)
            d = 6 * MM + (far - 6 * MM) * out_cubic(u)
            size = 0.0 if t < .02 else 1 - in_out(span(u, .45, 1.0))
            return (math.cos(ang) * d, math.sin(ang) * d, 1 * MM), math.degrees(ang), size
        m.part("streak %d" % k, streak, flight)

    # Embers thrown out and down: nothing rises, nothing sparkles.
    rng = random.Random(11)
    bit = m.mesh("ember", gem(1.5 * MM), ember)
    for k, ang in enumerate((-165, -140, -118, -95, -62, -40, -15, 172, 150, 28, 8, -80)):
        far = rng.uniform(14, 26) * MM
        lasts = rng.uniform(.44, .62)

        def motion(t, ang=math.radians(ang), far=far, lasts=lasts):
            u = span(t, .04, .04 + lasts)
            d = far * out_cubic(u)
            size = 0.0 if t < .04 else 1 - in_out(span(u, .35, 1.0))
            return (math.cos(ang) * d, math.sin(ang) * d - 24 * MM * u * u, 1 * MM), 90 * u, size
        m.part("ember %d" % k, bit, motion)
    m.write()


# A left hand seen from above with the fingers pointing away: little finger on the left, thumb out to
# the right. Each finger from where it leaves the palm to its tip, thumb first, in the units of HAND_SIZE.
HAND_SIZE = .92 * MM
HAND_PALM = ((-4.3, -5.2), (4.3, -5.2), 4.3)
HAND_FINGERS = (((7.0, -6.5), (12.2, -1.2), 1.6), ((6.3, -1.0), (6.3, 8.2), 1.5), ((2.1, -1.0), (2.1, 10.0), 1.5),
                ((-2.1, -1.0), (-2.1, 8.6), 1.5), ((-6.3, -1.0), (-6.3, 5.0), 1.5))


def hand_glyph(right):
    """The whole hand as one shape, and a way to draw a stroke of it. The right hand is the left with its sides changed over."""
    side = -1 if right else 1

    def stroke(a, b, radius, at=(0.0, 0.0)):
        return capsule((side * (a[0] - at[0]) * HAND_SIZE, (a[1] - at[1]) * HAND_SIZE),
                       (side * (b[0] - at[0]) * HAND_SIZE, (b[1] - at[1]) * HAND_SIZE), radius * HAND_SIZE)
    shape = stroke(*HAND_PALM)
    for finger in reversed(HAND_FINGERS):
        shape += stroke(*finger)
    return side, stroke, shape


def strike_hand(right):
    """The right note with the wrong hand: the hand that was asked for, as its owner sees it, waving."""
    name = "strike_hand_right" if right else "strike_hand_left"
    # After contact the hand wags a little over four times a second.
    begins, wags = .16, 4.3
    m = Model(name, .90)
    amber, cream = m.colour("Amber hand", AMBER), m.colour("Cream spark", CREAM)
    side, stroke, shape = hand_glyph(right)
    hand = m.mesh("hand", shape, amber)

    def wave(t):
        size = impact(t, .07, .18, 1.15) * (1 - in_cubic(span(t, .64, .78)))
        since = t - begins
        turn = 0.0 if since < 0 or since > .46 else 13 * math.sin(2 * math.pi * wags * since) * (1 - since / .46)
        return (0.0, 5 * MM * out_cubic(span(t, 0, .5)), 0.0), turn, size
    m.part("hand", hand, wave)
    ring(m, "ripple", amber, 3, .02, .42, 7 * MM, 19 * MM, .8 * MM, turn=18)
    twinkles(m, cream, [(side * 16, 11, .12), (side * -15, 9, .22)], life=.26, outer=3.0 * MM)
    m.write()


def strike_finger(right, finger):
    """The right note with the wrong finger: the hand that was asked for, held still, with the finger that was asked for lit and tapping."""
    name = "strike_finger_%s_%d" % ("right" if right else "left", finger)
    # The finger is lit at contact and taps twice once the hand has landed.
    begins, taps = .18, 3.6
    m = Model(name, .90)
    # The hand is held back so that the one finger is what is seen: on see-through lenses, dimmer is fainter.
    amber, cream = m.colour("Amber hand, held back", AMBER, strength=.5), m.colour("Cream finger", CREAM, strength=1.5)
    spark = m.colour("Amber ripple", AMBER)
    side, stroke, shape = hand_glyph(right)
    hand = m.mesh("hand", shape, amber)
    root, tip, width = HAND_FINGERS[finger - 1]
    # The lit finger is drawn from where it leaves the palm, so that it shortens towards the palm as it taps.
    lit = m.mesh("finger", stroke(root, tip, width * 1.5, at=root), cream)

    def landed(t):
        return impact(t, .07, .18, 1.15) * (1 - in_cubic(span(t, .64, .78)))

    def rise(t):
        return 5 * MM * out_cubic(span(t, 0, .5))
    m.part("hand", hand, lambda t: ((0.0, rise(t), 0.0), 0.0, landed(t)))

    def tap(t):
        since = t - begins
        # Down and back up, twice: a finger pressing a key, seen from above, gets shorter.
        press = 0.0 if since < 0 or since > 2 / taps else math.sin(math.pi * taps * since) ** 2
        size = landed(t)
        return (side * root[0] * HAND_SIZE * size, rise(t) + root[1] * HAND_SIZE * size, .5 * MM), 0.0, size * (1 - .30 * press)
    m.part("finger", lit, tap, include_in_still=True)
    ring(m, "ripple", spark, 3, .02, .42, 7 * MM, 19 * MM, .8 * MM, turn=18)
    # A glint off the fingertip at the bottom of each tap. (Twinkles are placed in millimetres; the hand has risen five by then.)
    x, y = side * tip[0] * HAND_SIZE / MM, tip[1] * HAND_SIZE / MM + 8
    twinkles(m, cream, [(x, y, begins + .5 / taps - .08), (x, y, begins + 1.5 / taps - .08)], life=.22, outer=2.6 * MM)
    m.write()


def strike_star():
    """A milestone: a level gained, a personal best, the daily goal, or a 3-star song cascade."""
    m = Model("strike_star", 1.30)
    gold = m.colour("Gold spark", GOLD)
    cream = m.colour("Cream spark", CREAM)
    mint = m.colour("Mint check", MINT)
    cyan = m.colour("Cyan spark", CYAN)
    crown = m.mesh("crown", star(5, 6.8 * MM, 3.0 * MM, 1.7 * MM), gold)

    def rise(t):
        size = 1.52 * impact(t, .10, .25, 1.28) * (1 - in_cubic(span(t, .98, 1.16)))
        return (0.0, (30 + 12 * out_cubic(span(t, .06, 1.1))) * MM, 2 * MM), -24 * (1 - out_cubic(span(t, .06, .40))) + 45 * span(t, .4, 1.16), size
    m.part("crown", crown, rise)
    # Smaller stars to either side of it, a beat behind.
    little = m.mesh("little star", star(5, 4.2 * MM, 1.9 * MM, 1.1 * MM), cream)
    for k, (x, y, begins) in enumerate(((-22, 22, .12), (22, 22, .18), (-38, 8, .26), (38, 8, .32))):
        def side(t, x=x, y=y, begins=begins):
            u = span(t, begins, begins + .22)
            size = 0.0 if t < begins else out_cubic(u) * (1 - in_cubic(span(t, .90, 1.12)))
            return (x * MM, (y + 10 * out_cubic(span(t, begins, 1.1))) * MM, 2 * MM), 30 * (1 - out_cubic(u)), size
        m.part("little star %d" % k, little, side)
    # Six orbiting diamond gems spiralling upward around the crown star.
    orbiter_meshes = [m.mesh("orbiter %d" % i, gem(2.2 * MM), c) for i, c in enumerate((cyan, gold, cream))]
    for k in range(6):
        base_ang = 2 * math.pi * k / 6
        direction = 1 if k % 2 == 0 else -1
        def orbit(t, base_ang=base_ang, direction=direction):
            u = span(t, .05, 1.12)
            if t < .05 or u >= 1.0:
                return (0.0, 26 * MM, 2 * MM), 0.0, GONE
            ang = base_ang + direction * 2.4 * math.pi * out_cubic(u)
            r = (14 + 18 * out_cubic(u)) * MM
            y = (16 + 38 * out_cubic(u)) * MM
            z = (2 + 7 * math.sin(ang)) * MM
            size = out_cubic(span(u, 0, .20)) * (1 - in_cubic(span(u, .72, 1.0)))
            return (math.cos(ang) * r, y, z), direction * 180 * u, size
        m.part("orbiter %d" % k, orbiter_meshes[k % len(orbiter_meshes)], orbit)
    for k, lean in enumerate((0, 24, -24, 50, -50, 74, -74)):
        colour = cream if k == 0 else (cyan if k in (1, 2) else gold)
        shaft(m, "shaft %d" % k, colour, (82 - 10 * abs(lean) / 25) * MM, 2.4 * MM, .02 + .025 * ((k + 1) // 2), .22, .64, lean=lean)
    ring(m, "gold ripple", gold, 4, .025, .70, 12 * MM, 54 * MM, 1.45 * MM, turn=15)
    ring(m, "cyan ripple", cyan, 4, .10, .78, 10 * MM, 42 * MM, 1.1 * MM, turn=46)
    ring(m, "cream ripple", cream, 5, .24, .96, 14 * MM, 68 * MM, .95 * MM, turn=70)
    sparks(m, [gold, cream, cyan, mint], 22, 23, .02, (40 * MM, 74 * MM), (.70, 1.04), 20 * MM, length=6.8 * MM, lean=11)
    twinkles(m, cream, [(34, 20, .14), (-38, 12, .22), (24, -27, .30), (-27, -22, .38), (46, -4, .46), (-12, 48, .54),
                        (10, 60, .62), (-48, 30, .70)], life=.34, outer=4.8 * MM)
    m.write()


# ---- The lights that lie on the key itself ----

# The keys these are drawn for: full-sized, this far from one white key to the next. The app scales
# the light to the keys it measured.
KEY_PITCH = 23.5 * MM
# How much dimmer the middle of a light is than its rim, so the key still shows through it.
FILL = .42


def outline(wide, front, back, corner, steps=6):
    """A rounded rectangle seen from above, as (x, z) and the way out from it. Z runs towards the player."""
    half = wide / 2
    out = []
    for quarter, (cx, cz) in enumerate(((half - corner, front - corner), (corner - half, front - corner),
                                        (corner - half, corner - back), (half - corner, corner - back))):
        for k in range(steps + 1):
            ang = math.pi / 2 * (quarter + k / steps)
            out.append(((cx + corner * math.cos(ang), cz + corner * math.sin(ang)), (math.cos(ang), math.sin(ang))))
    return out


def key_light(name, rgb, wide, front, back, corner, lift=0.0, edge=1.8 * MM, tall=.8 * MM, fill=FILL):
    """A slab of light the shape of a key top: a bright rim with a dimmer middle.

    It lies in the X/Z plane with its origin on the line the keyboard was measured along: front is
    how far it reaches towards the player from there, back how far away from them.
    """
    m = Static(name)
    rim = m.colour(name + " rim", rgb)
    middle = m.colour(name + " middle", tuple(c * fill for c in rgb), strength=1.0)
    outer = outline(wide, front, back, corner)
    inner = outline(wide - 2 * edge, front - edge, back - edge, corner - edge)
    up = (0.0, 1.0, 0.0)
    top, floor = lift + tall, lift
    band, face = [], []
    centre = ((0.0, top, (front - back) / 2), up)
    for k in range(len(outer)):
        (a, na), (b, nb) = outer[k], outer[(k + 1) % len(outer)]
        (c, _), (d, _) = inner[k], inner[(k + 1) % len(inner)]
        a_top, b_top = ((a[0], top, a[1]), up), ((b[0], top, b[1]), up)
        c_top, d_top = ((c[0], top, c[1]), up), ((d[0], top, d[1]), up)
        band += [a_top, b_top, d_top, a_top, d_top, c_top]
        # The wall below the rim, so the slab has some height from the side.
        wall_a, wall_b = (na[0], 0.0, na[1]), (nb[0], 0.0, nb[1])
        band += [((a[0], floor, a[1]), wall_a), ((b[0], floor, b[1]), wall_b), ((b[0], top, b[1]), wall_b),
                 ((a[0], floor, a[1]), wall_a), ((b[0], top, b[1]), wall_b), ((a[0], top, a[1]), wall_a)]
        face += [centre, c_top, d_top]
    m.mesh(name, [(band, rim), (face, middle)])
    m.write("%.1f by %.1f mm" % (wide / MM, (front + back) / MM))


def key_lights():
    # A white key is held near its front edge (Z=0); keep the white outline on the wide front apron
    # (+8 mm to -36 mm, as the keys to play next are lit in a song) so it never overhangs adjacent black
    # keys (-40 mm and back). Black keys sit behind the white front apron and stand 12 mm higher.
    for key, shape in (("white", dict(wide=19.6 * MM, front=8 * MM, back=36 * MM, corner=2.5 * MM)),
                       ("black", dict(wide=10.5 * MM, front=-40 * MM, back=115 * MM, corner=2.5 * MM, lift=12 * MM))):
        key_light("key_%s_ok" % key, MINT, **shape)
        key_light("key_%s_bad" % key, CORAL, **shape)
        # A black key is never the right note, so only a white one can be right but for the hand.
        if key == "white":
            key_light("key_white_hand", AMBER, **shape)
            key_light("key_white_quick", (.10, .74, 1.0), **shape)
            key_light("key_white_reflex", GOLD, **shape)
    # The line a fingertip is put on to measure how far the picture sits from the keys: down the middle
    # of a white key, as long as its light, thin and as bright in the middle as at the rim.
    key_light("key_line", (.55, .95, 1.0), wide=3 * MM, front=8 * MM, back=36 * MM, corner=1.2 * MM, edge=.6 * MM, fill=1.0)


if __name__ == "__main__":
    strike_ok()
    strike_tick()
    strike_miss()
    strike_hand(right=False)
    strike_hand(right=True)
    for hand in (False, True):
        for finger in range(1, 6):
            strike_finger(hand, finger)
    strike_star()
    key_lights()
