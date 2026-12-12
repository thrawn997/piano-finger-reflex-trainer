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
GOLD, GOLD_CREST, CYAN_RAIL = (1, .63, .12), (1, .92, .62), (.12, .62, .80)
VIOLET, VIOLET_CREST, VIOLET_RAIL = (1, .40, .92), (1, .84, 1), (.58, .30, .92)
LEFT_BAR, LEFT_CREST, LEFT_RAIL = (1, .60, .08), (1, .94, .60), (.95, .44, .06)
LEFT_BLACK_BAR, LEFT_BLACK_CREST, LEFT_BLACK_RAIL = (1, .28, .50), (1, .82, .88), (.92, .16, .40)
RIGHT_BAR, RIGHT_CREST = (.18, .86, 1), (.80, 1, 1)
for name, half_width, bar, crest, rail in [
    ('song_pad', 5.6, GOLD, GOLD_CREST, CYAN_RAIL),
    ('song_pad_black', 4.5, VIOLET, VIOLET_CREST, VIOLET_RAIL),
    ('song_pad_left', 5.6, LEFT_BAR, LEFT_CREST, LEFT_RAIL),
    ('song_pad_left_black', 4.5, LEFT_BLACK_BAR, LEFT_BLACK_CREST, LEFT_BLACK_RAIL),
    ('song_pad_right', 5.6, RIGHT_BAR, RIGHT_CREST, CYAN_RAIL),
]:
    pad = []
    for side in (-1, 1):
        x = side * half_width
        pad += quad((x-1.25, 0, 0), (x+1.25, 0, 0), (x+.55, 0, SLIDE), (x-.55, 0, SLIDE))
    crest_strip = [[(px, py + .35, pz) for px, py, pz in tri] for tri in strip(-(half_width - .5), 0, half_width - .5, 0, 1.1)]
    mesh(name, [(rail, pad), (bar, strip(-half_width, 0, half_width, 0, 3.3)), (crest, crest_strip)])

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
mesh('song_ray', [((.12, .70, .90), ray)])
mesh('song_ray_black', [((.66, .34, .96), ray)])
mesh('song_ray_left', [((.98, .56, .10), ray)])
mesh('song_ray_left_black', [((1, .26, .48), ray)])

# The hub: a sculpted 8-faceted crystal prism inside a dual gyroscopic halo, turning slowly.
# The song cards go round it, and the notes of a song come out of it. Drawn about its own middle.
def gem(radius, top, bottom, sides=8):
    faces = {0: [], 1: [], 2: []}
    rim = [(radius * math.sin(2 * math.pi * k / sides), 0, radius * math.cos(2 * math.pi * k / sides)) for k in range(sides)]
    for k in range(sides):
        a, b = rim[k], rim[(k + 1) % sides]
        faces[k % 2].append((a, b, (0, top, 0)))
        faces[2 if k % 2 else 1].append((a, b, (0, -bottom, 0)))
    return faces

def ring(inner, outer, y, sides=24, gaps=(), tilt_x=0.0):
    tris = []
    ct, st = math.cos(tilt_x), math.sin(tilt_x)
    def pt(r, a):
        x, py, z = r * math.sin(a), y, r * math.cos(a)
        return (x, py * ct - z * st, py * st + z * ct)
    for k in range(sides):
        if k in gaps:
            continue
        a0, a1 = 2 * math.pi * k / sides, 2 * math.pi * (k + 1) / sides
        tris += quad(pt(inner, a0), pt(outer, a0), pt(outer, a1), pt(inner, a1))
    return tris

facets = gem(11.5, 16.5, 12.0, sides=8)
mesh('song_hub', [((.80, 1, 1), facets[0]), ((.14, .92, 1), facets[1]), ((.05, .64, .92), facets[2]),
                  # Eight gaps in the outer gold halo + tilted inner cyan orbit ring: unmistakable 3D spin.
                  ((1, .82, .30), ring(19.0, 22.8, -13.0, gaps=range(0, 24, 3))),
                  ((.38, .96, 1), ring(15.0, 16.6, -2.0, sides=24, gaps=(0, 6, 12, 18), tilt_x=math.radians(26)))])

