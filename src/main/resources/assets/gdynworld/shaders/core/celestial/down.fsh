#version 330
// 泛光的一级：缩到一半，9 个双线性点。第一级只留亮的部分
#moj_import <gdynworld:celestial/common.glsl>
uniform sampler2D SceneSampler;
uniform sampler2D SourceSampler;
uniform vec2 TargetSize;
uniform vec4 Effect;     // 1 = 第一级（源是编码过的画面）
in float strength;
out vec4 fragColor;

vec3 take(vec2 uv) {
    if (Effect.x < 0.5) return textureLod(SourceSampler, uv, 0.0).rgb;
    vec3 c = cel_decode(textureLod(SceneSampler, uv, 0.0).rgb);
    float l = max(c.r, max(c.g, c.b));
    return c * smoothstep(0.9, 2.0, l) / (1.0 + l * 0.15);
}

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize, o = 1.0 / TargetSize;
    vec3 c = take(uv) * 4.0;
    c += (take(uv + vec2(o.x, 0)) + take(uv - vec2(o.x, 0)) + take(uv + vec2(0, o.y)) + take(uv - vec2(0, o.y))) * 2.0;
    c += take(uv + o) + take(uv - o) + take(uv + vec2(o.x, -o.y)) + take(uv + vec2(-o.x, o.y));
    fragColor = vec4(c / 16.0, 1.0);
}
