#version 330
// 体积云（半分辨率）：沿视线在云层里走十几步，每步再往太阳看几眼
#moj_import <gdynworld:celestial/sky.glsl>
#moj_import <gdynworld:celestial/cloud.glsl>
uniform sampler2D DepthSampler;
uniform mat4 InvProjMat;
uniform mat4 InvViewMat;
uniform vec3 CameraPos;
uniform vec2 TargetSize;
uniform float Turn;
uniform vec4 Effect;     // 步数
in float strength;
out vec4 fragColor;      // 颜色（已乘遮住多少）、遮住多少

float lobe(float c, float g) { return (1.0 - g * g) / pow(1.0 + g * g - 2.0 * g * c, 1.5) * 0.0796; }

void main() {
    fragColor = vec4(0.0);
    vec2 uv = gl_FragCoord.xy / TargetSize, px = 1.5 / vec2(textureSize(DepthSampler, 0));
    float far = max(max(textureLod(DepthSampler, uv + px, 0.0).r, textureLod(DepthSampler, uv - px, 0.0).r),
            max(textureLod(DepthSampler, uv + vec2(px.x, -px.y), 0.0).r, textureLod(DepthSampler, uv + vec2(-px.x, px.y), 0.0).r));
    vec4 v = InvProjMat * vec4(vec3(uv, far) * 2.0 - 1.0, 1.0);
    vec3 rel = mat3(InvViewMat) * (v.xyz / v.w), dir = normalize(rel);
    float stop = far >= 1.0 ? 1e9 : length(rel), dy = abs(dir.y) < 1e-4 ? 1e-4 : dir.y;
    float a = (Cloud.x - CameraPos.y) / dy, b = (Cloud.x + Cloud.y - CameraPos.y) / dy, from = max(min(a, b), 0.0), to = min(max(a, b), min(stop, 5200.0));
    if (to <= from) return;
    to = min(to, from + 900.0);
    int steps = int(Effect.x), empty = 0;
    float big = (to - from) / float(steps), small = min(big, max(big * 0.3, 7.0)), len = big, grain = fract(cel_noise(gl_FragCoord.xy) + 0.61803399 * Turn);
    float t = from + small * grain, left = 1.0, c = dot(dir, LightDir.xyz), first = -1.0;
    bool fine = false;
    float phase = mix(lobe(c, 0.72), lobe(c, -0.25), 0.45) * 9.0 + 0.35;
    vec3 sun = cel_direct(SunWay.y) * 1.45, sum = vec3(0.0), over = mix(cel_ambient(SunWay.y), vec3(cel_luma(cel_ambient(SunWay.y))), 0.35) * 1.25;
    for (int i = 0; i < steps * 2 && t < to; i++, t += len) {
        vec3 p = dir * t;
        p.y += CameraPos.y;
        float d = cel_cloud_density(p, fine);
        if (!fine) {
            if (d <= 0.0) continue;
            // 碰到云：退回去细走
            t = max(t - big, from) - small + small * grain * 0.5;
            fine = true;
            len = small;
            empty = 0;
            continue;
        }
        if (d <= 0.0) {
            if (++empty > int(big / small) + 1) { fine = false; len = big; }
            continue;
        }
        empty = 0;
        if (first < 0.0) first = t;
        float block = cel_cloud_density(p + LightDir.xyz * 14.0, true) * 22.0 + cel_cloud_density(p + LightDir.xyz * 42.0, false) * 34.0;
        float deep = block * 0.10, light = max(exp(-deep), exp(-deep * 0.22) * 0.42) * (1.0 - 0.6 * exp(-d * 5.0));   // 边上薄的地方反而暗一点
        float h = clamp((p.y - Cloud.x) / Cloud.y, 0.0, 1.0), pass = exp(-d * len * 0.055);
        sum += left * (1.0 - pass) * (sun * light * phase + over * (0.28 + 0.62 * h));
        left *= pass;
        if (left < 0.02) break;
    }
    float cover = 1.0 - left;
    if (cover <= 0.003) return;
    sum *= 1.0 - SkyInfo.y * 0.4;
    // 远处的云淡进天边
    float haze = 1.0 - exp(-first * first / 5.0e6);
    fragColor = vec4(mix(sum, cel_sky_base(dir) * cover, haze), cover) * smoothstep(5200.0, 3600.0, first);
}
