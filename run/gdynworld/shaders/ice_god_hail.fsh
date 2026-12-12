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
    float fade = smoothstep(0.0, 0.1, Progress) * (1.0 - smoothstep(0.8, 1.0, Progress));
    float swirl = 0.5 + 0.5 * sin(angle * 3.0 + r * 10.0 - Time * 4.0);
    float snow = hash(floor(p * 22.0 + vec2(Time * 8.0, -Time * 6.0)));
    float ring = exp(-pow((r - 0.9) * 16.0, 2.0));
    vec3 col = vec3(0.35, 0.62, 0.88) * swirl + vec3(0.9, 0.97, 1.0) * (snow * 0.4 * smoothstep(0.9, 0.0, r));
    float alpha = fade * (smoothstep(0.9, 0.0, r) * 0.65 + ring * 0.5);
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
