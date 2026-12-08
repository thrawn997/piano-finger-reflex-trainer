"""Generate the opaque, unlit geometry for the XR song runway. Run with plain Python."""
import json
import math
import struct
from pathlib import Path

DEST = Path(__file__).resolve().parents[1] / "app/src/main/assets/studio"
# Coordinates below are in millimetres. The key gate is Z=0, and the player sits towards +Z.
def mesh(name, surfaces):
    points, normals, colours, order = [], [], [], []
    vertices = {}
    for colour, triangles in surfaces:
        for a, b, c in triangles:
            ux, uy, uz = (b[i] - a[i] for i in range(3))
            vx, vy, vz = (c[i] - a[i] for i in range(3))
            n = (uy*vz - uz*vy, uz*vx - ux*vz, ux*vy - uy*vx)
            if n[1] < 0:
                b, c = c, b
                n = tuple(-v for v in n)
            normal = tuple(v / math.hypot(*n) for v in n)
            for point in (a, b, c):
                key = point, normal, colour
                if key not in vertices:
                    vertices[key] = len(points)
                    points.append(tuple(v * .001 for v in point))
                    normals.append(normal)
                    colours.append(colour)
                order.append(vertices[key])
    raw = b''.join(struct.pack('<3f', *v) for rows in (points, normals, colours) for v in rows)
    size = len(raw) // 3
    access = [{"bufferView": i, "componentType": 5126, "type": "VEC3", "count": len(points)} for i in range(3)]
    access[0].update(min=list(map(min, zip(*points))), max=list(map(max, zip(*points))))
    # SceneCore on Aura requires an explicit unsigned-short index buffer for every primitive.
    indices = struct.pack('<%dH' % len(order), *order)
    views = [{"buffer": 0, "byteOffset": i * size, "byteLength": size, "target": 34962} for i in range(3)]
    views.append({"buffer": 0, "byteOffset": len(raw), "byteLength": len(indices), "target": 34963})
    access.append({"bufferView": 3, "componentType": 5123, "type": "SCALAR", "count": len(order)})
    raw += indices
    raw += b'\0' * (-len(raw) % 4)
    doc = {"asset": {"version": "2.0", "generator": "tools/make_song_lanes.py"},
           "extensionsUsed": ["KHR_materials_unlit"], "scene": 0, "scenes": [{"nodes": [0]}],
           "nodes": [{"name": name, "mesh": 0}], "meshes": [{"primitives": [
               {"attributes": {"POSITION": 0, "NORMAL": 1, "COLOR_0": 2}, "indices": 3, "material": 0}]}],
           "materials": [{"doubleSided": True, "extensions": {"KHR_materials_unlit": {}},
                          "pbrMetallicRoughness": {"metallicFactor": 0, "roughnessFactor": 1}}],
           "accessors": access, "buffers": [{"byteLength": len(raw)}], "bufferViews": views}
    text = json.dumps(doc, separators=(',', ':')).encode()
    text += b' ' * (-len(text) % 4)
    data = struct.pack('<I4s', len(text), b'JSON') + text + struct.pack('<I4s', len(raw), b'BIN\0') + raw
    (DEST / (name + '.glb')).write_bytes(struct.pack('<4sII', b'glTF', 2, 12 + len(data)) + data)


def quad(a, b, c, d):
    return [(a, b, c), (a, c, d)]


def strip(ax, az, bx, bz, width):
    dx, dz = bx - ax, bz - az
    length = (dx * dx + dz * dz) ** .5
    x, z = -dz / length * width / 2, dx / length * width / 2
    return quad((ax-x, 0, az-z), (ax+x, 0, az+z), (bx+x, 0, bz+z), (bx-x, 0, bz-z))


# Rails tilt up away from the key. Clock-driven note motion follows this exact gradient.
rails = []
for side in (-1, 1):
    x = side * 9.0
    rails += quad((x-.55, 0, 0), (x+.55, 0, 0), (x+.22, 43, -146), (x-.22, 43, -146))
mesh('song_lane', [((.028, .22, .30), rails), ((1, .63, .12), strip(-9, 0, 9, 0, 2.4))])
# A cut-glass pick points at the key. Its pointed nose is the timestamped end.
nose, left, right = (0, 1, 0), (-7, 1, -6), (7, 1, -6)
back_l, back_r, ridge = (-5, 2, -12), (5, 2, -12), (0, 5, -7)
mesh('song_note', [((.12, .91, 1), [(nose, left, ridge)]), ((.63, 1, 1), [(ridge, right, nose)]),
                   ((.02, .42, .72), quad(left, back_l, back_r, ridge)), ((.05, .63, .91), [(ridge, back_r, right)])])
mesh('song_hit', [((.16, 1, .42), strip(-6, -1, -2, 3, 2.7) + strip(-2, 3, 6, -5, 2.7))])
mesh('song_retry', [((1, .15, .09), strip(-4, -4, 4, 4, 2.5) + strip(-4, 4, 4, -4, 2.5))])

# One moving pair, drawn only at the next due key. Leave the centre clear for the note tip.
forks = []
for side in (-1, 1):
    forks += strip(side*7.6, -3.7, side*7.6, 3.7, 1.3)
    forks += strip(side*7.6, 3.7, side*5.8, 3.7, 1.3)
mesh('song_brackets', [((1, .85, .39), forks)])

# Right-hand starting cues sit just in front of the opening gate. Raised numerals remain visible
# on an additive display even when the dark face blends into the room.
def finger_badge(number, strokes):
    face = quad((-4.4, 0, -5.2), (4.4, 0, -5.2), (4.4, 0, 5.2), (-4.4, 0, 5.2))
    ink = []
    for ax, az, bx, bz in strokes:
        for tri in strip(ax, az, bx, bz, 1.1):
            ink.append([(x, .45, z) for x, _, z in tri])
    mesh('song_finger_' + str(number), [((.018, .13, .18), face), ((.85, 1, 1), ink)])

finger_badge(1, [(-1.4,-1.5, .4,-3.2), (.4,-3.2, .4,3.2), (-1.5,3.2, 2,3.2)])
finger_badge(3, [(-2,-3, 1.6,-3), (1.6,-3, 2.1,-1.3), (2.1,-1.3, .6,0),
                 (-.9,0, .6,0), (.6,0, 2.1,1.4), (2.1,1.4, 1.6,3), (1.6,3, -2,3)])
