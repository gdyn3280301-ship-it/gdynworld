// 内置模型效果：中毒 / 着色。按颜色一明一暗地叠色（参数 = 强度，默认 0.5；颜色 = 叠的颜色，绿是中毒、红是狂暴、金是增益）。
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
    float strength = fx.y > 0.0 ? fx.y : 0.5;
    float pulse = 0.6 + 0.4 * sin(t() * 5.0);
    fragColor = vec4(vertexColor.rgb * lightColor.rgb, strength * pulse * vertexColor.a);
}
