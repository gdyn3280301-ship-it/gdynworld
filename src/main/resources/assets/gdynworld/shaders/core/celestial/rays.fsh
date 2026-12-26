#version 330
// 体积光：沿视线走几步，看空气里哪几段晒得到太阳
#moj_import <gdynworld:celestial/shadow.glsl>
#moj_import <gdynworld:celestial/cloud.glsl>
uniform vec3 CameraPos;
uniform sampler2D DepthSampler;
uniform mat4 InvProjMat;
uniform mat4 InvViewMat;
uniform vec3 SunWay;
uniform vec2 TargetSize;
uniform float UnderWater;
uniform vec4 Effect;     // 强度、步数、最远
in float strength;
out vec4 fragColor;

float sunlit(vec3 rel) {
    vec4 clip = Cascade1Matrix * vec4(rel, 1.0);
    vec4 region = Cascade1Region;
    vec4 near = Cascade0Matrix * vec4(rel, 1.0);
    if (Cascade0Info.x > 0.5 && max(abs(near.x), abs(near.y)) < 0.96) { clip = near; region = Cascade0Region; }
    else if (Cascade1Info.x < 0.5 || max(abs(clip.x), abs(clip.y)) > 0.98) {
        if (Cascade2Info.x < 0.5) return 1.0;
        clip = Cascade2Matrix * vec4(rel, 1.0);
        region = Cascade2Region;
        if (max(abs(clip.x), abs(clip.y)) > 0.98) return 1.0;
    }
    return step(clip.z * 0.5 + 0.5, textureLod(Cascade0Depth, mix(region.xy, region.zw, clip.xy * 0.5 + 0.5), 0.0).r + 0.0008);
}

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec4 v = InvProjMat * vec4(vec3(uv, textureLod(DepthSampler, uv, 0.0).r) * 2.0 - 1.0, 1.0);
    vec3 rel = mat3(InvViewMat) * (v.xyz / v.w);
    float d = min(length(rel), UnderWater > 0.5 ? min(Effect.z, 48.0) : Effect.z);
    vec3 dir = normalize(rel);
    int steps = int(Effect.y);
    float sum = 0.0, at = cel_noise(gl_FragCoord.xy + 5.588238 * Turn);
    for (int i = 0; i < steps; i++) sum += sunlit(dir * d * (float(i) + at) / float(steps));
    if (UnderWater > 0.5) {
        // 水下斜射青绿阳光光柱（Rethinking Voxels 风格）
        float c = dot(dir, LightDir.xyz);
        float phase = 0.25 + 0.75 * pow(max(c * 0.5 + 0.5, 0.0), 3.0);
        float scatter = (1.0 - exp(-d * 0.065)) * exp(-max(0.0, -rel.y) * 0.025);
        vec3 beam = cel_direct(SunWay.y) * vec3(0.30, 0.86, 0.94) * 1.45;
        fragColor = vec4(beam * (sum / float(steps)) * phase * scatter * Effect.x, 1.0);
        return;
    }
    float g = 0.72, c = dot(dir, LightDir.xyz), phase = (1.0 - g * g) / pow(1.0 + g * g - 2.0 * g * c, 1.5) * 0.10 + 0.05;
    float air = 1.0 - exp(-d * 0.0085 * (1.0 + SkyInfo.x * 1.2));
    sum *= 0.4 + 0.6 * cel_cloud_shade(dir * d * 0.6, CameraPos.y);
    fragColor = vec4(cel_direct(SunWay.y) * sum / float(steps) * phase * air * Effect.x, 1.0);
}
