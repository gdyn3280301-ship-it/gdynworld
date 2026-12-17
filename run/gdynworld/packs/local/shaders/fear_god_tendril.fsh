#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), u.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), u.x), u.y);
}

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    float angle = atan(p.y, p.x + 0.0001);
    float fade = smoothstep(0.0, 0.1, Progress) * (1.0 - smoothstep(0.8, 1.0, Progress));
    float tendrils = 0.0;
    for (int i = 0; i < 7; i++) {
        float a = angle + float(i) * 0.9;
        float wobble = sin(a * 3.0 + Time * (2.0 + float(i) * 0.3)) * 0.35;
        float d = abs(r - (0.35 + float(i) * 0.09 + wobble * 0.1));
        tendrils += exp(-d * d * 34.0);
    }
    tendrils = min(1.0, tendrils * (0.4 + 0.6 * noise(vec2(r * 5.0, angle * 3.0 - Time * 1.5))));
    vec3 col = mix(vec3(0.01, 0.03, 0.05), vec3(0.32, 0.82, 0.80), tendrils);
    float alpha = fade * (tendrils * 0.85 + smoothstep(0.85, 0.95, r) * 0.4);
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
