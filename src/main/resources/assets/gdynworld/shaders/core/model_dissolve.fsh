// 内置模型效果：溶解（替换皮肤）。按噪声一块块消失，正在消失的边缘烧亮（颜色 = 边缘的光）。进度 0→1 消失完。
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
    float n = noise(uv * 48.0) * 0.7 + noise(uv * 160.0) * 0.3;
    float edge = n - fx.x;
    if (edge < 0.0) {
        discard;
    }
    float glow = 1.0 - smoothstep(0.0, 0.08, edge);
    vec3 base = tex.rgb * lightColor.rgb;
    fragColor = vec4(mix(base, vertexColor.rgb * 2.0, glow), 1.0);
}
