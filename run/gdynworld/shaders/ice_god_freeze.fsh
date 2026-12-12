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
    float fade = smoothstep(0.0, 0.08, Progress) * (1.0 - smoothstep(0.8, 1.0, Progress));
    float ring = exp(-pow((r - 0.82) * 16.0, 2.0));
    float facets = pow(0.5 + 0.5 * cos(angle * 6.0 - Time * 1.2), 6.0);
    float inner = smoothstep(0.9, 0.4, r) * (0.7 + 0.3 * facets);
    vec3 col = mix(vec3(0.3, 0.55, 0.85), vec3(0.88, 0.97, 1.0), ring * 0.8 + inner * 0.4);
    float alpha = fade * (ring * 0.7 + inner * 0.45);
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
