#version 150

in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    float fade = 1.0 - smoothstep(0.19, 1.0, Progress);
    float pad = clamp(Params.y, 0.035, 0.49);
    float end = max(0.0, max(pad - uv.x, uv.x - (1.0 - pad))) / pad;
    // 每段是带软圆头的胶囊，圆头在弯角处彼此覆盖。
    float radius = length(vec2(end, uv.y * 2.0 - 1.0)) / mix(0.24, 1.0, fade);
    float body = 1.0 - smoothstep(0.16, 0.94, radius);
    float core = exp(-radius * radius * 18.0);
    float breathe = 0.94 + 0.06 * cos(Time * 5.0);
    vec3 hue = 0.62 + 0.38 * cos(6.2831853 * (Params.x + vec3(0.0, 0.666667, 0.333333)));
    vec3 color = mix(vec3(0.88, 0.94, 1.0), hue, 0.36);
    color = mix(color, vec3(1.0, 0.99, 0.97), core * 0.88);
    fragColor = vec4(color, (0.30 * body + 0.46 * core) * fade * breathe) * vertexColor;
}
