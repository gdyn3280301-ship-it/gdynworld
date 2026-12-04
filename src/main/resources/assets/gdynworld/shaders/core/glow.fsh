#version 150

// 内置：光晕。中心亮、边缘柔和，随时间呼吸。Params.x = 呼吸速度（每秒圈数，默认 1），Params.y = 呼吸幅度（默认 0.25）。
in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    float d = length(uv - 0.5) * 2.0;
    float speed = Params.x > 0.0 ? Params.x : 1.0;
    float amp = Params.y > 0.0 ? Params.y : 0.25;
    float pulse = 1.0 - amp + amp * (0.5 + 0.5 * sin(Time * speed * 6.2831853));
    float a = pow(clamp(1.0 - d, 0.0, 1.0), 2.0) * pulse * vertexColor.a;
    if (Progress > 0.0) {
        a *= 1.0 - smoothstep(0.7, 1.0, Progress);   // 有时长的：最后三成淡出
    }
    if (a <= 0.004) {
        discard;
    }
    fragColor = vec4(vertexColor.rgb, a);
}
