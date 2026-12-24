"""铁皮油桶：竖着，中心在原点，半径 0.4，高 1.2。网格要密，撞凹才看得出来。用法：python generate_barrel.py 输出.glb"""
import json, math, struct, sys

N, R, H = 40, 0.4, 0.6
pos, nor, idx = [], [], []


def ring(points):
    """一条轮廓 (半径, 高, 法线外, 法线上) 绕一圈。"""
    base = len(pos)
    for r, y, a, b in points:
        for i in range(N):
            t = 2 * math.pi * i / N
            pos.append((r * math.cos(t), y, r * math.sin(t)))
            nor.append((a * math.cos(t), b, a * math.sin(t)))
    for k in range(len(points) - 1):
        for i in range(N):
            a, b = base + k * N + i, base + k * N + (i + 1) % N
            idx.extend((a, a + N, b, b, a + N, b + N))


side, M = [], 36
bulge = lambda y: R - 0.02 + sum(0.02 * math.exp(-((y - c) / 0.03) ** 2) for c in (-0.2, 0.2))
for k in range(M + 1):
    y = -H + 2 * H * k / M
    d = (bulge(y + 1e-3) - bulge(y - 1e-3)) / 2e-3
    s = 1 / math.hypot(1, d)
    side.append((bulge(y), y, s, -d * s))
ring(side)
for up in (1, -1):
    rim, lid = R - 0.02, H - 0.04
    # 卷边：外沿 → 往里翻 → 下到盖子 → 往中心一圈圈收
    parts = [[(rim, H * up, 0, up), (rim - 0.025, H * up, 0, up)], [(rim - 0.025, H * up, -1, 0), (rim - 0.025, lid * up, -1, 0)],
             [((rim - 0.025) * (1 - j / 8) + 1e-4, lid * up, 0, up) for j in range(9)]]
    for p in parts:
        ring(p if up == 1 else p[::-1])
P = b''.join(struct.pack('<3f', *p) for p in pos)
Q = b''.join(struct.pack('<3f', *p) for p in nor)
I = b''.join(struct.pack('<H', i) for i in idx)
data = P + Q + I
data += b'\0' * (-len(data) % 4)
g = {'asset': {'version': '2.0'}, 'scene': 0, 'scenes': [{'nodes': [0]}], 'nodes': [{'mesh': 0, 'name': 'barrel'}],
     'meshes': [{'primitives': [{'attributes': {'POSITION': 0, 'NORMAL': 1}, 'indices': 2, 'material': 0}]}],
     'materials': [{'name': 'Paint', 'pbrMetallicRoughness': {'baseColorFactor': [0.62, 0.09, 0.06, 1], 'metallicFactor': 0.35, 'roughnessFactor': 0.45}}],
     'buffers': [{'byteLength': len(data)}],
     'bufferViews': [{'buffer': 0, 'byteOffset': 0, 'byteLength': len(P)}, {'buffer': 0, 'byteOffset': len(P), 'byteLength': len(Q)},
                     {'buffer': 0, 'byteOffset': len(P) + len(Q), 'byteLength': len(I)}],
     'accessors': [{'bufferView': 0, 'componentType': 5126, 'count': len(pos), 'type': 'VEC3', 'min': [min(p[k] for p in pos) for k in range(3)], 'max': [max(p[k] for p in pos) for k in range(3)]},
                   {'bufferView': 1, 'componentType': 5126, 'count': len(nor), 'type': 'VEC3'}, {'bufferView': 2, 'componentType': 5123, 'count': len(idx), 'type': 'SCALAR'}]}
j = json.dumps(g, separators=(',', ':')).encode()
j += b' ' * (-len(j) % 4)
open(sys.argv[1], 'wb').write(struct.pack('<4sII', b'glTF', 2, 28 + len(j) + len(data)) + struct.pack('<I4s', len(j), b'JSON') + j + struct.pack('<I4s', len(data), b'BIN\0') + data)
print(len(pos), 'verts', len(idx) // 3, 'tris')
