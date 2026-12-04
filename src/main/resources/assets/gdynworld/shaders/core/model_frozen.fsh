// 内置模型效果：冻结。整个模型变冰蓝、带冰裂纹和边缘高光（参数 = 冰的厚度，默认 0.6）。最后两成时间化开。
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
    float thick = fx.y > 0.0 ? fx.y : 0.6;
    float melt = 1.0 - smoothstep(0.8, 1.0, fx.x);
    float crack = smoothstep(0.47, 0.5, abs(noise(uv * 64.0) - 0.5)) * 0.6;
    float rim = pow(1.0 - abs(normal.z), 2.0);
    vec3 ice = mix(tex.rgb * lightColor.rgb, vertexColor.rgb, thick) + rim * 0.5 + crack;
    fragColor = vec4(ice, (0.55 + thick * 0.4) * melt);
}
