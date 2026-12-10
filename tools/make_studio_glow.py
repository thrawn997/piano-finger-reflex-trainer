"""Make the studio models for see-through glasses, and the key flashes, with python3 tools/make_studio_glow.py.

Glasses whose lenses add light to the room cannot show black: dark surfaces come out transparent.
The models from make_studio_models.py are dark walnut and graphite, which suits a headset with an
opaque display, so this rewrites their materials into lighter, softly glowing ones and saves each
as <name>_glow.glb. It needs no Blender: only the material list inside each file changes.

It also writes the light pipes and contact marks that sit on top of the played key.
"""
import json
import math
import struct
from pathlib import Path

DEST = Path(__file__).resolve().parents[1] / "app/src/main/assets/studio"

# Material name -> (base colour, glow). Colours are linear RGB, as glTF stores them.
GLOW = {
    "Ivory": ((.89, .86, .76), (.30, .29, .25)),
    "Walnut": ((.45, .22, .10), (.16, .07, .03)),
    "Brushed brass": ((.62, .38, .13), (.25, .15, .05)),
    "Deep teal felt": ((.05, .30, .30), (.02, .12, .12)),
}
# Graphite is the black keys and the rail behind them in the case, and they want different blues.
GRAPHITE = {
    "ebony": ((.05, .09, .28), (.03, .07, .26)),
    "case": ((.10, .14, .22), (.04, .06, .10)),
    # The key names are dark too, and would be holes in the lit keys: the same blue as the black keys reads as ink.
    "letters": ((.04, .08, .30), (.03, .07, .28)),
}


def read(path):
    data = path.read_bytes()
    assert data[:4] == b"glTF", path
    size = struct.unpack_from("<I", data, 12)[0]
    return json.loads(data[20:20 + size]), data[20 + size:]


def write(path, doc, rest):
    text = json.dumps(doc, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    head = struct.pack("<4sII", b"glTF", 2, 12 + 8 + len(text) + len(rest))
    path.write_bytes(head + struct.pack("<I4s", len(text), b"JSON") + text + rest)


def glow(name):
    doc, rest = read(DEST / (name + ".glb"))
    for mat in doc["materials"]:
        base, light = GRAPHITE[name] if mat["name"] == "Graphite" else GLOW[mat["name"]]
        mat["pbrMetallicRoughness"]["baseColorFactor"] = [*base, 1]
        mat["emissiveFactor"] = list(light)
    write(DEST / (name + "_glow.glb"), doc, rest)


def flash(name, rgb, wide, deep, ok):
    """Two inset light pipes with a raised crest, and a contact mark just behind the letter."""
    points, colours, order = [], [], []
    edge = tuple(c * .34 for c in rgb)
    crest = tuple(c + (1 - c) * .40 for c in rgb)

    def ribbon(stations):
        # Stations run in the key's X/Z plane and give the half width at each end or bend.
        first = len(points)
        for i, (x, z, width) in enumerate(stations):
            prev = stations[max(0, i - 1)]
            nxt = stations[min(len(stations) - 1, i + 1)]
            dx, dz = nxt[0] - prev[0], nxt[1] - prev[1]
            length = math.hypot(dx, dz)
            across_x, across_z = -dz / length * width, dx / length * width
            points.extend([(x - across_x, .0002, z - across_z), (x, .0012, z),
                           (x + across_x, .0002, z + across_z)])
            colours.extend((edge, crest, rgb))
            if i:
                a = first + 3 * (i - 1)
                for j in (a, a + 1):
                    order.extend((j, j + 1, j + 4, j, j + 4, j + 3))

    for side in (-1, 1):
        ribbon([(side * wide * x, deep * z, wide * w) for x, z, w in
                ((.40, -.40, .008), (.43, -.16, .034), (.43, .34, .034), (.34, .45, .012))])
    if ok:
        marks = [[(-.18, .17), (-.05, .22), (.20, .12)]]
    else:
        marks = [[(-.15, .12), (.15, .22)], [(-.15, .22), (.15, .12)]]
    for mark in marks:
        ribbon([(x * wide, z * deep, wide * .042) for x, z in mark])

    attributes = []
    views = []
    blob = bytearray()
    def store(rows, component, kind, target, fmt):
        offset = len(blob)
        for row in rows:
            blob.extend(struct.pack(fmt, *row))
        views.append({"buffer": 0, "byteOffset": offset, "byteLength": len(blob) - offset, "target": target})
        attributes.append({"bufferView": len(views) - 1, "componentType": component, "count": len(rows), "type": kind})
        blob.extend(b"\0" * (-len(blob) % 4))
    store(points, 5126, "VEC3", 34962, "<3f")
    attributes[0].update(min=list(map(min, zip(*points))), max=list(map(max, zip(*points))))
    store([(0, 1, 0)] * len(points), 5126, "VEC3", 34962, "<3f")
    store(colours, 5126, "VEC3", 34962, "<3f")
    store([(i,) for i in order], 5123, "SCALAR", 34963, "<H")
    doc = {
        "asset": {"version": "2.0", "generator": "make_studio_glow.py"},
        "extensionsUsed": ["KHR_materials_unlit"],
        "scene": 0, "scenes": [{"nodes": [0]}], "nodes": [{"mesh": 0, "name": name}],
        "materials": [{"name": name, "doubleSided": True, "extensions": {"KHR_materials_unlit": {}},
                       "emissiveFactor": [c * .22 for c in rgb],
                       "pbrMetallicRoughness": {"metallicFactor": 0, "roughnessFactor": .65}}],
        "meshes": [{"name": name, "primitives": [{"attributes": {"POSITION": 0, "NORMAL": 1, "COLOR_0": 2},
                                                  "indices": 3, "material": 0}]}],
        "accessors": attributes, "bufferViews": views, "buffers": [{"byteLength": len(blob)}],
    }
    write(DEST / (name + ".glb"), doc, struct.pack("<I4s", len(blob), b"BIN\0") + blob)


for model in ("ivory", "ebony", "case", "letters"):
    glow(model)
# A little smaller than the key tops, which have rounded edges.
for key, wide, deep in (("white", .040, .179), ("black", .022, .111)):
    flash("flash_%s_ok" % key, (.06, .88, .39), wide, deep, True)
    flash("flash_%s_bad" % key, (.98, .19, .12), wide, deep, False)
