#version 330
// 屏幕空间的墙角变暗：在法线那半球里螺旋取点，看有没有东西挡着
#moj_import <gdynworld:celestial/common.glsl>
uniform sampler2D DepthSampler;
uniform sampler2D NormalSampler;
uniform mat4 InvProjMat;
uniform mat4 SceneProjMat;
uniform vec2 TargetSize;
uniform vec4 Effect;    // 强度、取样次数、半径
in float strength;
out vec4 fragColor;

vec3 view_at(vec2 uv) {
    vec4 v = InvProjMat * vec4(vec3(uv, textureLod(DepthSampler, uv, 0.0).r) * 2.0 - 1.0, 1.0);
    return v.xyz / v.w;
}

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    fragColor = vec4(1.0);
    if (textureLod(DepthSampler, uv, 0.0).r >= 1.0) return;
    vec3 p = view_at(uv), n = normalize(cross(dFdx(p), dFdy(p)));
    // 用两侧较近的差分求面法线，边缘不串
    vec2 px = 1.0 / TargetSize;
    vec3 r = view_at(uv + vec2(px.x, 0)) - p, l = p - view_at(uv - vec2(px.x, 0)), u = view_at(uv + vec2(0, px.y)) - p, d = p - view_at(uv - vec2(0, px.y));
    n = normalize(cross(abs(r.z) < abs(l.z) ? r : l, abs(u.z) < abs(d.z) ? u : d));
    float radius = Effect.z, size = radius * SceneProjMat[1][1] * 0.5 / max(-p.z, 0.3);
    int taps = int(Effect.y);
    float turn = cel_noise(gl_FragCoord.xy) * 6.2831853, sum = 0.0;
    for (int i = 0; i < taps; i++) {
        float k = (float(i) + 0.5) / float(taps), a = turn + float(i) * 2.3999632;
        vec2 at = uv + vec2(cos(a) * TargetSize.y / TargetSize.x, sin(a)) * size * sqrt(k);
        vec3 v = view_at(clamp(at, 0.001, 0.999)) - p;
        float dist = length(v);
        sum += max(dot(v / max(dist, 1e-4), n) - 0.12, 0.0) * (1.0 - smoothstep(radius * 0.6, radius, dist));
    }
    fragColor = vec4(clamp(1.0 - sum / float(taps) * 2.4 * Effect.x, 0.0, 1.0));
}
