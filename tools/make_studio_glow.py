"""Make the studio models for see-through glasses, and the key flashes, with python3 tools/make_studio_glow.py.

Glasses whose lenses add light to the room cannot show black: dark surfaces come out transparent.
The models from make_studio_models.py are dark walnut and graphite, which suits a headset with an
opaque display, so this rewrites their materials into lighter, softly glowing ones and saves each
as <name>_glow.glb. It needs no Blender: only the material list inside each file changes.

It also writes the key flashes: thin green and red slabs, standing on their base, that the app lays
on top of a white or a black key to show a right or wrong answer.
"""
import json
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


def flash(name, rgb, wide, deep, tall=.0015):
    # Four corners to a face, so each face has its own flat normal.
    faces = [
        ((0, 1, 0), [(-.5, 1, .5), (.5, 1, .5), (.5, 1, -.5), (-.5, 1, -.5)]),
        ((0, -1, 0), [(-.5, 0, -.5), (.5, 0, -.5), (.5, 0, .5), (-.5, 0, .5)]),
        ((0, 0, 1), [(-.5, 0, .5), (.5, 0, .5), (.5, 1, .5), (-.5, 1, .5)]),
        ((0, 0, -1), [(.5, 0, -.5), (-.5, 0, -.5), (-.5, 1, -.5), (.5, 1, -.5)]),
        ((1, 0, 0), [(.5, 0, .5), (.5, 0, -.5), (.5, 1, -.5), (.5, 1, .5)]),
        ((-1, 0, 0), [(-.5, 0, -.5), (-.5, 0, .5), (-.5, 1, .5), (-.5, 1, -.5)]),
    ]
    points, normals, order = [], [], []
    for normal, corners in faces:
        first = len(points)
        points += corners
        normals += [normal] * 4
        order += [first, first + 1, first + 2, first, first + 2, first + 3]
    points = [(x * wide, y * tall, z * deep) for x, y, z in points]
    blob = b"".join(struct.pack("<3f", *p) for p in points)
    blob += b"".join(struct.pack("<3f", *n) for n in normals)
    blob += struct.pack("<%dH" % len(order), *order)
    doc = {
        "asset": {"version": "2.0", "generator": "make_studio_glow.py"},
        "extensionsUsed": ["KHR_materials_unlit"],
        "scene": 0,
        "scenes": [{"nodes": [0]}],
        "nodes": [{"mesh": 0, "name": name}],
        "materials": [{
            "name": name,
            "doubleSided": True,
            # Unlit where the viewer supports it; the glow gives the same colour where it does not.
            "pbrMetallicRoughness": {"baseColorFactor": [*rgb, 1], "metallicFactor": 0, "roughnessFactor": 1},
            "emissiveFactor": list(rgb),
            "extensions": {"KHR_materials_unlit": {}},
        }],
        "meshes": [{"name": name, "primitives": [{"attributes": {"POSITION": 0, "NORMAL": 1}, "indices": 2, "material": 0}]}],
        "accessors": [
            {"bufferView": 0, "componentType": 5126, "count": 24, "type": "VEC3", "min": [-wide / 2, 0, -deep / 2], "max": [wide / 2, tall, deep / 2]},
            {"bufferView": 1, "componentType": 5126, "count": 24, "type": "VEC3"},
            {"bufferView": 2, "componentType": 5123, "count": 36, "type": "SCALAR"},
        ],
        "bufferViews": [
            {"buffer": 0, "byteOffset": 0, "byteLength": 288, "target": 34962},
            {"buffer": 0, "byteOffset": 288, "byteLength": 288, "target": 34962},
            {"buffer": 0, "byteOffset": 576, "byteLength": 72, "target": 34963},
        ],
        "buffers": [{"byteLength": len(blob)}],
    }
    write(DEST / (name + ".glb"), doc, struct.pack("<I4s", len(blob), b"BIN\0") + blob)


for model in ("ivory", "ebony", "case"):
    glow(model)
# A little smaller than the key tops, which have rounded edges.
for key, wide, deep in (("white", .040, .179), ("black", .022, .111)):
    flash("flash_%s_ok" % key, (.10, .85, .35), wide, deep)
    flash("flash_%s_bad" % key, (.95, .18, .12), wide, deep)
