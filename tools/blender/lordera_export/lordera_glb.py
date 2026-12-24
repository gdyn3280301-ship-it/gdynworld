"""检查和加工给领主纪元用的 GLB。不需要 Blender，也能单独用：

    python tools/blender/lordera_export/lordera_glb.py 模型.glb [更多.glb]

限制和 GlbModel.java、CollisionGlb.java 里的一致，改了那边要一起改。
"""
import json
import struct
import sys

LIMITS = dict(size=16 << 20, joints=256, skins=32, images=8, image=2048, primitives=128, corners=240_000,
              nodes=1024, clips=128, keys=250_000, tracks=3072, events=256)
COLLISION = ("COL_BOX_", "COL_MESH_", "COL_CONVEX_", "BUILD_", "TRG_")


def read(data):
    if len(data) < 20 or data[:4] != b"glTF" or struct.unpack_from("<I", data, 4)[0] != 2:
        raise ValueError("不是 GLB 2.0 文件")
    doc, blob, at = None, b"", 12
    while at + 8 <= len(data):
        size, kind = struct.unpack_from("<II", data, at)
        body = data[at + 8:at + 8 + size]
        if kind == 0x4E4F534A:
            doc = json.loads(body)
        elif kind == 0x004E4942 and not blob:
            blob = body
        at += 8 + size
    if doc is None:
        raise ValueError("GLB 里没有 JSON")
    return doc, blob


