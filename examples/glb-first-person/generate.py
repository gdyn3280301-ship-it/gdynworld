"""Build the optional first-person gauntlet with Python 3, no Blender dependency."""
from math import sin, cos, pi
from pathlib import Path
from struct import pack
import json

# In model space +Z goes towards the fingers, -Y towards the top of the hand.
shell, joint, trim, light = [], [], [], []


def ring(z, r, x=0, y=0, h=.83):
    return [(x + r*cos(i*pi/4 + pi/8), y + h*r*sin(i*pi/4 + pi/8), z) for i in range(8)]


def loft(dest, *sections):
    for a, b in zip(sections, sections[1:]):
        for i in range(8):
            dest.extend((a[i-1], a[i], b[i], a[i-1], b[i], b[i-1]))
    for i in range(1, 7):
        dest.extend((sections[0][0], sections[0][i+1], sections[0][i],
                     sections[-1][0], sections[-1][i], sections[-1][i+1]))


loft(joint, ring(.03, .105), ring(.38, .064), ring(.49, .076))
loft(shell, ring(.05, .12), ring(.24, .105), ring(.28, .084))
loft(trim, ring(.265, .099), ring(.28, .097), ring(.29, .088))
loft(light, ring(.298, .088), ring(.31, .086))
loft(shell, ring(.318, .09), ring(.33, .094), ring(.367, .075))
loft(shell, ring(.393, .072), ring(.426, .094), ring(.482, .09), ring(.50, .076))
for x in (-.063, -.021, .021, .063):
    loft(joint, ring(.467, .022, x, .006, 2), ring(.524, .022, x, .014, 2))
    loft(trim, ring(.485, .023, x, -.037), ring(.507, .02, x, -.034))
for z in (.15, .186, .222):
    loft(light, ring(z, .042, 0, -.087 + .06*z, .17), ring(z+.014, .042, 0, -.086 + .06*z, .17))

data = bytearray()
views, attrs, parts, mats = [], [], [], []
for i, (name, verts, color) in enumerate([
    ("Ceramic", shell, [.38, .53, .64]), ("Rubber", joint, [.025, .039, .055]),
    ("Copper", trim, [.8, .26, .047]), ("Strip", light, [.02, .85, .79])
]):
    start = len(data)
    for v in verts:
        data.extend(pack("<fff", *v))
    views.append(dict(buffer=0, byteOffset=start, byteLength=len(data)-start))
    axes = list(zip(*verts))
    attrs.append(dict(bufferView=i, type="VEC3", componentType=5126, count=len(verts),
                      min=list(map(min, axes)), max=list(map(max, axes))))
    parts.append(dict(attributes=dict(POSITION=i), material=i))
    mats.append(dict(name=name, pbrMetallicRoughness=dict(baseColorFactor=color+[1],
                     metallicFactor=.6 if i==2 else .05, roughnessFactor=.45)))
doc = dict(asset=dict(version="2.0"), scene=0, scenes=[dict(nodes=[0])],
           nodes=[dict(name="Glove", mesh=0)], meshes=[dict(primitives=parts)],
           materials=mats, buffers=[dict(byteLength=len(data))], bufferViews=views, accessors=attrs)
header = json.dumps(doc, separators=(",", ":")).encode()
header += b" " * (-len(header) % 4)
path = Path(__file__).parent / "assets/models/gauntlet.glb"
path.parent.mkdir(exist_ok=True, parents=True)
path.write_bytes(pack("<4sIII4s", b"glTF", 2, 28+len(header)+len(data), len(header), b"JSON")
                 + header + pack("<I4s", len(data), b"BIN\0") + data)
