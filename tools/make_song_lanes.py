"""Generate the glowing shapes of the XR song runway. Run with plain Python."""
import json
import math
import struct
from pathlib import Path

DEST = Path(__file__).resolve().parents[1] / "app/src/main/assets/studio"
# Coordinates below are in millimetres. The key gate is Z=0, and the player sits towards +Z.
def mesh(name, surfaces):
    """One shape per colour, each glowing in its own colour.

    The strike symbols and key lights are built this way and are known to show on see-through
    glasses, where anything dark is simply not there. Colours carried on the corners of one unlit
    shape would be shorter to write, but nothing else in the studio depends on them.
    """
    raw = bytearray()
    views, access, materials, primitives = [], [], [], []

    def store(rows, fmt, component, kind, target):
        offset = len(raw)
        for row in rows:
            raw.extend(struct.pack(fmt, *row))
        views.append({"buffer": 0, "byteOffset": offset, "byteLength": len(raw) - offset, "target": target})
        access.append({"bufferView": len(views) - 1, "componentType": component, "type": kind, "count": len(rows)})
        raw.extend(b'\0' * (-len(raw) % 4))
        return len(access) - 1

    for colour, triangles in surfaces:
        points, normals, order = [], [], []
        vertices = {}
        for a, b, c in triangles:
            ux, uy, uz = (b[i] - a[i] for i in range(3))
            vx, vy, vz = (c[i] - a[i] for i in range(3))
            n = (uy*vz - uz*vy, uz*vx - ux*vz, ux*vy - uy*vx)
            if n[1] < 0:
                b, c = c, b
                n = tuple(-v for v in n)
            normal = tuple(v / math.hypot(*n) for v in n)
            for point in (a, b, c):
                key = point, normal
                if key not in vertices:
                    vertices[key] = len(points)
                    points.append(tuple(v * .001 for v in point))
                    normals.append(normal)
                order.append(vertices[key])
        position = store(points, '<3f', 5126, "VEC3", 34962)
        access[position].update(min=list(map(min, zip(*points))), max=list(map(max, zip(*points))))
        normal = store(normals, '<3f', 5126, "VEC3", 34962)
        # The glasses' renderer wants the order of the corners spelt out, as unsigned shorts.
        indices = store([(i,) for i in order], '<H', 5123, "SCALAR", 34963)
        primitives.append({"attributes": {"POSITION": position, "NORMAL": normal}, "indices": indices,
                           "material": len(materials)})
        materials.append({"name": "%s %d" % (name, len(materials) + 1), "doubleSided": True,
                          "emissiveFactor": list(colour),
                          "extensions": {"KHR_materials_emissive_strength": {"emissiveStrength": 1.1}},
                          "pbrMetallicRoughness": {"baseColorFactor": list(colour) + [1],
                                                   "metallicFactor": 0, "roughnessFactor": .5}})
    doc = {"asset": {"version": "2.0", "generator": "tools/make_song_lanes.py"},
           "extensionsUsed": ["KHR_materials_emissive_strength"], "scene": 0, "scenes": [{"nodes": [0]}],
           "nodes": [{"name": name, "mesh": 0}], "meshes": [{"name": name, "primitives": primitives}],
           "materials": materials, "accessors": access, "buffers": [{"byteLength": len(raw)}], "bufferViews": views}
    text = json.dumps(doc, separators=(',', ':')).encode()
    text += b' ' * (-len(text) % 4)
    raw = bytes(raw)
    data = struct.pack('<I4s', len(text), b'JSON') + text + struct.pack('<I4s', len(raw), b'BIN\0') + raw
    (DEST / (name + '.glb')).write_bytes(struct.pack('<4sII', b'glTF', 2, 12 + len(data)) + data)


def quad(a, b, c, d):
    return [(a, b, c), (a, c, d)]


def strip(ax, az, bx, bz, width):
    dx, dz = bx - ax, bz - az
    length = (dx * dx + dz * dz) ** .5
    x, z = -dz / length * width / 2, dx / length * width / 2
    return quad((ax-x, 0, az-z), (ax+x, 0, az+z), (bx+x, 0, bz+z), (bx-x, 0, bz-z))


# Where a note lands: a gold bar across the far end of its key, the hit line. A note that is late slides
# on down the key towards the player between two short rails. These are the only shapes that have to
# lie square on a key, and they are short: a few degrees out in how the keys were lined up moves them
# by a millimetre or two, where a rail the length of a key would visibly run off it.
# See-through glasses add light to the room and cannot darken it: a rail has to be bright enough,
# and wide enough, to be seen against white keys.
SLIDE = 33
for name, half_width in [('song_pad', 9.0), ('song_pad_narrow', 4.6)]:
    pad = []
    for side in (-1, 1):
        x = side * half_width
        pad += quad((x-.8, 0, 0), (x+.8, 0, 0), (x+.35, 0, SLIDE), (x-.35, 0, SLIDE))
    mesh(name, [((.09, .52, .68), pad), ((1, .63, .12), strip(-half_width, 0, half_width, 0, 2.4))])

# The way there: one fine string from the landing place back to the hub the notes come out of, a chord
# of 200 mm running away along -Z with a low arch over it. It is turned and scaled to reach the hub from
# each key, and the notes ride along it. SpatialSongs' SongRunway uses the same two numbers.
CHORD, ARCH = 200.0, 16.0
ray = []
STEPS = 12
for i in range(STEPS):
    p0, p1 = i / STEPS, (i + 1) / STEPS
    w0, w1 = 1.0 - .5 * p0, 1.0 - .5 * p1
    y0, y1 = ARCH * math.sin(math.pi * p0), ARCH * math.sin(math.pi * p1)
    ray += quad((-w0, y0, -CHORD * p0), (w0, y0, -CHORD * p0), (w1, y1, -CHORD * p1), (-w1, y1, -CHORD * p1))