# A sculpted crystal chevron points at the key. Its pointed nose at (0, 1, 0) is the timestamped end.
def chevron(name, width, shoulder_z, back_w, back_z, notch_z, ridge_f_z, ridge_b_z, spine_w, spine_y, spine_z, colours):
    nose = (0, 1, 0)
    left, right = (-width, 1, shoulder_z), (width, 1, shoulder_z)
    back_l, back_r, notch = (-back_w, 1.8, back_z), (back_w, 1.8, back_z), (0, 2.2, notch_z)
    ridge_f, ridge_b = (0, 5.4, ridge_f_z), (0, 4.6, ridge_b_z)
    spine_l, spine_r = (-spine_w, spine_y, spine_z), (spine_w, spine_y, spine_z)
    # Catch light along the two leading facets. Keep the timestamped point at the gate.
    def edge(sign):
        outer = (sign * width, 1.15, shoulder_z)
        inner = (sign * (width - 1.2), 1.95, shoulder_z - .2)
        return quad((0, 1.15, 0), outer, inner, (0, 2.05, -1.1))
    c_crest, c_left, c_right, c_back = colours
    mesh(name, [
        (c_crest, edge(-1) + edge(1) + [(nose, spine_l, ridge_f), (nose, ridge_f, spine_r), (ridge_f, spine_l, ridge_b), (ridge_f, ridge_b, spine_r)]),
        (c_left, [(nose, left, spine_l), (spine_l, left, back_l), (spine_l, back_l, ridge_b)]),
        (c_right, [(nose, spine_r, right), (spine_r, back_r, right), (spine_r, ridge_b, back_r)]),
        (c_back, [(ridge_b, back_l, notch), (ridge_b, notch, back_r)]),
    ])

chevron('song_note', 7.2, -6.2, 5.2, -13.0, -10.5, -5.2, -10.2, 1.1, 4.6, -5.8,
        ((.82, 1, 1), (.14, .92, 1), (.38, .96, 1), (.03, .50, .82)))
# Warm amber-gold chevron for left-hand white keys in two-hand arrangements.
chevron('song_note_left', 7.2, -6.2, 5.2, -13.0, -10.5, -5.2, -10.2, 1.1, 4.6, -5.8,
        ((1, .95, .64), (1, .62, .08), (1, .74, .22), (.76, .34, .04)))
# The note of a black key: blazing magenta-violet, slimmer and longer, with a rose-white dorsal crest.
chevron('song_note_black', 4.6, -8.2, 2.8, -17.5, -14.8, -7.2, -14.2, .85, 4.5, -7.8,
        ((1, .88, 1), (1, .50, .96), (1, .68, .98), (.48, .16, .82)))
# Warm rose-magenta slimmer chevron for left-hand black keys in two-hand arrangements.
chevron('song_note_left_black', 4.6, -8.2, 2.8, -17.5, -14.8, -7.2, -14.2, .85, 4.5, -7.8,
        ((1, .84, .90), (1, .26, .48), (1, .44, .62), (.74, .10, .30)))

# One fifth of a parallel ribbon as a 3-band glowing light-pipe: luminous center core flanked by deep outer rails.
tile = math.hypot(140, 40) / 5
def ribbon(name, outer_w, core_w, outer_colour, core_colour):
    mesh(name, [
        (outer_colour, quad((-outer_w, 0, 0), (-core_w, .2, 0), (-core_w, .2, -tile), (-outer_w, 0, -tile))
                       + quad((core_w, .2, 0), (outer_w, 0, 0), (outer_w, 0, -tile), (core_w, .2, -tile))),
        (core_colour, quad((-core_w, .35, 0), (core_w, .35, 0), (core_w, .35, -tile), (-core_w, .35, -tile))),
    ])

ribbon('song_ribbon', 3.2, 1.1, (.06, .54, .84), (.56, .98, 1.0))
mesh('song_release', [((.78, 1, 1), strip(-3.9, 0, 3.9, 0, 1.8))])
ribbon('song_ribbon_black', 2.5, .9, (.56, .22, .90), (1.0, .74, 1.0))
mesh('song_release_black', [((1, .84, 1), strip(-3.2, 0, 3.2, 0, 1.8))])
ribbon('song_ribbon_left', 3.2, 1.1, (.86, .42, .05), (1.0, .86, .40))
mesh('song_release_left', [((1, .92, .56), strip(-3.9, 0, 3.9, 0, 1.8))])
ribbon('song_ribbon_left_black', 2.5, .9, (.84, .14, .38), (1.0, .68, .78))
mesh('song_release_left_black', [((1, .78, .86), strip(-3.2, 0, 3.2, 0, 1.8))])
# Hit feedback lies flat around the existing check. Gaps and arrows carry timing even without colour.
def sparks(n):
    faces = []
    for i in range(n):
        angle = 2 * math.pi * (i + .5) / n
        def at(r, w=0):
            return (r * math.sin(angle) + w * math.cos(angle), .4, r * math.cos(angle) - w * math.sin(angle))
        faces += quad(at(8.5), at(9.5, -.85), at(11.1), at(9.5, .85))
    return faces

