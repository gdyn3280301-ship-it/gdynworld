#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    float fade = smoothstep(0.0, 0.1, Progress) * (1.0 - smoothstep(0.85, 1.0, Progress));
    float y = abs(uv.y - 0.5) * 2.0;
    float core = exp(-pow(y * 4.0, 2.0));
    float edge = exp(-pow((y - 0.72) * 9.0, 2.0));
    float flicker = 0.8 + 0.2 * sin(uv.x * 20.0 - Time * 7.0);
    vec3 pale = vec3(0.85, 0.96, 1.0);
    vec3 cyan = vec3(0.45, 0.80, 1.0);
    vec3 col = cyan * core * 0.5 + pale * edge * flicker;
    float alpha = fade * (core * 0.75 + edge * 0.85);
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
