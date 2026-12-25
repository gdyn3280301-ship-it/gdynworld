#version 330
// 泛光往上放一级（Dual Kawase，8 个点），加上这一级自己的
uniform sampler2D SmallSampler;
uniform sampler2D OwnSampler;
uniform vec2 TargetSize;
uniform vec4 Effect;     // 小的那张占几成
in float strength;
out vec4 fragColor;

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize, o = 1.0 / TargetSize;
    vec3 c = textureLod(SmallSampler, uv + vec2(-o.x * 2.0, 0), 0.0).rgb + textureLod(SmallSampler, uv + vec2(o.x * 2.0, 0), 0.0).rgb
            + textureLod(SmallSampler, uv + vec2(0, -o.y * 2.0), 0.0).rgb + textureLod(SmallSampler, uv + vec2(0, o.y * 2.0), 0.0).rgb
            + (textureLod(SmallSampler, uv + o, 0.0).rgb + textureLod(SmallSampler, uv - o, 0.0).rgb
            + textureLod(SmallSampler, uv + vec2(o.x, -o.y), 0.0).rgb + textureLod(SmallSampler, uv + vec2(-o.x, o.y), 0.0).rgb) * 2.0;
    fragColor = vec4(mix(textureLod(OwnSampler, uv, 0.0).rgb, c / 12.0, Effect.x), 1.0);
}
