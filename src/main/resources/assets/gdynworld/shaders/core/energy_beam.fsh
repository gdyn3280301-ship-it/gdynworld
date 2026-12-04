#version 150

// 内置光束：能量激光。中间白亮的芯、两边有颜色的光晕，沿光束流动的波纹。用 Shaders.beam(半宽)。
// Params.x = 流速（默认 6）。
in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    float across = abs(uv.y - 0.5) * 2.0;
    float speed = Params.x > 0.0 ? Params.x : 6.0;
    float flow = 0.75 + 0.25 * sin(uv.x * 40.0 - Time * speed * 6.0);
    float core = 1.0 - smoothstep(0.0, 0.25, across);
    float halo = pow(1.0 - across, 2.0) * flow;
    float ends = smoothstep(0.0, 0.03, uv.x) * smoothstep(0.0, 0.03, 1.0 - uv.x);
    float grow = Progress > 0.0 ? smoothstep(0.0, 0.1, Progress) * (1.0 - smoothstep(0.85, 1.0, Progress)) : 1.0;
    float a = clamp(core + halo, 0.0, 1.0) * ends * grow * vertexColor.a;
    if (a <= 0.004) {
        discard;
    }
    fragColor = vec4(mix(vertexColor.rgb, vec3(1.0), core * 0.8), a);
}
