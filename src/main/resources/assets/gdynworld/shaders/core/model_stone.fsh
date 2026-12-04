// 内置模型效果：石化。变成灰色石头质感，带石纹（参数 = 石化程度 0~1，默认 1；可以随时间慢慢涨）。
#version 150
in vec4 vertexColor;
in vec2 uv;
in vec4 lightColor;
in vec3 normal;
in vec2 fx;
uniform sampler2D Sampler0;
uniform float GameTime;
out vec4 fragColor;
float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), u.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), u.x), u.y);
}
float t() { return GameTime * 1200.0; }   // 秒

void main() {
    vec4 tex = texture(Sampler0, uv);
    if (tex.a < 0.1) {
        discard;
    }
    float amount = fx.y > 0.0 ? fx.y : 1.0;
    float gray = dot(tex.rgb, vec3(0.3, 0.59, 0.11));
    float grain = noise(uv * 96.0) * 0.25 + noise(uv * 24.0) * 0.15;
    vec3 stone = vec3(gray * 0.7 + 0.15 + grain) * vertexColor.rgb * lightColor.rgb;
    fragColor = vec4(stone, amount * vertexColor.a);
}
