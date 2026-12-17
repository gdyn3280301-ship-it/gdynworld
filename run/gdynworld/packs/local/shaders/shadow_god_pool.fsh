#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    if (r > 1.0) discard;
    float angle = atan(p.y, p.x + 0.0001);
    float flow = sin(angle * 4.0 + r * 21.0 + Time * 5.2 + 0.9 * sin(angle * 7.0 - Time * 2.3));
    float aperture = 0.53 + 0.055 * flow;
    float pool = 1.0 - smoothstep(aperture - 0.12, aperture + 0.25, r);
    float rim = exp(-pow((r - aperture) * 21.0, 2.0));
    float threads = pow(max(0.0, flow), 5.0) * smoothstep(0.12, 0.47, r) * pool;
    float returnWave = smoothstep(0.68, 0.76, Progress) * (1.0 - smoothstep(0.88, 0.99, Progress));
    returnWave *= exp(-pow((r - (0.25 + (Progress - 0.68) * 2.2)) * 13.0, 2.0));
    float strength = min(1.0, rim * 0.49 + threads * 0.65 + returnWave * 0.78);
    vec3 color = mix(vec3(0.024, 0.012, 0.024), vec3(0.79, 0.035, 0.087), strength);
    float fade = smoothstep(0.0, 0.12, Progress) * (1.0 - smoothstep(0.79, 1.0, Progress));
    float alpha = fade * min(0.96, pool * 0.85 + rim * 0.23 + returnWave * 0.55);
    fragColor = vec4(color, alpha) * vertexColor;
}
