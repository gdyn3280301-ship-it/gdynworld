#version 330
// 高档：水面倒映屏幕里看得见的东西（屏幕空间反射，线性步进再二分）
#moj_import <gdynworld:celestial/common.glsl>
uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D WaterSampler;
uniform mat4 InvProjMat;
uniform mat4 InvViewMat;
uniform mat4 SceneProjMat;
uniform vec2 TargetSize;
uniform vec4 Effect;      // 步数、二分次数、强度
in float strength;
out vec4 fragColor;

vec3 view_at(vec2 uv, float d) {
    vec4 v = InvProjMat * vec4(vec3(uv, d) * 2.0 - 1.0, 1.0);
    return v.xyz / v.w;
}

vec3 screen(vec3 p) {
    vec4 c = SceneProjMat * vec4(p, 1.0);
    return c.xyz / c.w * 0.5 + 0.5;
}

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec4 scene = textureLod(SceneSampler, uv, 0.0), water = textureLod(WaterSampler, uv, 0.0);
    fragColor = scene;
    if (water.w <= 0.0) return;
    vec3 p = view_at(uv, textureLod(DepthSampler, uv, 0.0).r);
    if (abs(length(p) - water.w) > 0.1 + water.w * 0.02) return;   // 水面前面还有东西
    vec3 n = normalize(transpose(mat3(InvViewMat)) * water.xyz), eye = normalize(p), r = reflect(eye, n);
    float view = max(dot(n, -eye), 0.02), fresnel = 0.04 + 0.96 * pow(1.0 - view, 5.0);
    if (fresnel < 0.03 || r.z > 0.3) return;
    int maxSteps = int(max(Effect.x, 36.0)), refine = int(max(Effect.y, 5.0));
    float step_ = 0.28 + length(p) * 0.022, t = step_ * (0.25 + 0.5 * cel_noise(gl_FragCoord.xy));
    for (int i = 0; i < 48; i++) {
        if (i >= maxSteps) return;
        vec3 q = p + r * t, s = screen(q);
        if (q.z > -0.05 || any(lessThan(s.xy, vec2(0.0))) || any(greaterThan(s.xy, vec2(1.0)))) return;
        float z = view_at(s.xy, textureLod(DepthSampler, s.xy, 0.0).r).z;
        if (z > q.z && z - q.z < step_ * 1.6 + 0.35) {
            float a = t - step_, b = t;
            for (int k = 0; k < 6; k++) {
                if (k >= refine) break;
                float m = (a + b) * 0.5;
                vec3 o = p + r * m;
                vec3 so = screen(o);
                if (view_at(so.xy, textureLod(DepthSampler, so.xy, 0.0).r).z > o.z) b = m; else a = m;
            }
            vec2 hit = screen(p + r * b).xy;
            if (textureLod(DepthSampler, hit, 0.0).r >= 1.0) return;
            // 轻微 3 点平滑降噪，压平水面反射颗粒
            vec2 px = 1.0 / TargetSize;
            vec3 col = textureLod(SceneSampler, hit, 0.0).rgb * 0.5
                    + textureLod(SceneSampler, clamp(hit + vec2(px.x, 0.0), vec2(0.0), vec2(1.0)), 0.0).rgb * 0.25
                    + textureLod(SceneSampler, clamp(hit - vec2(px.x, 0.0), vec2(0.0), vec2(1.0)), 0.0).rgb * 0.25;
            vec2 edge = smoothstep(vec2(0.0), vec2(0.10), hit) * smoothstep(vec2(1.0), vec2(0.90), hit);
            fragColor = vec4(mix(scene.rgb, col, fresnel * edge.x * edge.y * smoothstep(0.3, 0.0, r.z)), 1.0);
            return;
        }
        step_ *= 1.10;
        t += step_;
    }
}
