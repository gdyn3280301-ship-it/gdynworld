#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;

out vec4 fragColor;

void main() {
    float progress = clamp(Progress, 0.0, 1.0);
    float head = smoothstep(0.0, 0.23, progress);
    float tail = smoothstep(0.33, 0.99, progress);
    float front = 1.0 - smoothstep(head - 0.05, head + 0.02, uv.x);
    float back = smoothstep(tail - 0.07, tail + 0.035, uv.x);
    float dissolve = 1.0 - smoothstep(0.77, 1.0, progress);
    float taper = mix(1.0, 0.22, smoothstep(0.42, 0.98, progress));
    float across = abs(uv.y - 0.5) * 2.0 / taper;
    float core = 1.0 - smoothstep(0.09, 0.36, across);
    float halo = 1.0 - smoothstep(0.22, 1.0, across);
    float ribbon = 0.80 + 0.20 * cos(uv.x * 62.0 - Time * 39.0);
    float tip = exp(-abs(uv.x - head) * 21.0) * halo;
    float alpha = (0.78 * core + 0.46 * halo * ribbon + 0.25 * tip)
                * front * back * dissolve * vertexColor.a;
    if (alpha < 0.006) discard;
    vec3 plasma = mix(vertexColor.rgb, vec3(0.64, 0.31, 1.0), across * 0.37);
    vec3 color = mix(plasma, vec3(0.94, 1.0, 1.0), clamp(core * 0.87 + tip * 0.43, 0.0, 1.0));
    fragColor = vec4(color, clamp(alpha, 0.0, 1.0));
}
