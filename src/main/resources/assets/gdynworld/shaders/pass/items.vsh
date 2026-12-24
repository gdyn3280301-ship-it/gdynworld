#version 150
// 一种物品的网格画很多份：每份一个 3×4 姿态（相对镜头）加光照。光照和雾照原版 rendertype_entity_* 的公式
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in vec4 Normal;
in vec2 Glow;    // 模型自带的光照（发光层），0～15
in vec4 Row0;
in vec4 Row1;
in vec4 Row2;
in float Light;  // 方块光 + 天空光 × 16
uniform mat4 ViewProj;
uniform vec3 Light0;
uniform vec3 Light1;
uniform sampler2D Lightmap;
uniform int FogShape;
out vec4 color;
out vec2 uv;
out float fogAt;

void main() {
    vec4 p = vec4(Position, 1.0);
    vec3 at = vec3(dot(Row0, p), dot(Row1, p), dot(Row2, p));
    // 法线用伴随矩阵：拉伸、镜像都对
    vec3 a = vec3(Row0.x, Row1.x, Row2.x), b = vec3(Row0.y, Row1.y, Row2.y), c = vec3(Row0.z, Row1.z, Row2.z);
    vec3 n = cross(b, c) * Normal.x + cross(c, a) * Normal.y + cross(a, b) * Normal.z;
    n = normalize(n) * (dot(cross(a, b), c) < 0.0 ? -1.0 : 1.0);
    float lit = min(1.0, (max(0.0, dot(Light0, n)) + max(0.0, dot(Light1, n))) * 0.6 + 0.4);
    color = vec4(Color.rgb * lit, Color.a) * texelFetch(Lightmap, ivec2(max(vec2(mod(Light, 16.0), floor(Light / 16.0)), Glow) + 0.5), 0);
    uv = UV0;
    fogAt = FogShape == 0 ? length(at) : max(length(at.xz), abs(at.y));
    gl_Position = ViewProj * vec4(at, 1.0);
}
