// 内置模型效果：受击闪白。叠一层，从全白迅速退掉（进度 0→1）。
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
    float a = pow(1.0 - fx.x, 2.0) * vertexColor.a;
    fragColor = vec4(mix(vec3(1.0), vertexColor.rgb, 0.15), a);
}
