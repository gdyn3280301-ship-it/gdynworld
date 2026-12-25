#version 150

// 蹭着的那一点：中间亮、外面一圈软光，加在画面上，一下就灭。
in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;

out vec4 fragColor;

void main() {
    float d = length(uv - 0.5) * 2.0;
    if (d >= 1.0) discard;
    float fade = 1.0 - Progress, edge = 1.0 - d;
    float core = exp(-d * d * 30.0), halo = edge * edge * exp(-d * 3.0);
    vec3 c = vertexColor.rgb * halo * 0.55 + mix(vertexColor.rgb, vec3(1.0, 0.95, 0.8), 0.6) * core;
    fragColor = vec4(c * vertexColor.a * fade * fade * (0.85 + 0.15 * sin(Time * 60.0)), 0.0);
}
