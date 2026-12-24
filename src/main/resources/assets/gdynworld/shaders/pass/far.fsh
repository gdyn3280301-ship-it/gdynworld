#version 150
in vec4 color;
in vec3 rel;
flat in vec3 normal;
in vec3 plain;
flat in vec3 light;
uniform bool Unlit;          // 光影开着：只交底色、法线、光照等级
uniform sampler2D Covered;   // 每个区块一格：r 原版已经画出来多少（1 = 全交给原版），g 从上往下建到第几段（加了 128）
uniform ivec2 CamChunk;
uniform ivec3 CamBlock;
uniform vec3 CamFrac;
uniform float Fade;          // 正：淡入到多少；负：正在让位给别的级
uniform vec4 FogColor;
uniform vec2 FogRange;
out vec4 result;
out vec4 surface;
out vec4 lighting;

float hash(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.zyx + 31.32);
    return fract((p.x + p.y) * p.z);
}

void main() {
    float dither = fract(52.9829189 * fract(dot(floor(gl_FragCoord.xy), vec2(0.06711056, 0.00583715))));
    if (Fade >= 0.0 ? dither >= Fade : dither < -Fade) discard;
    vec3 inside = rel - normal * 0.05;
    ivec2 chunk = ivec2(floor((inside.xz + vec2(CamBlock.xz & 15) + CamFrac.xz) / 16.0));
    int wide = textureSize(Covered, 0).x / 2;
    if (all(lessThan(abs(chunk), ivec2(wide)))) {
        vec2 mine = texelFetch(Covered, (chunk + CamChunk) & (wide * 2 - 1), 0).rg;
        if (dither < mine.r && (inside.y + float(CamBlock.y) + CamFrac.y) / 16.0 >= floor(mine.g * 255.0 + 0.5) - 128.0) discard;
    }
    float far = length(rel);
    // 近一点的地方给每格一点深浅，和有贴图的地形接得上；远了自然消失，不会闪
    vec3 cell = floor(inside + vec3(CamBlock & 1023) + CamFrac);
    float grain = (hash(cell) - 0.5) * 0.14 * clamp(1.0 - fwidth(rel.x + rel.y + rel.z) * 1.2, 0.0, 1.0);
    surface = vec4(normal, far);
    lighting = vec4(light, 1.0);
    if (Unlit) {
        result = vec4(plain * (1.0 + grain), 1.0);
        return;
    }
    float fog = smoothstep(FogRange.x, FogRange.y, max(length(rel.xz), abs(rel.y)));
    result = vec4(mix(color.rgb * (1.0 + grain), FogColor.rgb, fog * FogColor.a), 1);
}
