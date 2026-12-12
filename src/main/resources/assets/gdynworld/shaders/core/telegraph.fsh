#version 150

// 内置：技能预告（地面红圈这类）。uv.y 是填充方向（圆、环、扇形：内 0 → 外 1；线：起点 0 → 终点 1），uv.x 是横向 / 绕一圈。
// Params.x = 进度（0 刚预告 → 1 落地），Params.y = 1 时 uv.x 的两侧也画边（线、扇形），Params.z = 外框粗细（默认 0.04）。
in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    float p = clamp(Params.x, 0.0, 1.0);
    float edgeW = Params.z > 0.0 ? Params.z : 0.04;
    float edge = smoothstep(1.0 - edgeW, 1.0, uv.y);
    if (Params.y > 0.5) {
        edge = max(edge, 1.0 - smoothstep(0.0, edgeW, min(uv.x, 1.0 - uv.x)));
        edge = max(edge, 1.0 - smoothstep(0.0, edgeW * 0.5, uv.y));
    }
    float fill = uv.y <= p ? 0.35 + 0.25 * p : 0.12;          // 已经填到的部分更亮
    float front = 1.0 - smoothstep(0.0, 0.03, abs(uv.y - p));  // 填充的前沿
    float pulse = p > 0.85 ? 0.5 + 0.5 * sin(Time * 40.0) : 0.0;   // 快落地时闪
    float a = max(max(edge * 0.9, fill), front * 0.8) + pulse * 0.15;
    a *= vertexColor.a;
    if (a <= 0.004) {
        discard;
    }
    fragColor = vec4(vertexColor.rgb, min(a, 1.0));
}
