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
    float fade = smoothstep(0.0, 0.08, Progress) * (1.0 - smoothstep(0.78, 1.0, Progress));
    float ring = exp(-pow((r - mix(0.05, 1.0, Progress)) * 13.0, 2.0));
    float ring2 = exp(-pow((r - mix(0.05, 0.7, Progress)) * 22.0, 2.0));
    float crystals = pow(0.5 + 0.5 * cos(angle * 8.0 + Time * 2.0), 8.0);
    float inner = exp(-pow((r - (0.5 + crystals * 0.2)) * 15.0, 2.0));
    vec3 col = mix(vec3(0.05, 0.15, 0.3), vec3(0.75, 0.92, 1.0), min(1.0, ring + ring2 * 0.6 + inner * 0.4));
    float alpha = fade * (ring + ring2 * 0.5 + inner * 0.3);
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
