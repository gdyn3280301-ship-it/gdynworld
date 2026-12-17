#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    float fade = smoothstep(0.0, 0.1, Progress) * (1.0 - smoothstep(0.85, 1.0, Progress));
    float y = abs(uv.y - 0.5) * 2.0;
    float core = exp(-pow(y * 4.2, 2.0));
    float edge = exp(-pow(abs(y - 0.72) * 9.0, 2.0));
    float flicker = 0.8 + 0.2 * sin(uv.x * 22.0 - Time * 8.0);
    vec3 dark = vec3(0.05, 0.02, 0.12);
    vec3 cyan = vec3(0.55, 0.92, 1.0);
    vec3 col = dark + cyan * (core * 0.35 + edge * 0.9) * flicker;
    float alpha = fade * (core * 0.7 + edge * 0.8);
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
