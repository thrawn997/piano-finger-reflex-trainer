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


# Where a note lands: a bar across its key at the far end of the keys. A note that is late slides on
# down the key towards the player between two short rails. These are the only shapes that have to
# lie square on a key, and they are short: a few degrees out in how the keys were lined up moves them
# by a millimetre or two, where a rail the length of a key would visibly run off it.
# See-through glasses add light to the room and cannot darken it: a rail has to be bright enough,
# and wide enough, to be seen against white keys.
#
# At the far end of the keys a white key is the narrow tail of it that runs between the black keys,
# hardly wider than a black key. A bar as wide as the front of a white key lay half across the black
# key beside it there. So the bar of a white key is as wide as its tail and gold, and the bar of a
# black key is violet, a little narrower, and lies further up the keys in a row of its own.
SLIDE = 33
GOLD, CYAN_RAIL = (1, .63, .12), (.09, .52, .68)
VIOLET, VIOLET_RAIL = (1, .40, .92), (.55, .26, .88)
for name, half_width, bar, rail in [('song_pad', 5.6, GOLD, CYAN_RAIL), ('song_pad_black', 4.5, VIOLET, VIOLET_RAIL)]:
    pad = []
    for side in (-1, 1):
        x = side * half_width
        pad += quad((x-1.2, 0, 0), (x+1.2, 0, 0), (x+.6, 0, SLIDE), (x-.6, 0, SLIDE))
    mesh(name, [(rail, pad), (bar, strip(-half_width, 0, half_width, 0, 3.2))])

# Every black key of the octave a song is played in, whether the song uses it or not: two fine lines
# just inside its edges, about the row its notes land in. Fine, not dim: what is dim is not seen at all
# on see-through glasses. The twos and threes of them say which key is
# which, and where they do not lie on the black keys the player can see that the keys need lining up
# again. Clear of the rails of the bar that lies between them, so that the two never flicker.
sides = []
for side in (-1, 1):
    sides += strip(side * 6.0, -11, side * 6.0, 15, 1.1)
mesh('song_black', [((.58, .32, .90), sides + strip(-6.0, -11, 6.0, -11, 1.1))])

# The way there: one fine string from the landing place back to the hub the notes come out of, a chord
# of 200 mm running away along -Z with a low arch over it. It is turned and scaled to reach the hub from
# each key, and the notes ride along it. SpatialSongs' SongRunway uses the same two numbers.
CHORD, ARCH = 200.0, 16.0
ray = []
STEPS = 12
for i in range(STEPS):
    p0, p1 = i / STEPS, (i + 1) / STEPS
    w0, w1 = 1.5 - .7 * p0, 1.5 - .7 * p1
    y0, y1 = ARCH * math.sin(math.pi * p0), ARCH * math.sin(math.pi * p1)
    ray += quad((-w0, y0, -CHORD * p0), (w0, y0, -CHORD * p0), (w1, y1, -CHORD * p1), (-w1, y1, -CHORD * p1))
# Fine as it is, it has to be as bright as anything else here to be seen at all on see-through glasses.
mesh('song_ray', [((.11, .66, .86), ray)])
mesh('song_ray_black', [((.62, .30, .92), ray)])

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
# The note of a black key: violet, and a slimmer, longer splinter, so that it is told from the note
# of a white key by its shape as well as its colour.
nose, left, right = (0, 1, 0), (-4.4, 1, -8), (4.4, 1, -8)
back_l, back_r, ridge = (-2.6, 2, -17), (2.6, 2, -17), (0, 5, -9)
mesh('song_note_black', [((1, .52, .96), [(nose, left, ridge)]), ((1, .80, 1), [(ridge, right, nose)]),
                         ((.46, .14, .78), quad(left, back_l, back_r, ridge)), ((.70, .30, .95), [(ridge, back_r, right)])])
