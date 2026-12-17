"""Build the right-side auxiliary arm. GLB local -Y runs along each link."""
import json
from math import cos, sin, pi
from pathlib import Path
from struct import pack

buf = bytearray()
views, accessors, meshes = [], [], []
mats = [dict(name=name, pbrMetallicRoughness=dict(baseColorFactor=[*rgb, 1],
        metallicFactor=metal, roughnessFactor=.36)) for name,rgb,metal in [
    ("Enamel", [.7,.76,.8], .3), ("Steel", [.055,.087,.14], .72),
    ("Copper", [.84,.24,.04], .77), ("Pilot", [.01,.4,.6], 0)]]
mats[3]["emissiveFactor"] = [.03,.85,1]


def piece(mat, *rings, x=0, z=0):
    # Counterclockwise looking down local Y. Width and depth are radial.
    sections = [[(x+w*cos(i*pi/4+pi/8),-y,z+h*sin(i*pi/4+pi/8))
                 for i in range(8)] for y,w,h in rings]
    for a,b in zip(sections,sections[1:]):
        for i in range(8):
            group[mat].extend([a[i-1],a[i],b[i],a[i-1],b[i],b[i-1]])
    a,b=sections[0],sections[-1]
    for i in range(1,7):
        group[mat].extend([a[0],a[i+1],a[i],b[0],b[i],b[i+1]])


def finish():
    prims=[]
    for mat,vertices in enumerate(group):
        if not vertices: continue
        start=len(buf)
        for v in vertices: buf.extend(pack("<fff",*v))
        views.append(dict(buffer=0,byteOffset=start,byteLength=len(buf)-start))
        axes=list(zip(*vertices))
        accessors.append(dict(bufferView=len(views)-1,componentType=5126,
            type="VEC3",count=len(vertices),min=list(map(min,axes)),max=list(map(max,axes))))
        prims.append(dict(attributes={"POSITION":len(accessors)-1},material=mat))
    meshes.append(dict(primitives=prims))


for length, radius in [(.36,.105),(.33,.084)]:
    group=[[] for _ in mats]
    piece(1,(-.065,.045,.045),(0,.09,.09),(.08,.055,.055),(length,.06,.06))
    piece(0,(.055,radius*.8,.08),(.085,radius,.105),(length-.1,radius*.84,.085),
          (length-.075,radius*.7,.055))
    piece(2,(.025,.092,.092),(.055,.092,.092))
    piece(2,(length-.072,.073,.073),(length-.049,.073,.073))
    piece(3,(.096,.013,.03),(length-.104,.013,.03),x=-radius*.88)
    finish()
group=[[] for _ in mats]
piece(1,(-.044,.05,.05),(.03,.08,.08),(.136,.074,.063),(.19,.05,.05))
piece(2,(.032,.087,.08),(.054,.087,.08))
piece(0,(.07,.079,.067),(.119,.079,.067))
piece(3,(.15,.061,.061),(.164,.061,.061))
piece(2,(.184,.056,.056),(.205,.056,.056))
piece(3,(.205,.037,.037),(.207,.037,.037))
finish()
q=2**-.5
nodes=[dict(name="upper_r",mesh=0,children=[1]),
       dict(name="fore_r",mesh=1,translation=[0,-.36,0],children=[2]),
       dict(name="hand_r",mesh=2,translation=[0,-.33,0],children=[3]),
       dict(name="muzzle_r",translation=[0,-.21,0],rotation=[-q,0,0,q])]
doc=dict(asset=dict(version="2.0"),scene=0,scenes=[dict(nodes=[0])],nodes=nodes,
         meshes=meshes,materials=mats,accessors=accessors,bufferViews=views,
         buffers=[dict(byteLength=len(buf))])
h=json.dumps(doc,separators=(",",":")).encode()
h+=b" "*(-len(h)%4)
dst=Path(__file__).parent/"assets/models/aux_arm.glb"
dst.write_bytes(pack("<4sIII4s", b"glTF",2,28+len(h)+len(buf),len(h),b"JSON")
                +h+pack("<I4s",len(buf),b"BIN\0")+buf)
