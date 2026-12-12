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
    float ring = exp(-pow(abs(r - mix(0.05, 1.0, Progress)) * 14.0, 2.0));
    float ring2 = exp(-pow(abs(r - mix(0.05, 0.86, Progress)) * 20.0, 2.0));
    float wobble = 0.75 + 0.25 * sin(angle * 6.0 + Time * 4.0);
    float fade = smoothstep(0.0, 0.06, Progress) * (1.0 - smoothstep(0.82, 1.0, Progress));
    vec3 col = mix(vec3(0.10, 0.05, 0.25), vec3(0.72, 0.55, 1.0), min(1.0, ring + ring2 * 0.5)) * wobble;
    float alpha = fade * (ring + ring2 * 0.45);
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
