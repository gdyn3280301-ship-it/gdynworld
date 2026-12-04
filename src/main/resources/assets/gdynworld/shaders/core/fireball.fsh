#version 150

// 内置：火球 / 爆炸火团。翻滚的火焰噪声，中心白热，边缘烧散。公告板用（挂在弹幕上就是火球，放在点上就是爆炸）。
// Params.x = 翻滚速度（默认 2）。
in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), u.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), u.x), u.y);
}

float fbm(vec2 p) {
    float v = 0.0, a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += noise(p) * a;
        p *= 2.1;
        a *= 0.5;
    }
    return v;
}

void main() {
    vec2 p = (uv - 0.5) * 2.0;
    float d = length(p);
    float speed = Params.x > 0.0 ? Params.x : 2.0;
    float n = fbm(p * 3.0 + vec2(0.0, -Time * speed)) + fbm(p * 5.0 - Time * speed * 0.7) * 0.5;
    float burn = Progress > 0.0 ? Progress * 0.6 : 0.0;   // 有时长的：慢慢烧散
    float shape = 1.0 - smoothstep(0.35, 1.0, d + n * 0.45 + burn);
    if (shape <= 0.004) {
        discard;
    }
    float heat = clamp(shape * 1.4 - d * 0.5, 0.0, 1.0);
    vec3 col = mix(vertexColor.rgb * 0.6, vertexColor.rgb, heat);
    col = mix(col, vec3(1.0, 0.95, 0.8), smoothstep(0.7, 1.0, heat));
    fragColor = vec4(col, shape * vertexColor.a);
}
