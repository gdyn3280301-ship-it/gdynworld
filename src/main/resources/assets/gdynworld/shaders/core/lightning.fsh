#version 150

// 内置光束：闪电。沿光束弯弯曲曲的亮线，每隔一会儿换一次形状，带细的分叉。用 Shaders.beam(半宽)。
// Params.x = 抖动幅度（0~0.5，默认 0.3），Params.y = 换形状的频率（每秒几次，默认 12）。
in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

float hash(float n) {
    return fract(sin(n) * 43758.5453);
}

float noise(float x, float seed) {
    float i = floor(x), f = fract(x);
    return mix(hash(i + seed), hash(i + 1.0 + seed), f * f * (3.0 - 2.0 * f));
}

float bolt(float x, float seed, float amp) {
    float y = 0.0, s = 1.0, fq = 4.0;
    for (int k = 0; k < 4; k++) {
        y += (noise(x * fq, seed + float(k) * 7.0) - 0.5) * s;
        s *= 0.5;
        fq *= 2.3;
    }
    float taper = sin(x * 3.14159);   // 两头收在端点上
    return 0.5 + y * amp * taper;
}

void main() {
    float amp = Params.x > 0.0 ? Params.x : 0.3;
    float rate = Params.y > 0.0 ? Params.y : 12.0;
    float seed = floor(Time * rate) * 13.0;
    float trunk = abs(uv.y - bolt(uv.x, seed, amp));
    float branch = abs(uv.y - bolt(uv.x * 1.7 + 0.3, seed + 50.0, amp * 1.4));
    float branchMask = step(0.35, uv.x) * step(uv.x, 0.8);   // 分叉只在中段：遮罩乘在亮度上（乘在距离上会把两端变成实心）
    float a = (1.0 - smoothstep(0.0, 0.035, trunk)) + (1.0 - smoothstep(0.0, 0.05, trunk)) * 0.5
            + (1.0 - smoothstep(0.0, 0.02, branch)) * 0.6 * branchMask;
    float fade = Progress > 0.0 ? 1.0 - Progress : 1.0;
    a = clamp(a, 0.0, 1.0) * fade * vertexColor.a;
    if (a <= 0.004) {
        discard;
    }
    float white = 1.0 - smoothstep(0.0, 0.015, trunk);
    fragColor = vec4(mix(vertexColor.rgb, vec3(1.0), white), a);
}