# One eighth of a parallel ribbon. Repeating full tiles keeps the bar the same width
# on short and long notes. Only the final partial tile tapers as it reaches the horizon or gate.
tile = math.hypot(140, 40) / 5
mesh('song_ribbon', [((.08, .60, .88), quad((-3.2, 0, 0), (3.2, 0, 0), (3.2, 0, -tile), (-3.2, 0, -tile)))])
mesh('song_release', [((.68, 1, 1), strip(-3.8, 0, 3.8, 0, 1.7))])
mesh('song_ribbon_black', [((.60, .26, .92), quad((-2.5, 0, 0), (2.5, 0, 0), (2.5, 0, -tile), (-2.5, 0, -tile)))])
mesh('song_release_black', [((1, .78, 1), strip(-3.1, 0, 3.1, 0, 1.7))])
mesh('song_hit', [((.16, 1, .42), strip(-6, -1, -2, 3, 2.7) + strip(-2, 3, 6, -5, 2.7))])
mesh('song_retry', [((1, .15, .09), strip(-4, -4, 4, 4, 2.5) + strip(-4, 4, 4, -4, 2.5))])

# The key to play next, lit as a key: the whole front of a white key, where it is as wide as it gets and
# lies beside no black key, and the whole top of a black one. The bars at the hit line are among the
# black keys, where a white key is a strip hardly wider than they are; read there, an E was played as
# the E flat beside it more often than not. Lined up half a centimetre out, the front of a white key
# is still plainly that key. A bright rim with a dimmer middle, so that the key shows through it.
# Z=0 is the line the keys were measured along, where they are played, and the player is at +Z.
def key_slab(name, half, near, far, rim, fill, edge=1.7):
    around = (strip(-half, near, half, near, edge) + strip(-half, far, half, far, edge) +
              strip(-half + edge / 2, near, -half + edge / 2, far, edge) + strip(half - edge / 2, near, half - edge / 2, far, edge))
    inside = quad((-half + edge, 0, near - edge / 2), (half - edge, 0, near - edge / 2), (half - edge, 0, far + edge / 2), (-half + edge, 0, far + edge / 2))
    mesh(name, [(rim, around), (fill, inside)])

WHITE_SLAB = dict(half=9.8, near=8, far=-36)
BLACK_SLAB = dict(half=4.7, near=-40, far=-112)
key_slab('song_key', rim=(.30, .95, 1), fill=(.03, .34, .44), **WHITE_SLAB)
key_slab('song_key_black', rim=(1, .58, .98), fill=(.40, .13, .46), **BLACK_SLAB)
# What was played, on the key it was played on: green for the key that was wanted, red for any other.
# A wrong key and the key that was wanted are then both lit, side by side, and the slip is seen.
key_slab('song_key_ok', rim=(.20, 1, .50), fill=(.04, .50, .20), **WHITE_SLAB)
key_slab('song_key_ok_black', rim=(.20, 1, .50), fill=(.04, .50, .20), **BLACK_SLAB)
key_slab('song_key_bad', rim=(1, .20, .12), fill=(.55, .05, .03), **WHITE_SLAB)
key_slab('song_key_bad_black', rim=(1, .20, .12), fill=(.55, .05, .03), **BLACK_SLAB)

# One moving pair, drawn only at the next due key. Leave the centre clear for the note tip.
forks = []
for side in (-1, 1):
    forks += strip(side*7.6, -3.7, side*7.6, 3.7, 1.9)
    forks += strip(side*7.6, 3.7, side*5.8, 3.7, 1.9)
mesh('song_brackets', [((1, .85, .39), forks)])
mesh('song_brackets_black', [((1, .52, .96), forks)])

# Beat and bar dividers moving down the parallel runway across the eight white keys (7 * 23.5mm = 164.5mm).
mesh('song_barline', [((.75, .92, 1.0), strip(-12, 0, 177, 0, 1.6))])
mesh('song_beatline', [((.22, .68, .86), strip(-10, 0, 175, 0, 0.9))])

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
