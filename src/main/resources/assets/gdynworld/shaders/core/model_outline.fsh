// 内置模型效果：描边发光（把模型放大一点、只画背面，露出一圈轮廓）。颜色 = 描边颜色，会轻微呼吸。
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
    if (texture(Sampler0, uv).a < 0.1) {
        discard;
    }
    float pulse = 0.75 + 0.25 * sin(t() * 4.0);
    fragColor = vec4(vertexColor.rgb * (0.8 + pulse * 0.4), vertexColor.a * pulse);
}