mesh('song_perfect', [((.38, 1, .78), ring(7, 8.25, 0)), ((.90, 1, 1), sparks(4))])
mesh('song_phrase', [((1, .66, .06), ring(7, 8.35, 0, gaps=range(1, 24, 3))), ((1, .94, .54), sparks(8))])
for name, direction, colour, gap in [('early', -1, (.37, .82, 1), 12), ('late', 1, (1, .60, .22), 0)]:
    arrow = strip(-3, direction * 7.7, 0, direction * 10.4, 1.6) + strip(0, direction * 10.4, 3, direction * 7.7, 1.6)
    mesh('song_' + name, [(colour, ring(7.1, 8.4, 0, gaps=[(gap + i) % 24 for i in range(-3, 3)])),
                          ((1, 1, .92), arrow)])

# A mint thread burns down along the original ribbon, preserving the hand colour on either side.
mesh('song_hold', [((.32, 1, .55), quad((-1.55, 0, 0), (1.55, 0, 0), (1.55, 0, -tile), (-1.55, 0, -tile)))])
hit_crest = [[(px, py + .35, pz) for px, py, pz in tri] for tri in strip(-5.6, -1, -2, 2.7, 1.0) + strip(-2, 2.7, 5.6, -4.6, 1.0)]
mesh('song_hit', [((.12, .96, .42), strip(-6.2, -1, -2, 3.2, 2.9) + strip(-2, 3.2, 6.2, -5.2, 2.9)), ((.70, 1, .82), hit_crest)])
retry_crest = [[(px, py + .35, pz) for px, py, pz in tri] for tri in strip(-3.6, -3.6, 3.6, 3.6, .95) + strip(-3.6, 3.6, 3.6, -3.6, .95)]
mesh('song_retry', [((1, .14, .08), strip(-4.2, -4.2, 4.2, 4.2, 2.6) + strip(-4.2, 4.2, 4.2, -4.2, 2.6)), ((1, .62, .48), retry_crest)])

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
key_slab('song_key', rim=(.34, .96, 1), fill=(.04, .36, .48), **WHITE_SLAB)
key_slab('song_key_black', rim=(1, .60, .98), fill=(.42, .14, .48), **BLACK_SLAB)
key_slab('song_key_left', rim=(1, .72, .18), fill=(.46, .24, .03), **WHITE_SLAB)
key_slab('song_key_left_black', rim=(1, .38, .58), fill=(.48, .08, .22), **BLACK_SLAB)
# What was played, on the key it was played on: green for the key that was wanted, red for any other.
# A wrong key and the key that was wanted are then both lit, side by side, and the slip is seen.
key_slab('song_key_ok', rim=(.20, 1, .52), fill=(.04, .52, .22), **WHITE_SLAB)
key_slab('song_key_ok_black', rim=(.20, 1, .52), fill=(.04, .52, .22), **BLACK_SLAB)
key_slab('song_key_bad', rim=(1, .20, .12), fill=(.55, .05, .03), **WHITE_SLAB)
key_slab('song_key_bad_black', rim=(1, .20, .12), fill=(.55, .05, .03), **BLACK_SLAB)

# One moving pair, drawn only at the next due key. Leave the centre clear for the note tip.
forks = []
for side in (-1, 1):
    forks += strip(side*7.6, -3.7, side*7.6, 3.7, 1.9)
    forks += strip(side*7.6, 3.7, side*5.8, 3.7, 1.9)
mesh('song_brackets', [((1, .86, .40), forks)])
mesh('song_brackets_black', [((1, .54, .98), forks)])
mesh('song_brackets_right', [((.34, .96, 1), forks)])
mesh('song_brackets_left_black', [((1, .34, .56), forks)])

# Beat and bar dividers moving down the parallel runway across the eight white keys (7 * 23.5mm = 164.5mm),
# and full two-octave dividers across all fourteen white keys (13 * 23.5mm = 305.5mm) for two-hand songs.
mesh('song_barline', [((1.0, .92, .72), strip(-12, 0, 177, 0, 1.7))])
mesh('song_beatline', [((.22, .74, .92), strip(-10, 0, 175, 0, 0.95))])
mesh('song_barline_two', [((1.0, .92, .72), strip(-12, 0, 318, 0, 1.7))])
mesh('song_beatline_two', [((.22, .74, .92), strip(-10, 0, 316, 0, 0.95))])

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
