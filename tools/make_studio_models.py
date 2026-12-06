"""Rebuild the studio's metre-scaled GLBs with blender -b -P tools/make_studio_models.py."""
from math import cos, radians, sin
from pathlib import Path

import bpy

DEST = Path(__file__).resolve().parents[1] / "app/src/main/assets/studio"
DEST.mkdir(parents=True, exist_ok=True)
bpy.ops.wm.read_factory_settings(use_empty=True)


def finish(name):
    # Each file has one draw mesh, with subsets for its materials.
    bpy.ops.object.select_all(action="SELECT")
    bpy.context.view_layer.objects.active = bpy.context.selected_objects[0]
    bpy.ops.object.join()
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
    bpy.context.object.name = name
    bpy.ops.export_scene.gltf(filepath=str(DEST / (name + ".glb")), export_yup=True)
    bpy.ops.object.delete()


def material(name, rgb, metallic=0, glow=0):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    shader = mat.node_tree.nodes["Principled BSDF"]
    shader.inputs["Base Color"].default_value = (*rgb, 1)
    shader.inputs["Metallic"].default_value = metallic
    shader.inputs["Roughness"].default_value = 0.48
    shader.inputs["Emission Color"].default_value = (*rgb, 1)
    shader.inputs["Emission Strength"].default_value = glow
    return mat


def block(center, size, mat, bevel=0, yaw=0):
    bpy.ops.mesh.primitive_cube_add(size=1, location=center)
    obj = bpy.context.object
    obj.dimensions = size
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    obj.rotation_euler.z = radians(yaw)
    obj.data.materials.append(mat)
    if bevel:
        edge = obj.modifiers.new("Rounded edge", "BEVEL")
        edge.width, edge.segments = bevel, 3
        bpy.ops.object.modifier_apply(modifier=edge.name)
        normals = obj.modifiers.new("Face normals", "WEIGHTED_NORMAL")
        bpy.ops.object.modifier_apply(modifier=normals.name)


ivory = material("Ivory", (.89, .86, .76))
ebony = material("Graphite", (.021, .027, .032))
wood = material("Walnut", (.22, .092, .044))
oak = material("Oak", (.42, .235, .12))
brass = material("Brushed brass", (.62, .38, .13), metallic=.65)
felt = material("Deep teal felt", (.026, .095, .099))
light = material("Amber light", (.92, .56, .23), glow=2)

block((0, 0, 0), (.044, .183, .022), ivory, .003)
finish("ivory")
block((0, 0, 0), (.026, .115, .026), ebony, .0025)
finish("ebony")

block((0, 0, -.023), (.69, .245, .029), wood, .009)
for x in (-.331, .331):
    block((x, 0, -.002), (.017, .241, .044), wood, .006)
block((0, .106, .002), (.65, .028, .04), ebony, .004)
block((0, -.115, -.010), (.651, .004, .003), brass, .001)
block((0, .092, .009), (.645, .005, .007), felt)
finish("case")

# Lettering lies on the front ends of the white keys, facing the seated player.
for i in range(14):
    bpy.ops.object.text_add(location=((i - 6.5) * .046, -.066, .0115))
    obj = bpy.context.object
    obj.data.body = "CDEFGAB"[i % 7]
    obj.data.align_x = obj.data.align_y = "CENTER"
    obj.data.size = .020
    obj.data.materials.append(ebony)
    bpy.ops.object.convert(target="MESH")
finish("letters")

# Three acoustic baffles form an open, shallow arc behind the music stand.
for x, y, angle in ((0, 2.55, 0), (-1.68, 2.1, 30), (1.68, 2.1, -30)):
    c, s = cos(radians(angle)), sin(radians(angle))

    def baffle(u, v, z, size, mat, bevel=0):
        block((x + c*u - s*v, y + s*u + c*v, z), size, mat, bevel, angle)

    baffle(0, 0, .02, (1.66, .085, 1.85), felt, .045)
    for i in range(19):
        u = (i - 9) * .084
        height = 1.71 - .26 * (1 + cos(i * .66)) / 2
        baffle(u, -.056, -.84 + height/2, (.031, .047, height), oak if i % 3 else wood, .009)
    baffle(0, -.053, .885, (1.53, .009, .012), light, .004)
finish("alcove")

# A small luminous pointer above a real key. Its tip sits at the entity origin.
amber = material("Guide amber", (1.0, .52, .035), glow=1.1)
bpy.ops.mesh.primitive_cone_add(vertices=12, radius1=0, radius2=.0065, depth=.013,
                                location=(0, 0, .0065))
bpy.context.object.data.materials.append(amber)
bpy.ops.mesh.primitive_torus_add(major_segments=32, minor_segments=6, major_radius=.0065,
                                 minor_radius=.001, location=(0, 0, .016))
bpy.context.object.data.materials.append(ivory)
finish("guide")

# Frontal glyphs in the local X/Z plane. The guide tilts these towards the seated player.
def stroke(x0, z0, x1, z1, radius, mat):
    from mathutils import Vector
    start, end = Vector((x0, 0, z0)), Vector((x1, 0, z1))
    bpy.ops.mesh.primitive_cylinder_add(vertices=10, radius=radius, depth=(end-start).length,
                                        location=(start+end)/2)
    obj = bpy.context.object
    obj.rotation_euler = (end-start).to_track_quat("Z", "Y").to_euler()
    obj.data.materials.append(mat)


mint = material("Mint check", (.30, 1.0, .60), glow=1.4)
spark = material("Gold spark", (1.0, .82, .28), glow=1.2)
stroke(-.007, 0, -.002, -.005, .0016, mint)
stroke(-.002, -.005, .008, .007, .0016, mint)
for angle in (35, 90, 145, 215, 310):
    c, s = cos(radians(angle)), sin(radians(angle))
    stroke(.011*c, .011*s, .014*c, .014*s, .00085, spark)
finish("strike_ok")

coral = material("Coral cross", (1.0, .24, .17), glow=1.2)
stroke(-.0065, -.0065, .0065, .0065, .0018, coral)
stroke(-.0065, .0065, .0065, -.0065, .0018, coral)
finish("strike_miss")
