"""Three-slider practice lock. Units are blocks, controls face +Z. No external assets."""
from pathlib import Path
from math import sin, cos, pi, hypot
from struct import pack
import json

OUT = Path(__file__).parent / "assets" / "models"
OUT.mkdir(parents=True, exist_ok=True)
palette = {
    "iron": (.045, .076, .103), "slate": (.115, .181, .222),
    "inset": (.009, .019, .027), "steel": (.43, .59, .63),
    "brass": (.85, .42, .105), "gold": (1, .67, .18),
    "aqua": (.025, .90, .85), "ivory": (.86, .92, .9)
}
groups = {}


def plate(color, x, y, z, w, h, depth, bevel=.004, angle=0):
    a, b, d = w/2, h/2, depth/2
    r = min(a*.8, b*.8, bevel)
    edge = [(-a+r, -b), (a-r, -b), (a, -b+r), (a, b-r),
            (a-r, b), (-a+r, b), (-a, b-r), (-a, -b+r)]
    c, s = cos(angle), sin(angle)
    pos, normal = groups.setdefault(color, ([], []))

    def tri(p, q, t, n):
        for i, j, k in (p, q, t):
            pos.append((x+c*i-s*j, y+s*i+c*j, z+k))
            normal.append((c*n[0]-s*n[1], s*n[0]+c*n[1], n[2]))

    for i, p in enumerate(edge):
        q = edge[(i+1) % len(edge)]
        tri((0, 0, d), (*p, d), (*q, d), (0, 0, 1))
        tri((0, 0, -d), (*q, -d), (*p, -d), (0, 0, -1))
        dx, dy = q[0]-p[0], q[1]-p[1]
        length = hypot(dx, dy)
        n = (dy/length, -dx/length, 0)
        tri((*p, -d), (*q, -d), (*q, d), n)
        tri((*p, -d), (*q, d), (*p, d), n)


def save(name):
    data = bytearray()
    views, access, materials, prim = [], [], [], []

    def store(rows):
        start = len(data)
        for row in rows:
            data.extend(pack("<3f", *row))
        views.append(dict(buffer=0, byteOffset=start, byteLength=len(data)-start))
        access.append(dict(bufferView=len(views)-1, componentType=5126, count=len(rows),
                           type="VEC3", min=list(map(min, zip(*rows))), max=list(map(max, zip(*rows)))))
        return len(access)-1

    for key, (positions, normals) in groups.items():
        rgb = palette[key]
        mat = dict(name=key, pbrMetallicRoughness=dict(baseColorFactor=[*rgb, 1],
                   roughnessFactor=.39, metallicFactor=.45 if key in ("brass", "steel") else .18))
        if key in ("aqua", "gold"):
            mat["emissiveFactor"] = [v*.6 for v in rgb]
        materials.append(mat)
        prim.append(dict(material=len(materials)-1, attributes=dict(POSITION=store(positions), NORMAL=store(normals))))
    doc = dict(asset=dict(version="2.0"), scene=0, scenes=[dict(nodes=[0])], nodes=[dict(name=name, mesh=0)],
               buffers=[dict(byteLength=len(data))], bufferViews=views, accessors=access,
               materials=materials, meshes=[dict(primitives=prim)])
    header = json.dumps(doc, separators=(",", ":")).encode()
    header += b" " * (-len(header) % 4)
    (OUT / (name+".glb")).write_bytes(pack("<4sIII4s", b"glTF", 2, 28+len(header)+len(data), len(header), b"JSON")
                                     + header + pack("<I4s", len(data), b"BIN\0") + data)
    groups.clear()


plate("iron", 0, 0, -.012, .88, .88, .125, .062)
plate("brass", 0, 0, .053, .844, .844, .012, .05)
plate("slate", 0, 0, .063, .819, .82, .012, .042)
plate("iron", 0, 0, .071, .76, .585, .008, .03)
for x in (-.36, .36):
    for y in (-.356, .356):
        plate("steel", x, y, .077, .043, .043, .016, .014)
        plate("iron", x, y, .086, .026, .006, .003, .001, .65)
for i, mark in enumerate((1, 3, 2)):
    x = (i-1)*.24
    plate("inset", x, 0, .077, .126, .513, .006, .021)
    plate("steel", x, 0, .082, .013, .449, .005)
    for j in range(5):
        for sign in (-1, 1):
            plate("gold" if j == mark else "steel", x+sign*.085, (j-2)*.1, .081,
                  .035 if j == mark else .021, .018 if j == mark else .008, .009)
    for j in range(i+1):
        plate("ivory", x+.024*(j-i*.5), -.344, .073, .010, .045, .008)
    plate("brass", x, .34, .074, .15, .019, .012)
save("lock_panel")
for selected in (False, True):
    plate("iron", 0, 0, -.005, .148, .085, .016, .014)
    plate("aqua" if selected else "brass", 0, 0, .009, .141, .073, .018, .011)
    for x in (-.027, 0, .027):
        plate("iron", x, 0, .02, .008, .042, .006)
    save("lock_active" if selected else "lock_knob")
for x in (-.237, .237):
    low = .20 if x < 0 else .428
    plate("steel", x, (low+.586)/2, 0, .081, .586-low, .083, .006)
    plate("brass", x, .537, 0, .089, .026, .09)
for i in range(12):
    angle = pi*(i+.5)/12
    plate("steel", .237*cos(angle), .58+.237*sin(angle), 0, .081, .082, .083, .004, angle)
save("lock_bolt")