def write(doc, blob):
    text = json.dumps(doc, ensure_ascii=False, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    blob += b"\0" * (-len(blob) % 4)
    out = struct.pack("<II", len(text), 0x4E4F534A) + text
    if blob:
        out += struct.pack("<II", len(blob), 0x004E4942) + blob
    return struct.pack("<4sII", b"glTF", 2, 12 + len(out)) + out


def add_events(doc, events):
    """events：{片段名: [(秒, 标记名), …]}，写进 animations[].extras.lorderaEvents。返回写进去的条数。"""
    n = 0
    for clip in doc.get("animations", []):
        marks = sorted(events.get(clip.get("name"), ()))
        if marks:
            extras = clip.get("extras") if isinstance(clip.get("extras"), dict) else {}
            extras["lorderaEvents"] = [{"name": name, "time": round(time, 5)} for time, name in marks]
            clip["extras"] = extras
            n += len(marks)
    return n


def _picture(raw):
    """PNG、JPEG 的宽高；别的格式返回 None。"""
    if raw[:8] == b"\x89PNG\r\n\x1a\n":
        return struct.unpack_from(">II", raw, 16)
    if raw[:2] == b"\xff\xd8":
        at = 2
        while at + 9 < len(raw):
            if raw[at] != 0xFF:
                return None
            kind, size = raw[at + 1], struct.unpack_from(">H", raw, at + 2)[0]
            if 0xC0 <= kind <= 0xCF and kind not in (0xC4, 0xC8, 0xCC):
                h, w = struct.unpack_from(">HH", raw, at + 5)
                return w, h
            at += 2 + size
    return None


def check(data):
    """返回 (错误, 提醒)。有错误的文件游戏里读不进来。"""
    bad, warn = [], []
    try:
        doc, blob = read(data)
    except (ValueError, struct.error) as e:
        return [str(e)], []
    L = LIMITS
    if len(data) > L["size"]:
        bad.append(f"文件 {len(data) / 1048576:.1f} MB，最多 {L['size'] >> 20} MB")
    if doc.get("extensionsRequired"):
        bad.append("用了必需的扩展 " + "、".join(doc["extensionsRequired"]) + "，导出时关掉压缩")

    def count(name, limit, what):
        n = len(doc.get(name, []))
        if n > limit:
            bad.append(f"{what} {n} 个，最多 {limit} 个")

    count("skins", L["skins"], "骨架")
    count("images", L["images"], "图片")
    count("nodes", L["nodes"], "节点")
    count("animations", L["clips"], "动画片段")
    acc = doc.get("accessors", [])
    views = doc.get("bufferViews", [])
    for i, image in enumerate(doc.get("images", [])):
        name = image.get("name", i)
        if "bufferView" not in image:
            bad.append(f"图片 {name} 没有嵌进文件")
            continue
        v = views[image["bufferView"]]
        start = v.get("byteOffset", 0)
        size = _picture(blob[start:start + v["byteLength"]])
        if size is None:
            bad.append(f"图片 {name} 不是 PNG 或 JPEG")
        elif max(size) > L["image"]:
            bad.append(f"图片 {name} 是 {size[0]}×{size[1]}，边长最多 {L['image']}")
    for i, skin in enumerate(doc.get("skins", [])):
        if len(skin.get("joints", [])) > L["joints"]:
            bad.append(f"骨架 {skin.get('name', i)} 有 {len(skin['joints'])} 根骨头，最多 {L['joints']} 根")
    if any("sparse" in a for a in acc):
        bad.append("用了稀疏存储（sparse），导出时关掉")

    names, drawn, corners = {}, 0, 0
    for node in doc.get("nodes", []):
        name = node.get("name", "")
        names[name] = names.get(name, 0) + 1
        if "mesh" not in node:
            if name.upper().startswith(COLLISION):
                bad.append(f"{name} 没有网格，要用网格物体，不能用空物体")
            continue
        prims = doc["meshes"][node["mesh"]].get("primitives", [])
        if name.upper().startswith(COLLISION):
            _collision(name.upper(), name, node, prims, acc, bad)
            continue
        for p in prims:
            drawn += 1
            at = p["attributes"]
            corners += acc[p["indices"]]["count"] if "indices" in p else acc[at["POSITION"]]["count"]
            if p.get("mode", 4) != 4:
                bad.append(f"{name} 里有线或点，只能是三角面")
            if "TEXCOORD_0" not in at and "material" in p:
                m = doc["materials"][p["material"]]
                if "baseColorTexture" in m.get("pbrMetallicRoughness", {}):
                    warn.append(f"{name} 用了贴图但没有 UV")
            if "skin" in node and ("JOINTS_0" not in at or "WEIGHTS_0" not in at):
                bad.append(f"{name} 有骨架修改器但没刷权重")
            if "JOINTS_0" in at and acc[at["JOINTS_0"]]["componentType"] == 5126:
                bad.append(f"{name} 的骨头编号存成了小数")
            if "JOINTS_1" in at:
                warn.append(f"{name} 有顶点受 4 根以上骨头影响，多的会被丢掉")
            if p.get("targets"):
                warn.append(f"{name} 的形态键不会动，要动就烘成 VAT")
    if drawn > L["primitives"]:
        bad.append(f"网格 × 材质一共 {drawn} 份，最多 {L['primitives']} 份")
    if corners > L["corners"]:
        bad.append(f"{corners // 3} 个三角形，最多 {L['corners'] // 3} 个")
    again = [n for n, c in names.items() if c > 1 and n]
    if again:
        warn.append("重名的节点脚本里取不到：" + "、".join(sorted(again)[:6]))
    for m in doc.get("materials", []):
        if m.get("alphaMode") == "BLEND":
            warn.append(f"材质 {m.get('name', '?')} 是半透明，整个模型会退回慢的画法；镂空用 Alpha Clip")

    keys = 0
    for clip in doc.get("animations", []):
        name = clip.get("name", "?")
        ends = [acc[s["input"]].get("max", [0])[0] for s in clip["samplers"]]
        length = max(ends, default=0)
        keys += sum(acc[s["input"]]["count"] for s in clip["samplers"])
        if len(clip["channels"]) > L["tracks"]:
            bad.append(f"动画 {name} 有 {len(clip['channels'])} 条轨道，最多 {L['tracks']} 条")
        marks = (clip.get("extras") or {}).get("lorderaEvents", []) if isinstance(clip.get("extras"), dict) else []
        if len(marks) > L["events"]:
            warn.append(f"动画 {name} 有 {len(marks)} 个标记，只读前 {L['events']} 个")
        for mark in marks:
            if not 0 <= mark["time"] <= length * 1.0001:
                warn.append(f"动画 {name} 的标记 {mark['name']} 在 {mark['time']:.2f} 秒，超出片段（{length:.2f} 秒），不会触发")
    if keys > L["keys"]:
        bad.append(f"动画关键帧一共 {keys} 个，最多 {L['keys']} 个，降低采样率")
    return bad, warn


def _collision(upper, name, node, prims, acc, bad):
    if "skin" in node:
        bad.append(f"{name} 是碰撞用的，不能绑骨架")
    if upper.startswith("BUILD_") and sum(acc[p["attributes"]["POSITION"]]["count"] for p in prims) != 4:
        bad.append(f"{name} 要是一个四个角的长方形平面")
    if upper.startswith("COL_CONVEX_") and sum(acc[p["attributes"]["POSITION"]]["count"] for p in prims) > 2048:
        bad.append(f"{name} 的点太多，凸包最多 64 个角")


def vat_rows(rest, frames, order):
    """顶点动画：rest 是静止时每个点的 (x, y, z)，frames 每帧一份，order 是三角形展开后的点号。返回 (行, 最大位移)。"""
    if not order or len(order) % 3 or len(order) > 2048:
        raise ValueError(f"展开后 {len(order)} 个点，要是 3 的倍数，最多 2048（图片边长上限）")
    if not 1 <= len(frames) <= 2048:
        raise ValueError(f"{len(frames)} 帧，最多 2048")
    extent = max((abs(f[i][k] - rest[i][k]) for f in frames for i in set(order) for k in range(3)), default=0) or 1.0
    return [bytes(max(1, min(255, round(128 + 127 * (f[i][k] - rest[i][k]) / extent))) for i in order for k in range(3))
            for f in frames], extent


def png(rows):
    import zlib

    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))

    head = struct.pack(">IIBBBBB", len(rows[0]) // 3, len(rows), 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", head) + chunk(b"IDAT", zlib.compress(b"".join(b"\0" + r for r in rows), 9)) + chunk(b"IEND", b"")


def main(paths):
    failed = False
    for path in paths:
        with open(path, "rb") as f:
            bad, warn = check(f.read())
        print(f"{'不能用' if bad else '可以用'}  {path}")
        for line in bad:
            print("  ✗", line)
        for line in warn:
            print("  !", line)
        failed |= bool(bad)
    return failed


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    sys.exit(main(sys.argv[1:]))
