// 三级阴影图拼在一张图集里，按泊松盘取样，每个像素转一个角度。
#ifndef CELESTIAL_SHADOW
#define CELESTIAL_SHADOW
#moj_import <gdynworld:celestial/common.glsl>

uniform mat4 Cascade0Matrix;
uniform mat4 Cascade1Matrix;
uniform mat4 Cascade2Matrix;
uniform vec4 Cascade0Region;
uniform vec4 Cascade1Region;
uniform vec4 Cascade2Region;
uniform vec4 Cascade0Info;
uniform vec4 Cascade1Info;
uniform vec4 Cascade2Info;
uniform sampler2D Cascade0Depth;
// 每级半边长（格），w 是取样次数（0 关）
uniform vec4 CascadeSize;
// 第几帧：开了抗锯齿，噪点每帧换一套，攒起来就平了；没开恒为 0
uniform float Turn;

const vec2 CEL_DISK[12] = vec2[12](vec2(-0.326, -0.406), vec2(-0.840, -0.074), vec2(-0.696, 0.457), vec2(-0.203, 0.621), vec2(0.962, -0.195), vec2(0.473, -0.480),
        vec2(0.519, 0.767), vec2(0.185, -0.893), vec2(0.507, 0.064), vec2(0.896, 0.412), vec2(-0.322, -0.933), vec2(-0.792, -0.598));

float cel_cascade(vec3 rel, vec3 n, mat4 matrix, vec4 region, vec4 info, float extent, vec2 spin, out float edge) {
    edge = 0.0;
    if (info.x < 0.5) return 1.0;
    float texel = extent * 2.0 / info.y;
    vec4 clip = matrix * vec4(rel + n * texel * 1.6 + LightDir.xyz * texel * 0.6, 1.0);
    vec3 p = clip.xyz / clip.w;
    vec2 from = 1.0 - abs(p.xy);
    edge = clamp(min(from.x, from.y) * 12.0, 0.0, 1.0);
    if (edge <= 0.0 || abs(p.z) >= 1.0) { edge = 0.0; return 1.0; }
    vec2 uv = mix(region.xy, region.zw, p.xy * 0.5 + 0.5), size = region.zw - region.xy, inset = size / info.y * 1.5;
    float depth = p.z * 0.5 + 0.5, lit = 0.0;
    int taps = int(CascadeSize.w);
    float wide = max(1.2, 0.055 / texel);
    if (Turn >= 0.0 && taps >= 5 && texel < 0.12) {   // 离挡光的东西越远影子越虚：先看几眼挡在前面的有多近
        float deep = 1.0 / max(length(vec3(matrix[0][2], matrix[1][2], matrix[2][2])), 1e-6), sum = 0.0, n = 0.0;
        for (int i = 0; i < 5; i++) {
            vec2 o = vec2(CEL_DISK[i * 2].x * spin.x - CEL_DISK[i * 2].y * spin.y, CEL_DISK[i * 2].x * spin.y + CEL_DISK[i * 2].y * spin.x) * size / info.y * min(0.5 / texel, 9.0);
            float z = textureLod(Cascade0Depth, clamp(uv + o, region.xy + inset, region.zw - inset), 0.0).r;
            if (z < depth) { sum += z; n++; }
        }
        if (n < 0.5) return 1.0;
        wide = clamp((depth - sum / n) * 2.0 * deep * 0.035 / texel, wide, 9.0);
    }
    vec2 blur = size / info.y * wide;
    for (int i = 0; i < taps; i++) {
        vec2 o = vec2(CEL_DISK[i].x * spin.x - CEL_DISK[i].y * spin.y, CEL_DISK[i].x * spin.y + CEL_DISK[i].y * spin.x) * blur;
        lit += step(depth, textureLod(Cascade0Depth, clamp(uv + o, region.xy + inset, region.zw - inset), 0.0).r);
    }
    return lit / float(taps);
}

// 太阳（月亮）照得到多少；超出阴影图的地方按天光等级估
float cel_shadow(vec3 rel, vec3 n, float sky, vec2 pixel) {
    float guess = smoothstep(0.80, 0.98, sky);
    if (sky < 0.02 && SkyInfo.w < 1.5) return 0.0;
    if (CascadeSize.w < 0.5 || LightDir.w <= 0.0) return guess;
    float turn = cel_noise(pixel + 5.588238 * Turn) * 6.2831853, e;
    vec2 spin = vec2(cos(turn), sin(turn));
    float lit = cel_cascade(rel, n, Cascade0Matrix, Cascade0Region, Cascade0Info, CascadeSize.x, spin, e);
    if (e >= 1.0) return lit;
    float e1, next = cel_cascade(rel, n, Cascade1Matrix, Cascade1Region, Cascade1Info, CascadeSize.y, spin, e1);
    if (e1 < 1.0) {
        float e2, last = cel_cascade(rel, n, Cascade2Matrix, Cascade2Region, Cascade2Info, CascadeSize.z, spin, e2);
        next = mix(mix(guess, last, e2), next, e1);
    }
    return mix(next, lit, e);
}

#endif