# Fine as it is, it has to be as bright as anything else here to be seen at all on see-through glasses.
mesh('song_ray', [((.11, .66, .86), ray)])

# The hub: a cut gem above a gold ring, turning slowly. The song cards go round it, and the notes of a
# song come out of it. Drawn about its own middle, so that it can spin and swell in place.
def gem(radius, top, bottom, sides=6):
    faces = {0: [], 1: [], 2: []}
    rim = [(radius * math.sin(2 * math.pi * k / sides), 0, radius * math.cos(2 * math.pi * k / sides)) for k in range(sides)]
    for k in range(sides):
        a, b = rim[k], rim[(k + 1) % sides]
        faces[k % 2].append((a, b, (0, top, 0)))
        faces[2 if k % 2 else 1].append((a, b, (0, -bottom, 0)))
    return faces

def ring(inner, outer, y, sides=24, gaps=()):
    tris = []
    for k in range(sides):
        if k in gaps:
            continue
        a0, a1 = 2 * math.pi * k / sides, 2 * math.pi * (k + 1) / sides
        tris += quad((inner * math.sin(a0), y, inner * math.cos(a0)), (outer * math.sin(a0), y, outer * math.cos(a0)),
                     (outer * math.sin(a1), y, outer * math.cos(a1)), (inner * math.sin(a1), y, inner * math.cos(a1)))
    return tris

facets = gem(11, 15, 11)
mesh('song_hub', [((.63, 1, 1), facets[0]), ((.12, .91, 1), facets[1]), ((.05, .63, .91), facets[2]),
                  # Eight gaps in the ring: it is seen to turn.
                  ((1, .78, .26), ring(19, 22.5, -13, gaps=range(0, 24, 3)))])

# A cut-glass pick points at the key. Its pointed nose is the timestamped end.
nose, left, right = (0, 1, 0), (-7, 1, -6), (7, 1, -6)
back_l, back_r, ridge = (-5, 2, -12), (5, 2, -12), (0, 5, -7)
mesh('song_note', [((.12, .91, 1), [(nose, left, ridge)]), ((.63, 1, 1), [(ridge, right, nose)]),
                   ((.02, .42, .72), quad(left, back_l, back_r, ridge)), ((.05, .63, .91), [(ridge, back_r, right)])])
# One eighth of a parallel ribbon. Repeating full tiles keeps the bar the same width
# on short and long notes. Only the final partial tile tapers as it reaches the horizon or gate.
tile = math.hypot(140, 40) / 5
mesh('song_ribbon', [((.08, .60, .88), quad((-3.2, 0, 0), (3.2, 0, 0), (3.2, 0, -tile), (-3.2, 0, -tile)))])
mesh('song_release', [((.68, 1, 1), strip(-3.8, 0, 3.8, 0, 1.7))])
mesh('song_hit', [((.16, 1, .42), strip(-6, -1, -2, 3, 2.7) + strip(-2, 3, 6, -5, 2.7))])
mesh('song_retry', [((1, .15, .09), strip(-4, -4, 4, 4, 2.5) + strip(-4, 4, 4, -4, 2.5))])

# One moving pair, drawn only at the next due key. Leave the centre clear for the note tip.
forks = []
for side in (-1, 1):
    forks += strip(side*7.6, -3.7, side*7.6, 3.7, 1.3)
    forks += strip(side*7.6, 3.7, side*5.8, 3.7, 1.3)
mesh('song_brackets', [((1, .85, .39), forks)])

# The finger for the next note lies just in front of its key, and reads upright from the player's
# side. On see-through glasses the dark face is not there at all, only the raised numeral, so that
# is drawn large: about a centimetre tall on a full-sized key.
def finger_badge(number, strokes):
    size = 1.5
    face = quad((-4.4*size, 0, -5.2*size), (4.4*size, 0, -5.2*size), (4.4*size, 0, 5.2*size), (-4.4*size, 0, 5.2*size))
    ink = []
    for ax, az, bx, bz in strokes:
        for tri in strip(ax*size, az*size, bx*size, bz*size, 1.1*size):
            ink.append([(x, .45, z) for x, _, z in tri])
    mesh('song_finger_' + str(number), [((.018, .13, .18), face), ((.85, 1, 1), ink)])

finger_badge(1, [(-1.4,-1.5, .4,-3.2), (.4,-3.2, .4,3.2), (-1.5,3.2, 2,3.2)])
finger_badge(2, [(-2,-2, -1.1,-3), (-1.1,-3, 1.3,-3), (1.3,-3, 2.1,-2), (2.1,-2, 1.8,-.7),
                 (1.8,-.7, -2,3), (-2,3, 2.1,3)])
finger_badge(3, [(-2,-3, 1.6,-3), (1.6,-3, 2.1,-1.3), (2.1,-1.3, .6,0),
                 (-.9,0, .6,0), (.6,0, 2.1,1.4), (2.1,1.4, 1.6,3), (1.6,3, -2,3)])
finger_badge(4, [(1.2,-3.2, -2.2,1.2), (-2.2,1.2, 2.3,1.2), (1.2,-3.2, 1.2,3.2)])
finger_badge(5, [(1.8,-3, -1.6,-3), (-1.6,-3, -1.8,-.5), (-1.8,-.5, .8,-.7), (.8,-.7, 2.1,.5),
                 (2.1,.5, 2.1,1.8), (2.1,1.8, 1,3), (1,3, -2,3)])
