#version 150
in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
uniform vec4 Params;
out vec4 fragColor;

void main() {
    float across = uv.y * 2.0 - 1.0;
    float along = mix(Params.x, Params.y, uv.x);
    float head = smoothstep(0.0, 0.38, Progress);
    float tail = smoothstep(0.62, 1.0, Progress);
    float tips = smoothstep(tail - 0.055, tail + 0.075, along) * (1.0 - smoothstep(head, head + 0.084, along));
    float core = exp(-across * across * 13.0);
    float belt = exp(-across * across * 3.8) * (1.0 - smoothstep(0.74, 1.0, abs(across)));
    float hue = across * 0.54 + along * 0.28 - Time * 0.22;
    vec3 rainbow = 0.57 + 0.43 * cos(6.2831853 * (hue + vec3(0.0, 0.666667, 0.333333)));
    vec3 color = mix(vec3(0.95, 0.98, 1.0), rainbow, 0.39 + core * 0.36);
    float alpha = tips * (0.64 * core + 0.35 * belt) * (1.0 - smoothstep(0.78, 1.0, Progress));
    fragColor = vec4(color, alpha) * vertexColor;
}
