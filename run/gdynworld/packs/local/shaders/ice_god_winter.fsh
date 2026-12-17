#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    float angle = atan(p.y, p.x + 0.0001);
    float fade = smoothstep(0.0, 0.12, Progress) * (1.0 - smoothstep(0.8, 1.0, Progress));
    float swirl = 0.5 + 0.5 * sin(angle * 5.0 + r * 9.0 - Time * 2.6);
    float snow = hash(floor(p * 26.0 + vec2(Time * 10.0, Time * 8.0)));
    float ring = exp(-pow((r - 0.9) * 14.0, 2.0));
    float inner = smoothstep(0.92, 0.0, r);
    vec3 col = vec3(0.25, 0.5, 0.85) * swirl * inner + vec3(0.92, 0.98, 1.0) * snow * 0.35 * inner + vec3(0.7, 0.9, 1.0) * ring;
    float alpha = fade * (inner * 0.7 + ring * 0.6);
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
