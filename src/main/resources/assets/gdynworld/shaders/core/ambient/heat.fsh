#version 150
#moj_import <gdynworld:effect_depth.glsl>

// 沙漠热浪：远处贴着地面的画面上下抖。Params.x 多强。
uniform sampler2D SceneSampler;
uniform vec4 Params;
uniform float Time;
uniform mat4 InvViewMat;
out vec4 fragColor;

float away(vec2 pixel) {
    float z = texelFetch(DepthSampler, ivec2(pixel), 0).r;
    return z >= 1.0 ? 400.0 : -viewPosition(pixel, z).z;
}

void main() {
    vec2 size = vec2(textureSize(SceneSampler, 0)), px = gl_FragCoord.xy, uv = px / size;
    float d = away(px);
    float k = Params.x * smoothstep(14.0, 70.0, d);
    vec3 here = texelFetch(SceneSampler, ivec2(px), 0).rgb;
    if (k < 0.01) { fragColor = vec4(here, 1.0); return; }
    // 只抖地平线附近，天上的云不抖
    vec3 look = normalize(mat3(InvViewMat) * viewPosition(px, 0.5));
    k *= smoothstep(0.1, 0.03, look.y);
    float t = Time;
    float w = sin(uv.y * 210.0 - t * 5.2 + sin(uv.x * 34.0 + t * 0.9) * 2.0) + 0.6 * sin(uv.y * 390.0 - t * 8.1 + uv.x * 55.0);
    vec2 to = px + vec2(w * 0.0011, sin(uv.y * 150.0 - t * 4.0 + uv.x * 21.0) * 0.0009) * size.y * k;
    to = clamp(to, vec2(0.5), size - 0.5);
    if (away(to) < d * 0.5) to = px;   // 别把近处的东西抖出去
    fragColor = vec4(texture(SceneSampler, to / size).rgb, 1.0);
}
