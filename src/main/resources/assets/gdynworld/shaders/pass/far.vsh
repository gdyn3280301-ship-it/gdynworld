#version 150
// 远景：一个角 12 字节，坐标是世界坐标的低 16 位，减掉镜头所在的整格再还原正负，离原点多远都准
in ivec2 Column;   // x z 低 16 位
in ivec2 Height;   // y；朝向 3 位、角 2 位、水 1 位、块光 4 位、天光 4 位（高 8 位）
in vec4 Tint;
uniform mat4 ViewProj;
uniform ivec3 CamBlock;
uniform vec3 CamFrac;

uniform float Shade[6];
uniform sampler2D Lightmap;
out vec4 color;
out vec3 rel;
flat out vec3 normal;
out vec3 plain;        // 没受光的颜色
flat out vec3 light;    // 方块光、天光、是不是水（光影开着时交给它算）

const vec3 NORMALS[6] = vec3[6](vec3(0, -1, 0), vec3(0, 1, 0), vec3(0, 0, -1), vec3(0, 0, 1), vec3(-1, 0, 0), vec3(1, 0, 0));

void main() {
    int bits = Height.y & 0xFFFF, dir = bits & 7, corner = bits >> 3 & 3, level = bits >> 8;
    ivec2 d = ((Column & 0xFFFF) - CamBlock.xz) & 0xFFFF;
    d = (d ^ 0x8000) - 0x8000;
    rel = vec3(d.x, Height.x - CamBlock.y, d.y) - CamFrac;
    rel.y -= (bits & 32) != 0 ? 0.13 : 0.02;   // 水面本来就低一点；其余让原版地形盖得住
    // 往外撑一丝，拼大块留下的针眼看不见
    vec2 o = (vec2(corner & 1, corner >> 1) * 2.0 - 1.0) * length(rel) * 0.0004;
    if (dir >= 2) o.y = -abs(o.y);   // 墙的上沿不许冒出地面，不然平地上一条条泥土色；那道缝由顶面往外撑的部分盖住
    rel += dir < 2 ? vec3(o.x, 0, o.y) : dir < 4 ? vec3(o.x, o.y, 0) : vec3(0, o.y, o.x);
    normal = NORMALS[dir];
    color = vec4(Tint.rgb * Shade[dir] * textureLod(Lightmap, (vec2(level & 15, level >> 4) + 0.5) / 16.0, 0.0).rgb, 1);
    plain = Tint.rgb;
    light = vec3(vec2(level & 15, level >> 4) / 15.0, (bits & 32) != 0 ? 0.75 : 0.0);
    gl_Position = ViewProj * vec4(rel, 1);
}
