#version 330
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;
layout(location = 5) in uint MaterialId;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 BodyMat;        // 船身这类会动的方块；区块是单位阵
uniform vec3 ChunkOffset;
uniform vec4 Ids;            // 材质编号：矮草和花、树叶、水草、发光方块
uniform vec4 Tall;           // 庄稼、两格高的下半截、上半截
uniform vec3 CameraLocal;    // 相机坐标对 256 取余
uniform vec4 Wind;           // 时间（对 256 秒取余）、草摆幅、叶摆幅、风速
uniform vec2 WindDir;        // 实时水平风向单位矢量
uniform float Flat;           // 1 = 没有天空的维度，方块面的明暗表不一样
uniform vec2 Soft;            // 开了光线追踪：原版的墙角暗部减几成、追踪多远
out vec4 tint;
out vec2 texCoord0;
out vec3 normal;
out vec2 light;
out vec3 rel;
flat out float kind;
flat out float moving;

// 一阵阵风从西往东吹过去，附近的草一起弯。频率都是 2π/256 的整数倍，时间和坐标取余时接得上
const float STEP = 6.2831853 / 256.0;
float gusts(vec2 p, float t) {
    return 0.5 + 0.25 * sin((dot(p, vec2(9.0, 5.0)) - t * 61.0) * STEP) + 0.15 * sin((dot(p, vec2(5.0, -2.0)) - t * 23.0) * STEP)
            + 0.10 * sin((dot(p, vec2(17.0, 13.0)) - t * 107.0) * STEP);
}

// 离地 1 格高的地方弯多少；越高越弯，尖端跟着往下压一点
vec3 bend(vec2 p, float t, float height, float soft) {
    float g = gusts(p, t), k = height * height;
    float shake = sin((dot(p, vec2(57.0, 43.0)) + t * 151.0) * STEP) + 0.6 * sin((dot(p, vec2(-71.0, 39.0)) + t * 233.0) * STEP);
    vec2 fwd = WindDir, side = vec2(-WindDir.y, WindDir.x);
    vec2 d = (fwd * (0.02 + 0.13 * g * g * Wind.w) + side * 0.012 * shake * (0.4 + g)) * k * soft;
    d *= min(1.0, 0.42 * height / max(length(d), 1e-4));
    return vec3(d.x, -dot(d, d) * 0.5 / max(height, 0.5), d.y);
}

void main() {
    vec3 pos = Position + ChunkOffset;
    // 两个区段共用的边，各自加出来的结果会差最后一位，中间偶尔漏一个亮的像素。换成先加整数再减镜头，共用的角算出来一位不差
    vec3 origin = ChunkOffset + CameraLocal, whole = round(origin);
    if (BodyMat == mat4(1.0) && all(lessThan(abs(origin - whole), vec3(0.004)))) pos = (Position + whole) - CameraLocal;
    int id = int(MaterialId);
    bool crop = id > 0 && id == int(Tall.x), low = id > 0 && id == int(Tall.y), high = id > 0 && id == int(Tall.z);
    bool grass = id > 0 && id == int(Ids.x) || crop || low || high, leaves = id > 0 && id == int(Ids.y), weed = id > 0 && id == int(Ids.z);
    float t = Wind.x;
    if (Wind.y + Wind.z > 0.0 && (grass || leaves || weed)) {
        vec3 world = (BodyMat * vec4(pos, 1.0)).xyz + CameraLocal;
        // 竖着的面，0、3 号角在上面；平着的面整片跟着走
        int corner = gl_VertexID & 3;
        bool up = corner == 0 || corner == 3 || abs(Normal.y) > 0.5;
        if (grass) {
            float height = high ? (up ? 1.7 : 1.0) : up ? 1.0 : 0.0;
            if (height > 0.0) pos += bend(world.xz, t, height, crop ? 0.4 : 1.0) * Wind.y;
        } else if (leaves) {
            // 只看顶点在世界里的位置，共用的角一起动，不裂缝
            float g = gusts(world.xz, t), s = dot(world, vec3(41.0, 33.0, 47.0));
            pos += (vec3(WindDir.x, 0.0, WindDir.y) * (g - 0.5) * 0.05 + vec3(sin((s + t * 71.0) * STEP), sin((s * 1.0 + t * 53.0) * STEP) * 0.5, cos((s + t * 61.0) * STEP)) * 0.012 * (0.5 + g)) * Wind.w * Wind.z;
        } else {
            float s = dot(world, vec3(21.0, 33.0, 25.0));
            pos.xz += vec2(sin((s + t * 45.0) * STEP), cos((s + t * 37.0) * STEP)) * 0.06 * Wind.y;
        }
    }
    vec4 at = BodyMat * vec4(pos, 1.0);
    rel = at.xyz;
    gl_Position = ProjMat * ModelViewMat * at;
    // 顶点色里乘进了原版写死的方块面明暗，除掉，只留生物群系颜色和墙角暗部；十字形的植物本来就没乘
    vec3 a = abs(Normal);
    float face = grass || weed ? 1.0 : a.y > 0.5 ? (Flat > 0.5 ? 0.9 : Normal.y > 0.0 ? 1.0 : 0.5) : a.z > a.x ? 0.8 : 0.6;
    tint = vec4(min(Color.rgb / face, 1.0), Color.a);
    // 三个颜色一样就是没染色，剩下的全是墙角暗部；光线追踪自己会算暗角，别叠两遍
    float corner_ = tint.r;
    moving = BodyMat == mat4(1.0) ? 0.0 : 1.0;
    if (Soft.x > 0.0 && moving < 0.5 && max(abs(tint.g - corner_), abs(tint.b - corner_)) < 0.006)
        tint.rgb = vec3(pow(corner_, 1.0 - Soft.x * smoothstep(Soft.y, Soft.y * 0.55, length(rel))));
    texCoord0 = UV0;
    normal = mat3(BodyMat) * (grass ? vec3(0.0, 1.0, 0.0) : Normal);
    light = clamp(vec2(UV2) / 240.0, 0.0, 1.0);
    kind = grass || leaves || weed ? 0.5 : id > 0 && id == int(Ids.w) ? 1.0 : 0.0;
}
