#version 150

// 动态环境的所有小东西共用这一个：uv.x = 种类 * 2 + 横向，uv.y = 编号 * 2 + 纵向（编号让每个长得不一样）。输出预乘，发光的透明度给 0。
uniform float Time;
in vec2 uv;
in vec4 vertexColor;
out vec4 fragColor;

float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}

void main() {
    int kind = int(floor(uv.x * 0.5));
    float id = floor(uv.y * 0.5);
    vec2 p = vec2(uv.x - float(kind) * 2.0, uv.y - id * 2.0) * 2.0 - 1.0;
    float a = vertexColor.a;
    vec3 c = vertexColor.rgb;
    if (kind == 0) {            // 雾团：边缘被噪声啃过，不是一个圆
        float r = length(p);
        float n = noise(p * 2.2 + id * 7.3 + Time * 0.15) * 0.65 + noise(p * 5.0 - id * 3.1) * 0.35;
        a *= smoothstep(1.0, 0.1, r + (n - 0.5) * 0.7);
    } else if (kind == 1) {     // 光点：小亮心加一圈光晕
        float r = length(p);
        float glow = exp(-r * r * 60.0) + 0.16 * pow(max(0.0, 1.0 - r), 3.0);
        fragColor = vec4(c * a * glow, 0.0);
        return;
    } else if (kind == 2) {     // 叶子：对齐到像素格，和原版的贴图一个风格
        vec2 q = (floor((p * 0.5 + 0.5) * 8.0) + 0.5) / 8.0 * 2.0 - 1.0;
        float w = (1.0 - q.y * q.y) * (0.62 - 0.22 * q.y);
        if (abs(q.x) > w || a < 0.02) discard;
        c *= abs(q.x) < 0.13 ? 0.78 : 0.88 + 0.24 * hash(q + id);
    } else if (kind == 3) {     // 被风拉长的一缕
        float n = noise(vec2(p.x * 2.5 + id * 5.0, p.y * 3.0 + id));
        a *= (1.0 - p.x * p.x) * pow(max(0.0, 1.0 - p.y * p.y), 2.0) * (0.35 + 0.9 * n);
    } else if (kind == 4) {     // 水圈
        float r = length(p);
        a *= smoothstep(0.13, 0.0, abs(r - 0.84)) + 0.45 * smoothstep(0.1, 0.0, abs(r - 0.5));
    } else if (kind == 5) {     // 鞋印：前掌和后跟
        vec2 q = (floor((p * 0.5 + 0.5) * vec2(6.0, 12.0)) + 0.5) / vec2(6.0, 12.0) * 2.0 - 1.0;
        float sole = length(vec2(q.x * 1.05, (q.y - 0.32) * 1.7)), heel = length(vec2(q.x * 1.3, (q.y + 0.66) * 2.8));
        if (min(sole, heel) > 1.0) discard;
        a *= 0.85 + 0.15 * hash(q + id);
    } else if (kind == 6) {     // 水珠
        a *= smoothstep(1.0, 0.55, length(p));
        c *= 1.0 + 0.5 * smoothstep(0.6, 0.0, length(p - vec2(-0.3, 0.35)));
    } else {                    // 流星：头亮尾细
        float body = pow(max(0.0, 1.0 - abs(p.y)), 3.0) * pow(p.x * 0.5 + 0.5, 2.5) * smoothstep(1.0, 0.94, p.x);
        fragColor = vec4(c * a * body * 1.6, 0.0);
        return;
    }
    if (a < 0.004) discard;
    fragColor = vec4(c * a, a);
}
