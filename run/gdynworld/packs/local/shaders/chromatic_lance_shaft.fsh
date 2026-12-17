#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    float across = abs(uv.y * 2.0 - 1.0);
    float head = smoothstep(0.0, 0.13, Progress);
    float tail = smoothstep(0.41, 0.99, Progress);
    float reveal = (1.0 - smoothstep(head - 0.055, head + 0.022, uv.x)) * smoothstep(tail - 0.06, tail + 0.02, uv.x);
    float fading = 1.0 - smoothstep(0.49, 1.0, Progress);
    float width = mix(0.33, 1.0, fading);
    float core = exp(-pow(across * 8.1 / width, 2.0));
    float halo = exp(-pow(across * 3.0 / width, 2.0)) * (1.0 - smoothstep(0.82, 0.99, across));
    float hue = uv.x * 0.79 + across * 0.24 - Time * 0.82;
    vec3 color = 0.58 + 0.42 * cos(6.28318 * (hue + vec3(0.0, 0.66667, 0.33333)));
    color = mix(vec3(0.92, 0.96, 1.0), color, 0.48 * (1.0 - core));
    fragColor = vec4(color, min(1.0, core + halo * 0.59) * reveal * fading) * vertexColor;
}
