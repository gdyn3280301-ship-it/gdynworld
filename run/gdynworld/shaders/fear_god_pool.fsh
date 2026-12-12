#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    float angle = atan(p.y, p.x + 0.0001);
    float fade = smoothstep(0.0, 0.12, Progress) * (1.0 - smoothstep(0.8, 1.0, Progress));
    float swirl = sin(angle * 3.0 + r * 8.0 - Time * 3.2);
    float bands = 0.5 + 0.5 * swirl;
    float ring = exp(-pow(abs(r - 0.82) * 18.0, 2.0));
    float inner = 1.0 - smoothstep(0.0, 0.9, r);
    float core = exp(-pow(r / 0.22, 2.0));
    vec3 voidCol = vec3(0.0, 0.02, 0.04);
    vec3 cyan = vec3(0.20, 0.60, 0.70);
    vec3 col = voidCol + cyan * (bands * 0.35 * inner + ring * 0.6 + core * 0.25);
    float alpha = fade * (inner * 0.75 + ring * 0.5);
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
