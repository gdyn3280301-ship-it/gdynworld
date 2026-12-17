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
    float fade = smoothstep(0.0, 0.1, Progress) * (1.0 - smoothstep(0.8, 1.0, Progress));
    float spikes = pow(0.5 + 0.5 * cos(angle * 6.0 - Time * 1.4), 9.0);
    float wall = exp(-pow((r - (0.78 + spikes * 0.18)) * 16.0, 2.0));
    float inner = exp(-pow(r * 1.6, 2.0));
    vec3 col = mix(vec3(0.1, 0.25, 0.45), vec3(0.7, 0.9, 1.0), min(1.0, wall * 0.9 + inner * 0.25));
    float alpha = fade * (wall * 0.85 + inner * 0.2);
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
