// 内置模型效果：幽灵（替换皮肤）。半透明、边缘亮、竖向扫描线往上流（颜色 = 幽灵色，透明度 = 颜色的 alpha）。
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
    float rim = pow(1.0 - abs(normal.z), 1.5);
    float scan = 0.7 + 0.3 * sin(uv.y * 300.0 - t() * 6.0);
    vec3 col = mix(tex.rgb, vertexColor.rgb, 0.6) * scan + rim * vertexColor.rgb;
    fragColor = vec4(col, (0.25 + rim * 0.6) * vertexColor.a);
}
