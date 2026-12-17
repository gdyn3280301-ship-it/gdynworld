#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
uniform vec4 Params;
out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    float angle = atan(p.y, p.x + 0.0001);
    float fade = smoothstep(0.0, 0.08, Progress) * (1.0 - smoothstep(0.78, 1.0, Progress));
    if (Params.y > 0.5) fade = smoothstep(0.0, 0.2, Time);
    float ring = exp(-pow(abs(r - 0.72) * 20.0, 2.0));
    float ring2 = exp(-pow(abs(r - 0.48) * 24.0, 2.0));
    float spokes = pow(0.5 + 0.5 * cos(angle * 6.0 - Time * 1.8), 5.0);
    float eye = exp(-pow(abs(r - (0.3 + spokes * 0.16)) * 14.0, 2.0));
    float shade = exp(-r * r * 4.0);
    vec3 col = mix(vec3(0.02, 0.05, 0.10), vec3(0.42, 0.86, 0.82), min(1.0, ring * 0.8 + ring2 * 0.5 + eye * 0.4));
    float alpha = fade * min(0.9, shade * 0.5 + ring * 0.7 + ring2 * 0.4 + eye * 0.3);
    if (alpha < 0.012) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
