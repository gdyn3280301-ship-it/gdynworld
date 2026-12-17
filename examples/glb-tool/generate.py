"""Generate two independent GLB 2.0 models using the Python standard library."""
from pathlib import Path
import json
import math
from struct import pack

out = Path(__file__).parent / "assets" / "models"
out.mkdir(parents=True, exist_ok=True)


def build(filename, orb):
    data = bytearray()
    views, accessors, meshes, nodes, materials = [], [], [], [], []

    def store(rows, kind):
        start = len(data)
        for row in rows:
            data.extend(pack("<"+"f"*len(row), *row))
        views.append(dict(buffer=0, byteOffset=start, byteLength=len(data)-start))
        columns = list(zip(*rows))
        accessors.append(dict(bufferView=len(views)-1, type=kind, count=len(rows),
                              min=list(map(min, columns)), max=list(map(max, columns)), componentType=5126))
        return len(accessors)-1

    palette = [("Basalt", (.025,.045,.085)), ("Ceramic", (.8,.86,.96)),
               ("Amber", (1,.29,.035)), ("Ion", (.02,.86,1))]
    for i,(name,color) in enumerate(palette):
        mat = dict(name=name, pbrMetallicRoughness=dict(baseColorFactor=[*color,1],
                   metallicFactor=.38,roughnessFactor=.42))
        if i == 3:
            mat["emissiveFactor"] = list(color)
        materials.append(mat)

    # Reuse one cube vertex stream, with a mesh per material.
    xyz = []
    for axis in range(3):
        for side in (-1, 1):
            for u,v in ((-1,-1),(1,-1),(1,1),(-1,-1),(1,1),(-1,1)):
                p = [0]*3
                p[axis],p[(axis+1)%3],p[(axis+2)%3] = side/2, u/2, side*v/2
                xyz.append(p)
    box = store(xyz,"VEC3")
    for i in range(4):
        meshes.append(dict(primitives=[dict(attributes=dict(POSITION=box),material=i)]))

    nodes.append(dict(name="Orb" if orb else "Grip",children=[]))
    def part(name, color, pos, size, angle=0):
        nodes[0]["children"].append(len(nodes))
        nodes.append(dict(name=name,mesh=color,translation=pos,scale=size,
                          rotation=[0,0,math.sin(angle/2),math.cos(angle/2)]))

    if orb:
        points = []
        for j in range(8):
            def point(row,k):
                a,b = math.pi*(row/8-.5), math.pi*k/8
                return (.088*math.cos(a)*math.cos(b),.088*math.sin(a),.088*math.cos(a)*math.sin(b))
            for i in range(16):
                a,b,c,d=point(j,i),point(j+1,i),point(j+1,i+1),point(j,i+1)
                if j>0: points.extend([a,c,d])
                if j<7: points.extend([a,b,c])
        meshes.append(dict(primitives=[dict(attributes=dict(POSITION=store(points,"VEC3")),material=3)]))
        part("Core",4,[0,0,0],[1,1,1])
        for i in range(12):
            a=math.pi*i/6
            part("Fin_"+str(i),2 if i%3==0 else 0,[-.114*math.sin(a),.114*math.cos(a),0],[.053,.025,.05],a)
        target=0
        positions=[(0,0,0),(0,.055,0),(0,0,0)]
    else:
        part("Handle",0,[0,-.03,0],[.075,.225,.09])
        part("GripBand",2,[0,-.13,0],[.084,.035,.1])
        part("Frame",0,[0,.11,-.12],[.127,.112,.43])
        part("Shroud",1,[0,.13,-.07],[.144,.101,.254])
        part("Sight",2,[0,.191,-.05],[.028,.023,.1])
        for i in (-1,1):
            part("Strip"+str(i),3,[.073*i,.135,-.07],[.006,.018,.17])
        part("Collar",2,[0,.11,-.31],[.14,.134,.065])
        part("Emitter",0,[0,.11,-.398],[.095,.095,.138])
        part("Lens",3,[0,.11,-.466],[.068,.068,.008])
        nodes[0]["children"].append(len(nodes))
        nodes.append(dict(name="Muzzle",translation=[0,.11,-.47]))
        target=len(nodes)
        part("Scanner",3,[0,.11,-.368],[.104,.104,.013])
        positions=[(0,.11,-.368),(0,.11,-.434),(0,.11,-.368)]
    times=store([(0,),(1,),(2,)],"SCALAR")
    values=store(positions,"VEC3")
    clip=dict(name="Idle",samplers=[dict(input=times,output=values)],
              channels=[dict(sampler=0,target=dict(node=target,path="translation"))])
    doc=dict(asset=dict(version="2.0"),scene=0,scenes=[dict(nodes=[0])],nodes=nodes,
             meshes=meshes,materials=materials,animations=[clip],accessors=accessors,
             bufferViews=views,buffers=[dict(byteLength=len(data))])
    header=json.dumps(doc,separators=(",",":")).encode("ascii")
    header += b" "*(-len(header)%4)
    (out/filename).write_bytes(pack("<4sIII4s",b"glTF",2,28+len(header)+len(data),len(header),b"JSON")
        +header+pack("<I4s",len(data),b"BIN\0")+data)


build("tech_tool.glb",False)
build("survey_orb.glb",True)
