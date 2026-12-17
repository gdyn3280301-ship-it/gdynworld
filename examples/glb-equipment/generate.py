"""Generate the three animated attachment markers. Python 3 standard library."""
import json
from pathlib import Path
from struct import pack

blob, views, attrs = bytearray(), [], []


def floats(rows, shape):
    start = len(blob)
    for row in rows:
        blob.extend(pack("<" + "f" * len(row), *row))
    views.append(dict(buffer=0, byteOffset=start, byteLength=len(blob)-start))
    axes = list(zip(*rows))
    attrs.append(dict(bufferView=len(views)-1, componentType=5126, count=len(rows),
                      type=shape, min=list(map(min, axes)), max=list(map(max, axes))))
    return len(attrs)-1


# A diamond with outward-facing triangles. Node scale stays 1 for equipment.
ring = [(.055,0,0), (0,0,.055), (-.055,0,0), (0,0,-.055), (.055,0,0)]
vertices = []
for a, b in zip(ring, ring[1:]):
    vertices.extend([(0,.08,0), b, a, (0,-.08,0), a, b])
pos = floats(vertices, "VEC3")
times = floats([(i,) for i in range(5)], "SCALAR")
nodes, meshes, materials, channels, samplers = [], [], [], [], []
for i, (name, color, start, movement) in enumerate([
    ("Grip_R", (1,.19,.03), (-.58,-.68,.25), (0,.32,0)),
    ("Grip_L", (.02,.62,1), (.58,-.68,.25), (0,.32,0)),
    ("CapeRoot", (.95,.79,.03), (0,0,-.20), (0,0,-.14)),
]):
    nodes.append(dict(name=name, mesh=i, translation=start))
    meshes.append(dict(primitives=[dict(attributes=dict(POSITION=pos),material=i)]))
    materials.append(dict(name=name, emissiveFactor=list(color),
                          pbrMetallicRoughness=dict(baseColorFactor=[*color,1], metallicFactor=0)))
    frames = [start]*5
    frames[i+1] = tuple(a+b for a,b in zip(start,movement))
    samplers.append(dict(input=times,output=floats(frames,"VEC3")))
    channels.append(dict(sampler=i,target=dict(node=i,path="translation")))
doc = dict(asset=dict(version="2.0"),scene=0,scenes=[dict(nodes=[0,1,2])],
           nodes=nodes,meshes=meshes,materials=materials,
           animations=[dict(name="Locate",channels=channels,samplers=samplers)],
           buffers=[dict(byteLength=len(blob))],bufferViews=views,accessors=attrs)
header = json.dumps(doc,separators=(",",":")).encode("ascii")
header += b" " * (-len(header)%4)
path = Path(__file__).parent / "assets" / "models" / "grip_rig.glb"
path.parent.mkdir(parents=True,exist_ok=True)
path.write_bytes(pack("<4sIII4s", b"glTF", 2, 28+len(header)+len(blob), len(header), b"JSON")
                 +header+pack("<I4s",len(blob),b"BIN\0")+blob)
