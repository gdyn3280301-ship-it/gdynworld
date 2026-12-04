#version 150

// 内置：能量护盾。一个球（公告板画的圆），边缘亮、中间透明，六边形网格慢慢流动，被打时可以把 Params.x 设成 1 闪一下。
// Params.x = 闪光（0~1）。
in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

float hexEdge(vec2 p) {
    p *= vec2(1.0, 1.1547);
    p.x += mod(floor(p.y), 2.0) * 0.5;
    vec2 f = fract(p) - 0.5;
    return smoothstep(0.42, 0.5, max(abs(f.x) * 1.5 + abs(f.y) * 0.5, abs(f.y)));
}

void main() {
    vec2 p = (uv - 0.5) * 2.0;
    float d = length(p);
    if (d > 1.0) {
        discard;
    }
    float z = sqrt(1.0 - d * d);
    float rim = pow(1.0 - z, 2.5);
    float grid = hexEdge(p / max(z, 0.25) * 4.0 + vec2(0.0, Time * 0.3)) * 0.35;
    float flash = Params.x;
    float fade = Progress > 0.0 ? 1.0 - smoothstep(0.85, 1.0, Progress) : 1.0;
    float a = clamp(rim * 0.9 + grid * (0.3 + rim) + flash * 0.4, 0.0, 1.0) * fade * vertexColor.a;
    fragColor = vec4(vertexColor.rgb * (1.0 + rim + flash), a);
}
