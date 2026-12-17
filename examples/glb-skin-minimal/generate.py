"""Build a two-bone GLB without a DCC tool or third-party packages."""
import json
from pathlib import Path
from struct import pack

binary = bytearray()
views, accessors = [], []


def append(rows, shape, fmt="f", **metadata):
    binary.extend(bytes(-len(binary) % 4))
    data = b"".join(pack("<" + fmt * len(row), *row) for row in rows)
    views.append(dict(buffer=0, byteOffset=len(binary), byteLength=len(data)))
    binary.extend(data)
    component = {"f": 5126, "B": 5121, "H": 5123}[fmt]
    accessors.append(dict(bufferView=len(views)-1, componentType=component,
                          count=len(rows), type=shape, **metadata))
    return len(accessors)-1


positions = [(x, y / 4, 0) for y in range(5) for x in (-0.125, 0.125)]
triangles = [(i+j,) for i in range(0, 8, 2) for j in (0, 1, 2, 1, 3, 2)]
attributes = dict(
    POSITION=append(positions, "VEC3", min=[-0.125, 0, 0], max=[0.125, 1, 0]),
    NORMAL=append([(0, 0, 1)] * 10, "VEC3"),
    JOINTS_0=append([(0, 1, 0, 0)] * 10, "VEC4", "B"),
    WEIGHTS_0=append([(1-w, w, 0, 0) for w in (0, 0.125, 0.5, 0.875, 1)
                      for _ in range(2)], "VEC4"))
primitive = dict(attributes=attributes, indices=append(triangles, "SCALAR", "H"), material=0)
# Column-major inverse bind transforms. The joint pivot is at y = 0.5.
inverse = append([(1,0,0,0, 0,1,0,0, 0,0,1,0, 0,y,0,1) for y in (0, -0.5)], "MAT4")
times = append([(0,), (1,), (2,)], "SCALAR", min=[0], max=[2])
turn = append([(0,0,0,1), (0,0,0.5,0.8660254), (0,0,0,1)], "VEC4")
document = dict(
    asset=dict(version="2.0"), scene=0, scenes=[dict(nodes=[0, 1])],
    nodes=[dict(name="Ribbon", mesh=0, skin=0), dict(name="Root", children=[2]),
           dict(name="Hinge", translation=[0, 0.5, 0])],
    skins=[dict(joints=[1, 2], skeleton=1, inverseBindMatrices=inverse)],
    meshes=[dict(primitives=[primitive])],
    materials=[dict(name="Teal", doubleSided=True, pbrMetallicRoughness=dict(
        baseColorFactor=[0.08, 0.74, 0.58, 1], metallicFactor=0, roughnessFactor=0.65))],
    animations=[dict(name="Bend", samplers=[dict(input=times, output=turn)],
                     channels=[dict(sampler=0, target=dict(node=2, path="rotation"))])],
    buffers=[dict(byteLength=len(binary))], bufferViews=views, accessors=accessors)
header = json.dumps(document, separators=(",", ":")).encode("ascii")
header += b" " * (-len(header) % 4)
binary.extend(bytes(-len(binary) % 4))
out = Path(__file__).parent / "assets" / "models" / "two_bones.glb"
out.parent.mkdir(exist_ok=True, parents=True)
out.write_bytes(pack("<4sIII4s", b"glTF", 2, 28+len(header)+len(binary), len(header), b"JSON")
                + header + pack("<I4s", len(binary), b"BIN\0") + binary)
