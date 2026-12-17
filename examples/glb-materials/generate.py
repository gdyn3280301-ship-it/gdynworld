from pathlib import Path
import json, math, struct, zlib

ROOT = Path(__file__).resolve().parent
ASSETS = ROOT / "assets"
SIZE = 64


def mesh(src):
    raw = src.read_bytes()
    n, = struct.unpack_from("<I", raw, 12)
    doc = json.loads(raw[20:20+n])
    buf = bytearray(raw[28+n:28+n+doc["buffers"][0]["byteLength"]])
    assert any(a["name"] == "Soar" for a in doc["animations"])
    seen = set()
    for m in doc["meshes"]:
        for p in m["primitives"]:
            material = doc["materials"][p["material"]]
            name = material["name"]
            if name not in ("Crystal", "Aurora", "LightStrip"):
                continue
            seen.add(name)
            # Neutral multipliers let the external maps set all five channels.
            material["pbrMetallicRoughness"].update(baseColorFactor=[1,1,1,1],
                metallicFactor=1, roughnessFactor=1)
            material["emissiveFactor"] = [1,1,1]
            attrs = p["attributes"]
            a = doc["accessors"][attrs["POSITION"]]
            assert a["type"] == "VEC3" and a["componentType"] == 5126
            view = doc["bufferViews"][a["bufferView"]]
            offset = view.get("byteOffset",0) + a.get("byteOffset",0)
            points = [struct.unpack_from("<fff", buf, offset+i*view.get("byteStride",12))
                      for i in range(a["count"])]
            # Use the same rest-space projection for all three LODs.
            uv = [(0.5+x*.21+z*.035, .53-y*.41+z*.09) for x,y,z in points]
            assert all(0 <= c <= 1 for xy in uv for c in xy)
            buf.extend(bytes(-len(buf)%4))
            attrs["TEXCOORD_0"] = len(doc["accessors"])
            doc["accessors"].append(dict(type="VEC2", componentType=5126, count=len(uv),
                                          bufferView=len(doc["bufferViews"])))
            doc["bufferViews"].append(dict(buffer=0, byteOffset=len(buf), byteLength=8*len(uv)))
            for xy in uv:
                buf.extend(struct.pack("<ff", *xy))
    assert seen == {"Crystal", "Aurora", "LightStrip"}
    doc["buffers"][0]["byteLength"] = len(buf)
    text = json.dumps(doc, separators=(",",":")).encode()
    text += b" " * (-len(text)%4)
    head = struct.pack("<4s4I",b"glTF",2,28+len(text)+len(buf),len(text),0x4e4f534a)
    dst = ASSETS / "models" / src.name.replace("aurora_wings","aurora_painted")
    dst.write_bytes(head + text + struct.pack("<II",len(buf),0x004e4942) + buf)


def chunk(key, data):
    return struct.pack(">I",len(data))+key+data+struct.pack(">I",zlib.crc32(key+data))


def maps():
    rows = {k:bytearray() for k in ("crystal","crystal_orm","crystal_normal","crystal_glow")}
    for y in range(SIZE):
        for row in rows.values():
            row.append(0)
        for x in range(SIZE):
            u, v = (x+.5)/SIZE, (y+.5)/SIZE
            wave = math.tau*(4*abs(u-.5)+3*v)
            t = .5+.5*math.cos(wave)
            edge = t**10
            ridge = math.sin(wave)
            dx, dy = math.copysign(.27,u-.5)*ridge, .18*ridge
            dz = math.sqrt(1-dx*dx-dy*dy)
            colors = {
                "crystal": (32+110*t, 48+142*(1-t), 170+74*t),
                "crystal_normal": tuple(127.5*(1+k) for k in (dx,dy,dz)),
                "crystal_orm": (156+99*t, 162-95*t, 202-126*t),
                "crystal_glow": (34*edge, 205*edge, 255*edge),
            }
            for name, rgb in colors.items():
                rows[name].extend(bytes(round(c) for c in rgb))
    header=chunk(b"IHDR",struct.pack(">IIBBBBB",SIZE,SIZE,8,2,0,0,0))
    for name, pixels in rows.items():
        img=b"\x89PNG\r\n\x1a\n"+header+chunk(b"IDAT",zlib.compress(pixels,9))+chunk(b"IEND",b"")
        (ASSETS / "maps" / (name+".png")).write_bytes(img)


if __name__=="__main__":
    for folder in ("models","maps"):
        (ASSETS / folder).mkdir(parents=True,exist_ok=True)
    for suffix in ("","_lod1","_lod2"):
        mesh(ROOT.parent / "aurora-wings" / "assets" / "models" / ("aurora_wings"+suffix+".glb"))
    maps()
