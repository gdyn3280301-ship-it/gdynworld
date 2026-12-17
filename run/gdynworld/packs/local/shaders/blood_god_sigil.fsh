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
    float ring = exp(-pow((r - 0.70) * 22.0, 2.0));
    float spokes = pow(0.5 + 0.5 * cos(angle * 10.0 - Time * 2.7), 7.0);
    float inner = exp(-pow((r - (0.44 + spokes * 0.13)) * 18.0, 2.0));
    float burst = exp(-pow((r - mix(0.11, 0.93, Progress)) * 13.0, 2.0));
    float shade = exp(-r * r * 5.1) * (1.0 - smoothstep(0.74, 0.95, r));
    vec3 color = mix(vec3(0.14, 0.005, 0.026), vec3(0.91, 0.060, 0.15), min(1.0, ring * 0.81 + inner * 0.62 + burst * 0.36));
    float fade = smoothstep(0.0, 0.09, Progress) * (1.0 - smoothstep(0.76, 1.0, Progress));
    float alpha = fade * min(0.91, shade * 0.48 + ring * 0.62 + inner * 0.31 + burst * 0.23);
    if (alpha < 0.012) discard;
    fragColor = vec4(color, alpha) * vertexColor;
}
