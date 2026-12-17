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
    float fade = smoothstep(0.0, 0.12, Progress) * (1.0 - smoothstep(0.82, 1.0, Progress));
    float corona = exp(-pow(abs(r - 0.88) * 14.0, 2.0)) * (0.6 + 0.4 * sin(angle * 9.0 - Time * 2.2));
    float body = 1.0 - smoothstep(0.30, 0.85, r);
    float swirl = 0.5 + 0.5 * sin(angle * 4.0 + r * 7.0 - Time * 1.6);
    vec3 voidCol = vec3(0.01, 0.015, 0.04);
    vec3 violet = vec3(0.52, 0.28, 0.95);
    vec3 col = voidCol + violet * (corona * 0.9 + swirl * 0.12 * body);
    float alpha = fade * (body * 0.55 + corona * 0.8);
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
