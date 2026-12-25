#version 330
// 泛光往下缩一级（Dual Kawase，5 个双线性点）。第一级从画面取，压住孤零零的亮点
#moj_import <gdynworld:celestial/common.glsl>
uniform sampler2D SceneSampler;
uniform sampler2D SourceSampler;
uniform vec2 TargetSize;
uniform vec4 Effect;     // 第一级？、源是抗锯齿过的画面？
in float strength;
out vec4 fragColor;

vec4 take(vec2 uv) {
    if (Effect.x < 0.5) return vec4(textureLod(SourceSampler, uv, 0.0).rgb, 1.0);
    vec3 c = min(cel_decode(Effect.y > 0.5 ? textureLod(SourceSampler, uv, 0.0).rgb : textureLod(SceneSampler, uv, 0.0).rgb), 24.0);
    float l = max(c.r, max(c.g, c.b));
    return vec4(c * smoothstep(0.9, 2.2, l), 1.0) / (1.0 + l * 0.25);
}

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize, o = 0.5 / TargetSize;
    vec4 c = take(uv) * 4.0 + take(uv - o) + take(uv + o) + take(uv + vec2(o.x, -o.y)) + take(uv + vec2(-o.x, o.y));
    fragColor = vec4(c.rgb / c.a, 1.0);
}
